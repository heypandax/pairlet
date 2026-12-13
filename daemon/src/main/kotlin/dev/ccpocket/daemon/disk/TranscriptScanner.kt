package dev.ccpocket.daemon.disk

import dev.ccpocket.observability.Diagnostics
import dev.ccpocket.observability.ErrorPath
import dev.ccpocket.observability.ErrorCode
import dev.ccpocket.observability.Stage as DiagnosticStage
import dev.ccpocket.observability.SafeMetrics

import dev.ccpocket.protocol.SessionSummary
import dev.ccpocket.protocol.TokenUsage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import dev.ccpocket.daemon.util.logger
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import kotlin.io.path.bufferedReader
import kotlin.io.path.exists
import kotlin.io.path.getLastModifiedTime
import kotlin.io.path.isDirectory

/** Reads the `.jsonl` transcript headers under a project dir into [SessionSummary] — no claude launch. */
object TranscriptScanner {
    private val log = logger("TranscriptScanner")
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    const val LIVE_WINDOW_MS = 20_000L // conversation written within this window = a session running right now
    private const val ACTIVITY_TAIL_BYTES = 64L * 1024
    private const val ACTIVITY_TAIL_MAX_BYTES = 4L * 1024 * 1024

    /** What "now" is for the [LIVE_WINDOW_MS] test. A seam so a test can age a remembered row without sleeping. */
    internal var clock: () -> Long = System::currentTimeMillis

    /**
     * When a transcript's CONVERSATION last moved, and whether that last move closed the turn.
     *
     * The file's mtime is not that. Claude appends untimestamped bookkeeping (`cost-state`, `last-prompt`,
     * `atis-latch`, `session-owner`, `mode`, …) and timestamped idle-time `system` notes (`away_summary`,
     * `informational`) to transcripts that finished days ago — a terminal Claude sitting idle in the project
     * touched a session whose last turn ended 3 days earlier, and the phone listed it as running
     * (2026-11-29). Only conversation records count; of the `system` ones only `turn_duration`, which is
     * itself the end-of-turn marker. A final assistant message with a terminal stop reason ends the turn too
     * (older CLIs write no `turn_duration`).
     */
    data class Activity(val atMillis: Long, val turnEnded: Boolean)

    private val CONVERSATION_TYPES = setOf("user", "assistant", "progress", "attachment", "queue-operation")

    /** [Activity] of one record, or null when it is not conversation (bookkeeping, idle notes, no timestamp). */
    internal fun activityOf(obj: JsonObject): Activity? {
        val type = obj.str("type") ?: return null
        val ended = when (type) {
            "system" -> if (obj.str("subtype") == "turn_duration") true else return null
            "assistant" -> (obj["message"] as? JsonObject)?.str("stop_reason")
                .let { it != null && it != "tool_use" && it != "pause_turn" }
            in CONVERSATION_TYPES -> false
            else -> return null
        }
        val at = obj.str("timestamp")?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() } ?: return null
        return Activity(at, ended)
    }

    /** [Activity] from the transcript's tail only (the directory refresh calls this every few seconds on live
     *  projects — never a whole multi-MB read). Widens the window while no conversation record is found, so a
     *  single large assistant record cannot hide the answer. Null when none is found or the file is unreadable. */
    fun activity(file: Path): Activity? = runCatching { readTailActivity(file) }.getOrNull()

    private fun readTailActivity(file: Path): Activity? = Files.newByteChannel(file).use { ch ->
        val size = ch.size()
        var window = ACTIVITY_TAIL_BYTES
        var found: Activity? = null
        while (found == null) {
            val start = (size - window).coerceAtLeast(0L)
            val buf = java.nio.ByteBuffer.allocate((size - start).toInt())
            ch.position(start)
            while (buf.hasRemaining() && ch.read(buf) >= 0) Unit
            val lines = String(buf.array(), 0, buf.position(), Charsets.UTF_8).split('\n')
            // the first line of a partial window may be cut mid-record: it simply fails to parse
            for (i in lines.indices.reversed()) {
                val line = lines[i].trim()
                if (line.isEmpty()) continue
                val obj = runCatching { json.parseToJsonElement(line) }.getOrNull() as? JsonObject ?: continue
                found = activityOf(obj) ?: continue
                break
            }
            if (start == 0L || window >= ACTIVITY_TAIL_MAX_BYTES) break
            window *= 4
        }
        found
    }

    fun scan(dir: Path): List<SessionSummary> = scanDetailed(dir).items

    /** [scan]'s rows plus how many transcripts failed to summarize (issue #360: PARTIAL must not read as
     *  complete). Same contract otherwise: a missing dir is empty, a failed listing throws. */
    data class Detailed(val items: List<SessionSummary>, val failed: Int)

    fun scanDetailed(dir: Path): Detailed {
        if (!dir.isDirectory()) return Detailed(emptyList(), 0)
        val startedNs = System.nanoTime()
        val files = try { Files.newDirectoryStream(dir, "*.jsonl").use { it.toList() } }
        catch (error: Exception) {
            Diagnostics.report(ErrorPath.SESSION_LIST, DiagnosticStage.SCAN, ErrorCode.READ_FAILED, error)
            throw error
        }
        // read the rewind/fork ledger ONCE per scan, not once per file (issue #282) — a project dir can
        // hold hundreds of transcripts and the edges are daemon-global
        val lineage = runCatching { RewindLineage.byChild() }.getOrDefault(emptyMap())
        var failed = 0L
        var read = 0       // transcripts actually parsed this scan — the rest came from the memo
        var readBytes = 0L
        val result = files.mapNotNull { file -> runCatching {
            summarizeListed(file) { bytes -> read++; readBytes += bytes }
        }.onFailure { error ->
            failed++
            Diagnostics.report(ErrorPath.SESSION_LIST, DiagnosticStage.SCAN, ErrorCode.READ_FAILED, error)
        }.getOrNull() }
            .map { s -> lineage[s.sessionId]?.let { stampLineage(s, it) } ?: s }
            .sortedByDescending { it.lastModified }
        if (failed > 0) Diagnostics.report(ErrorPath.SESSION_LIST, DiagnosticStage.SCAN, ErrorCode.PARTIAL_RESULT,
            metrics = SafeMetrics(totalCount = files.size.toLong(), failedCount = failed, returnedCount = result.size.toLong(),
                resultQuality = dev.ccpocket.observability.ResultQuality.PARTIAL))
        // The evidence for whether listings need more than the memo (an on-disk index, paging): counts and
        // sizes only — the directory name encodes the project path and stays out of the log.
        val tookMs = (System.nanoTime() - startedNs) / 1_000_000
        if (tookMs >= SLOW_SCAN_MS) {
            log.info("slow session scan: ${tookMs}ms for ${files.size} transcripts, $read read from disk ($readBytes bytes)")
        }
        return Detailed(result, failed.toInt())
    }

    /**
     * [summarize] for the LISTING path, memoized by (path, mtime, size).
     *
     * Opening a project used to re-read every transcript in its directory on every request — megabytes
     * each, hundreds of files — although between two listings almost none of them change. Transcripts are
     * append-only, so a moved mtime is the only way a summary goes stale (the reasoning [resumeSeed] already
     * relies on); the size is checked as well because a writer that keeps the file open may not move the
     * mtime on every append. The stamp is taken BEFORE the read: a file appended mid-read is remembered
     * under its old stamp and misses on the next listing.
     *
     * `live` is the one field that ages while the file stays put, so it is recomputed on every hit. A
     * summary with an oversized first prompt is not remembered ([LIST_MEMO_PROMPT_MAX]). [onRead] reports
     * each real read with the file's size, for the slow-scan line.
     */
    internal fun summarizeActive(
        file: Path, children: MutableSet<String>? = null, onTurnEnded: (Boolean) -> Unit = {},
    ) = summarizeListed(file, children, onTurnEnded) {}

    private fun summarizeListed(
        file: Path, children: MutableSet<String>? = null,
        onTurnEnded: (Boolean) -> Unit = {}, onRead: (bytes: Long) -> Unit,
    ): SessionSummary? {
        val attrs = runCatching { Files.readAttributes(file, BasicFileAttributes::class.java) }.getOrNull()
        val stamp = attrs?.lastModifiedTime()
        val size = attrs?.size() ?: -1L
        listCache.get(file, stamp)?.takeIf { it.size == size }?.let { hit ->
            val row = hit.summary ?: return null
            children?.addAll(hit.children)
            onTurnEnded(hit.turnEnded)
            return row.copy(live = !hit.turnEnded && clock() - row.lastModified < LIVE_WINDOW_MS)
        }
        onRead(size.coerceAtLeast(0L))
        val agents = linkedSetOf<String>()
        var ended = false
        val fresh = summarize(file, agents) { ended = it }
        onTurnEnded(ended)
        children?.addAll(agents)
        if (fresh == null || fresh.firstPrompt.length <= LIST_MEMO_PROMPT_MAX) listCache.put(file, stamp, Listed(fresh, size, agents, ended))
        return fresh
    }

    /** A remembered listing row: the summary — null when the transcript carries no prompt and no title, which
     *  is remembered too, or every listing would re-read each such file — and the size it was read at. */
    private class Listed(val summary: SessionSummary?, val size: Long, val children: Set<String>, val turnEnded: Boolean)

    /** Land one ledger edge on the CHILD row. The original keeps a clean summary: clients derive "this
     *  one was superseded" by looking for a peer that names it, so nothing has to be written twice. */
    private fun stampLineage(s: SessionSummary, e: RewindLineage.Entry): SessionSummary = when (e.mode) {
        dev.ccpocket.protocol.RewindMode.FORK -> s.copy(forkedFrom = e.parentSid)
        dev.ccpocket.protocol.RewindMode.REWIND -> s.copy(rewindOf = e.parentSid)
        else -> s
    }

    fun summarize(file: Path, onTurnEnded: (Boolean) -> Unit = {}): SessionSummary? = summarize(file, null, onTurnEnded)

    private fun summarize(file: Path, children: MutableSet<String>?, onTurnEnded: (Boolean) -> Unit): SessionSummary? {
        val progress = SessionProgressReader()
        val sessionId = file.fileName.toString().removeSuffix(".jsonl")
        var firstPrompt: String? = null
        var cwd: String? = null
        var gitBranch: String? = null
        var version: String? = null
        var aiTitle: String? = null
        var customTitle: String? = null // the user's rename, persisted by Claude as a `custom-title` record (issue #14)
        // A session whose OPENING turn is a slash command (`/record-issue …`) never gets a real `type:"user"`
        // record written — Claude stores that text only in a `last-prompt` record. Without this fallback such a
        // session carries no prompt and no title, so it's dropped from the list entirely (issue #341). First
        // record wins = the opening prompt; only ever used when no real user turn exists.
        var lastPrompt: String? = null
        // The same sessions lose their workdir too: cwd/gitBranch/version are captured off the first real user
        // turn, so without one the summary says cwd="" — and opening such a row makes the app focus directory
        // "", a nameless synthetic project group in the sidebar (issue #341's second face). Every tool_result
        // and assistant record carries the same envelope, so the first record naming a cwd is the fallback.
        var fbCwd: String? = null
        var fbGitBranch: String? = null
        var fbVersion: String? = null
        // A session claude moved to another directory (`/cd`, EnterWorktree — ProjectPaths.homeCwd): the LAST
        // `relocated` record names where it lives now, and the first branch recorded after that move is its
        // branch there. Everything captured above still describes where the session STARTED.
        var relocatedCwd: String? = null
        var relocatedBranch: String? = null
        var awaitingMovedBranch = false
        var model: String? = null       // last assistant turn's model — same rules as [lastModel], captured in this pass
        var userCount = 0
        var sourceRows = 0L
        var failedRows = 0L
        var activity: Activity? = null // the last conversation record — see [Activity]

        file.bufferedReader().useLines { lines ->
            for (raw in lines) {
                val line = raw.trim()
                if (line.isEmpty()) continue
                sourceRows++
                val obj = runCatching { json.parseToJsonElement(line) }.getOrNull() as? JsonObject
                if (obj == null) { failedRows++; continue }
                if (obj.bool("isSidechain") != true && obj.bool("isMeta") != true) {
                    when (obj.str("type")) {
                        "assistant" -> progress.claudeAssistant(obj)
                        "user" -> {
                            val result = obj["toolUseResult"] as? JsonObject
                            if (children != null && result?.bool("isAsync") == true) {
                                result.str("agentId")?.takeIf { it.length in 1..80 }?.let { children.add(it) }
                                if (children.size > 16) children.remove(children.first())
                            }
                            if (isRealUserTurn(obj) && !TranscriptNoise.isNoiseUserText(extractUserText(obj))) progress.user(obj)
                        }
                    }
                }
                if (fbCwd == null) obj.str("cwd")?.let {
                    fbCwd = it
                    fbGitBranch = obj.str("gitBranch")
                    fbVersion = obj.str("version")
                }
                if (awaitingMovedBranch) obj.str("gitBranch")?.let { relocatedBranch = it; awaitingMovedBranch = false }
                activityOf(obj)?.let { activity = it }
                when (obj.str("type")) {
                    // claude re-stamps the same destination at session end: only a NEW destination resets the branch
                    ProjectPaths.RELOCATED_TYPE -> obj.str(ProjectPaths.RELOCATED_CWD)?.let {
                        if (it != relocatedCwd) {
                            relocatedCwd = it
                            relocatedBranch = null
                            awaitingMovedBranch = true
                        }
                    }
                    "user" -> if (isRealUserTurn(obj)) {
                        userCount++
                        if (firstPrompt == null) {
                            firstPrompt = extractUserText(obj)
                            cwd = obj.str("cwd")
                            gitBranch = obj.str("gitBranch")
                            version = obj.str("version")
                        }
                    }
                    "assistant" -> assistantModel(obj)?.let { model = it }
                    "ai-title" -> aiTitle = obj.str("aiTitle")
                    // the user's explicit rename — rewritten through the session, last wins (issue #14)
                    "custom-title" -> customTitle = obj.str("customTitle")
                    "last-prompt" -> if (lastPrompt == null) lastPrompt = obj.str("lastPrompt")
                }
            }
        }

        if (failedRows > 0) Diagnostics.report(ErrorPath.SESSION_LIST, DiagnosticStage.PARSE, ErrorCode.PARTIAL_RESULT,
            metrics = SafeMetrics(totalCount = sourceRows, failedCount = failedRows,
                returnedCount = userCount.toLong(), resultQuality = dev.ccpocket.observability.ResultQuality.PARTIAL))
        if (firstPrompt == null && aiTitle == null && customTitle == null && lastPrompt == null) return null
        // last ACTIVITY, not the file's mtime (see [Activity]); a transcript with no timestamped conversation
        // record (a bare slash-command session) keeps the mtime it always had
        val mtime = activity?.atMillis ?: file.getLastModifiedTime().toMillis()
        val turnEnded = activity?.turnEnded == true
        onTurnEnded(turnEnded)
        val fp = firstPrompt ?: lastPrompt ?: ""
        // the user's rename beats the AI's guess beats the first prompt (issue #14)
        val title = customTitle?.takeIf { it.isNotBlank() }
            ?: aiTitle?.takeIf { it.isNotBlank() }
            ?: fp.lineSequence().firstOrNull()?.take(60)?.takeIf { it.isNotBlank() }
            ?: sessionId
        return SessionSummary(
            sessionId = sessionId,
            title = title,
            firstPrompt = fp,
            messageCount = userCount,
            cwd = relocatedCwd ?: cwd ?: fbCwd ?: "",
            lastModified = mtime,
            gitBranch = if (relocatedCwd != null) relocatedBranch ?: gitBranch ?: fbGitBranch else gitBranch ?: fbGitBranch,
            version = version ?: fbVersion,
            live = !turnEnded && clock() - mtime < LIVE_WINDOW_MS,
            model = model,
            progress = progress.snapshot(),
        )
    }

    /**
     * Everything a COLD RESUME needs from a transcript, in the shapes the three single-purpose readers
     * below produce: [title] as [summarize] computes it (null exactly when summarize returns null, i.e. the
     * file carries no prompt and no title record), [gitBranch] from the first real user turn (falling back to
     * the first cwd-bearing record, as summarize does — issue #341), [model] as [lastModel], [contextTokens]
     * as [lastContextTokens].
     */
    data class ResumeSeed(
        val title: String? = null,
        val gitBranch: String? = null,
        val model: String? = null,
        val contextTokens: Long? = null,
    )

    /**
     * All four resume fields in ONE pass, memoized by (path, mtime). Opening a Claude session used to parse
     * the same .jsonl three times over (summarize → title, [lastModel], [lastContextTokens]) — three full
     * reads of a file that reaches megabytes, back to back on the open path (issue #303).
     *
     * The single-purpose readers stay: they have many other callers, and they remain the SPEC this must
     * match — `ResumeSeedParityTest` pins the four fields against them line by line.
     *
     * Null only when [file] is absent or unreadable. Transcripts are append-only, so a moved mtime is the
     * only way a parse of one goes stale (the same reasoning CodexTranscriptScanner's memo uses).
     */
    fun resumeSeed(file: Path): ResumeSeed? {
        if (!file.exists()) return null
        val stamp = runCatching { file.getLastModifiedTime() }.getOrNull()
        seedCache.get(file, stamp)?.let { return it }
        val seed = runCatching { readResumeSeed(file) }.getOrNull() ?: return null
        seedCache.put(file, stamp, seed)
        return seed
    }

    private fun readResumeSeed(file: Path): ResumeSeed {
        val sessionId = file.fileName.toString().removeSuffix(".jsonl")
        var firstPrompt: String? = null
        var gitBranch: String? = null
        var aiTitle: String? = null
        var customTitle: String? = null
        var lastPrompt: String? = null // slash-command-opened sessions carry their prompt only here (issue #341)
        var fbCwd: String? = null // envelope fallback, same cwd-keyed rule as summarize (issue #341)
        var fbGitBranch: String? = null
        var relocatedCwd: String? = null // a moved session (summarize's rule): the branch after the move wins
        var relocatedBranch: String? = null
        var awaitingMovedBranch = false
        var model: String? = null
        var contextTokens: Long? = null

        file.bufferedReader().useLines { lines ->
            for (raw in lines) {
                val line = raw.trim()
                if (line.isEmpty()) continue
                val obj = runCatching { json.parseToJsonElement(line) }.getOrNull() as? JsonObject ?: continue
                if (fbCwd == null) obj.str("cwd")?.let {
                    fbCwd = it
                    fbGitBranch = obj.str("gitBranch")
                }
                if (awaitingMovedBranch) obj.str("gitBranch")?.let { relocatedBranch = it; awaitingMovedBranch = false }
                when (obj.str("type")) {
                    ProjectPaths.RELOCATED_TYPE -> obj.str(ProjectPaths.RELOCATED_CWD)?.let {
                        if (it != relocatedCwd) {
                            relocatedCwd = it
                            relocatedBranch = null
                            awaitingMovedBranch = true
                        }
                    }
                    "user" -> if (isRealUserTurn(obj) && firstPrompt == null) {
                        firstPrompt = extractUserText(obj)
                        gitBranch = obj.str("gitBranch")
                    }
                    "assistant" -> {
                        assistantModel(obj)?.let { model = it } // skips sidechain + <synthetic>, last wins
                        contextOf(obj)?.let { contextTokens = it } // last MAIN-chain turn carrying usage wins
                    }
                    "system" -> if (isCompactBoundary(obj)) contextTokens = compactContextTokens(obj)
                    "ai-title" -> aiTitle = obj.str("aiTitle")
                    "custom-title" -> customTitle = obj.str("customTitle")
                    "last-prompt" -> if (lastPrompt == null) lastPrompt = obj.str("lastPrompt")
                }
            }
        }

        // summarize's guard: without any of the four, that reader answers null and there is no title to seed
        val title = if (firstPrompt == null && aiTitle == null && customTitle == null && lastPrompt == null) null else {
            customTitle?.takeIf { it.isNotBlank() }
                ?: aiTitle?.takeIf { it.isNotBlank() }
                ?: (firstPrompt ?: lastPrompt).orEmpty().lineSequence().firstOrNull()?.take(60)?.takeIf { it.isNotBlank() }
                ?: sessionId
        }
        // the fallback branch only exists where summarize produces a summary at all (title != null) —
        // ResumeSeedParityTest pins seed.gitBranch to summary?.gitBranch, which is null when summarize bails
        return ResumeSeed(
            title = title,
            gitBranch = (if (relocatedCwd != null) relocatedBranch ?: gitBranch ?: fbGitBranch else gitBranch ?: fbGitBranch)
                ?.takeIf { title != null },
            model = model,
            contextTokens = contextTokens,
        )
    }

    private val seedCache = MtimeMemo<ResumeSeed>(SEED_MEMO_MAX)

    /** A bounded LRU keyed by file path and stamped with that file's mtime — the append-only-file memo
     *  CodexTranscriptScanner already uses, kept as a local twin rather than shared across two scanners that
     *  otherwise know nothing about each other. The raw FileTime (not millis) makes a same-millisecond
     *  rewrite visible instead of silently cached. */
    private class MtimeMemo<V : Any>(private val max: Int) {
        private val map = object : LinkedHashMap<Path, Pair<FileTime, V>>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Path, Pair<FileTime, V>>) = size > max
        }

        @Synchronized
        fun get(file: Path, stamp: FileTime?): V? =
            if (stamp == null) null else map[file]?.takeIf { it.first == stamp }?.second

        @Synchronized
        fun put(file: Path, stamp: FileTime?, value: V) {
            if (stamp != null) map[file] = stamp to value
        }

        @Synchronized
        fun clear() = map.clear()
    }

    /** Cross-test isolation: the memo is process-wide state on an object singleton. */
    internal fun clearSeedCacheForTest() = seedCache.clear()

    private const val SEED_MEMO_MAX = 800

    private val listCache = MtimeMemo<Listed>(LIST_MEMO_MAX)

    /** Cross-test isolation, as for [clearSeedCacheForTest]. */
    internal fun clearListCacheForTest() = listCache.clear()

    /** Sized for one large project plus the others a client keeps listing; a row is a few hundred bytes. */
    private const val LIST_MEMO_MAX = 4_000

    /** A summary whose first prompt is longer than this is not remembered: a pasted log or a skill injection
     *  runs to hundreds of KB, and a handful of those would turn a row memo into a transcript cache. */
    private const val LIST_MEMO_PROMPT_MAX = 4_096

    /** A project scan at least this long is logged, with how much of it was real reading. */
    private const val SLOW_SCAN_MS = 500L

    /**
     * Context tokens the LAST completed assistant turn left in the window — its `message.usage` summed
     * through [TokenUsage.contextTokens], i.e. `input + output + cache_read + cache_creation`. Mirrors
     * the live TurnDone sum so the phone's usage statusline reads the same on resume as mid-session.
     * Null when the file is absent or no turn carries usage yet.
     *
     * (This doc used to say "output isn't in-window yet" and list only three terms, contradicting both
     * the code below and [TokenUsage.contextTokens]'s own reasoning — the assistant's reply is in the
     * transcript the next turn replays. The code was right; corrected 2026-07-19 under issue #159
     * before someone "fixed" the code to match the comment.)
     */
    fun lastContextTokens(file: Path): Long? {
        if (!file.exists()) return null
        var last: Long? = null
        file.bufferedReader().useLines { lines ->
            for (raw in lines) {
                val line = raw.trim()
                if (line.isEmpty()) continue
                val obj = runCatching { json.parseToJsonElement(line) }.getOrNull() as? JsonObject ?: continue
                if (isCompactBoundary(obj)) {
                    last = compactContextTokens(obj)
                    continue
                }
                if (obj.str("type") != "assistant") continue
                if (obj.bool("isSidechain") == true) continue // Task-subagent turns share the file; their usage is the SUBAGENT's window, not this session's
                val usage = (obj["message"] as? JsonObject)?.get("usage") as? JsonObject ?: continue
                // build the wire's TokenUsage so occupancy comes from the one shared accessor, not a re-sum
                val total = TokenUsage(
                    inputTokens = usage.long("input_tokens") ?: 0,
                    outputTokens = usage.long("output_tokens") ?: 0,
                    cacheCreationInputTokens = usage.long("cache_creation_input_tokens"),
                    cacheReadInputTokens = usage.long("cache_read_input_tokens"),
                ).contextTokens
                if (total > 0) last = total // last assistant turn with usage wins
            }
        }
        return last
    }

    /** The model id of the LAST assistant turn in [file] (`message.model`), or null if none/absent. Lets a cold
     *  resume announce the session's real model (and derive its context window) before the first new turn's init
     *  lands — a headless claude is silent until then (issue #27). Skips Task-subagent turns (isSidechain — they
     *  share the file but ran the SUBAGENT's model) and `<synthetic>` records (API-error/notice placeholders). */
    fun lastModel(file: Path): String? {
        if (!file.exists()) return null
        var last: String? = null
        file.bufferedReader().useLines { lines ->
            for (raw in lines) {
                val line = raw.trim()
                if (line.isEmpty()) continue
                val obj = runCatching { json.parseToJsonElement(line) }.getOrNull() as? JsonObject ?: continue
                if (obj.str("type") != "assistant") continue
                assistantModel(obj)?.let { last = it }
            }
        }
        return last
    }

    /**
     * How many MAIN-chain assistant records at the TAIL of [file] are `<synthetic>` API-failure
     * placeholders in a row (a non-synthetic assistant record resets the run). A dead session — every
     * API call failing, typically past its context window — ends in [user, synthetic]+ pairs, so a
     * streak ≥ 2 seeds [dev.ccpocket.protocol.SessionLive.degraded] on resume: the phone warns before
     * the user pours more prompts into a transcript that can only bloat (issue #65).
     *
     * Only API-FAILURE placeholders count (`isApiErrorMessage` true, or absent on an older CLI). The
     * placeholder the CLI writes to close an interrupted turn carries `isApiErrorMessage: false` and is
     * evidence of neither health nor rot — it resets the run like a real reply, so two user stops in a
     * row can't seed a healthy session as degraded (the live path's interrupt rule, mirrored).
     */
    fun syntheticTailStreak(file: Path): Int {
        if (!file.exists()) return 0
        var streak = 0
        file.bufferedReader().useLines { lines ->
            for (raw in lines) {
                val line = raw.trim()
                if (line.isEmpty()) continue
                val obj = runCatching { json.parseToJsonElement(line) }.getOrNull() as? JsonObject ?: continue
                if (obj.str("type") != "assistant") continue
                if (obj.bool("isSidechain") == true) continue // subagent turns share the file but aren't this session's replies
                val model = (obj["message"] as? JsonObject)?.str("model")
                val apiFailure = model == "<synthetic>" && obj.bool("isApiErrorMessage") != false
                streak = if (apiFailure) streak + 1 else 0
            }
        }
        return streak
    }

    private fun isCompactBoundary(obj: JsonObject): Boolean =
        obj.str("type") == "system" && obj.str("subtype") == "compact_boundary" && obj.bool("isSidechain") != true

    private fun compactContextTokens(obj: JsonObject): Long? =
        (obj["compactMetadata"] as? JsonObject)?.long("postTokens")?.takeIf { it >= 0 }

    /** Context occupancy an assistant line leaves in the window, or null when it doesn't count: a
     *  Task-subagent turn (isSidechain — that usage describes the SUBAGENT's window), a line with no
     *  `message.usage`, or a zero sum. Same rules as [lastContextTokens], which shares compact-boundary invalidation; `ResumeSeedParityTest` pins the two against each other. */
    private fun contextOf(obj: JsonObject): Long? {
        if (obj.bool("isSidechain") == true) return null
        val usage = (obj["message"] as? JsonObject)?.get("usage") as? JsonObject ?: return null
        val total = TokenUsage(
            inputTokens = usage.long("input_tokens") ?: 0,
            outputTokens = usage.long("output_tokens") ?: 0,
            cacheCreationInputTokens = usage.long("cache_creation_input_tokens"),
            cacheReadInputTokens = usage.long("cache_read_input_tokens"),
        ).contextTokens
        return total.takeIf { it > 0 }
    }

    /** `message.model` of a MAIN-chain assistant line — null for Task-subagent turns (isSidechain: they share
     *  the file but ran the SUBAGENT's model) and `<synthetic>` placeholders (API-error/notice records). */
    private fun assistantModel(obj: JsonObject): String? {
        if (obj.bool("isSidechain") == true) return null
        return (obj["message"] as? JsonObject)?.str("model")?.takeIf { it.isNotBlank() && it != "<synthetic>" }
    }

    /** A real user turn has no `toolUseResult` and content is not a `tool_result` array. (C5) */
    private fun isRealUserTurn(obj: JsonObject): Boolean {
        if (obj.bool("isCompactSummary") == true) return false
        if (obj.containsKey("toolUseResult")) return false
        val content = (obj["message"] as? JsonObject)?.get("content")
        if (content is JsonArray && content.isNotEmpty()) {
            val allToolResult = content.all {
                (it as? JsonObject)?.let { b -> (b["type"] as? JsonPrimitive)?.contentOrNull } == "tool_result"
            }
            if (allToolResult) return false
        }
        return true
    }

    private fun extractUserText(obj: JsonObject): String {
        val content = (obj["message"] as? JsonObject)?.get("content") ?: return ""
        return when (content) {
            is JsonPrimitive -> content.contentOrNull ?: ""
            is JsonArray -> content.firstNotNullOfOrNull { el ->
                (el as? JsonObject)
                    ?.takeIf { (it["type"] as? JsonPrimitive)?.contentOrNull == "text" }
                    ?.let { (it["text"] as? JsonPrimitive)?.contentOrNull }
            } ?: ""
            else -> ""
        }
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
    private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull()
}
