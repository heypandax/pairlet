package dev.ccpocket.daemon.disk

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TranscriptScannerTest {

    @Test
    fun counts_only_real_user_turns_and_reads_header() {
        val dir = Files.createTempDirectory("ccp-scan")
        val f = dir.resolve("sess-1.jsonl")
        f.writeText(
            listOf(
                """{"type":"mode","mode":"normal"}""",
                """{"type":"permission-mode","permissionMode":"default"}""",
                """{"type":"file-history-snapshot","messageId":"m"}""",
                """{"type":"user","message":{"role":"user","content":"first real prompt"},"cwd":"/repo","gitBranch":"main","version":"2.1.165"}""",
                """{"type":"assistant","message":{"content":[{"type":"text","text":"ok"}]}}""",
                """{"type":"user","toolUseResult":{"x":1},"message":{"role":"user","content":[{"type":"tool_result","content":"r"}]}}""",
                """{"type":"user","message":{"role":"user","content":[{"type":"tool_result","content":"r2"}]}}""",
                """{"type":"ai-title","aiTitle":"My Title"}""",
            ).joinToString("\n"),
        )

        val s = assertNotNull(TranscriptScanner.summarize(f))
        assertEquals("sess-1", s.sessionId)
        assertEquals(1, s.messageCount) // C5: tool-result user turns excluded
        assertEquals("My Title", s.title) // ai-title preferred over firstPrompt
        assertEquals("first real prompt", s.firstPrompt)
        assertEquals("/repo", s.cwd)
        assertEquals("main", s.gitBranch)
        assertEquals("2.1.165", s.version)
    }

    // 2026-11-29: Claude appends bookkeeping (no timestamp) and idle `system` notes to finished transcripts.
    // Neither is activity: the row keeps the time its conversation last moved and is not live.
    @Test
    fun last_activity_comes_from_conversation_records_not_bookkeeping_or_idle_notes() {
        val f = Files.createTempDirectory("ccp-scan").resolve("done.jsonl")
        f.writeText(
            listOf(
                """{"type":"user","cwd":"/repo","timestamp":"2026-11-26T18:51:34.000Z","message":{"role":"user","content":"review"}}""",
                """{"type":"assistant","timestamp":"2026-11-26T18:55:04.049Z","message":{"stop_reason":"end_turn","content":[]}}""",
                """{"type":"system","subtype":"turn_duration","timestamp":"2026-11-26T18:55:04.067Z"}""",
                """{"type":"system","subtype":"away_summary","timestamp":"2026-11-29T06:51:00.000Z"}""",
                """{"type":"custom-title","customTitle":"renamed","timestamp":"2026-11-29T06:51:10.000Z"}""",
                """{"type":"cost-state","totalCostUSD":1.0}""",
                """{"type":"atis-latch","atis":""}""",
            ).joinToString("\n"),
        )
        val ended = java.time.Instant.parse("2026-11-26T18:55:04.067Z").toEpochMilli()
        Files.setLastModifiedTime(f, FileTime.fromMillis(System.currentTimeMillis()))
        val saved = TranscriptScanner.clock
        try {
            TranscriptScanner.clock = { ended + 1_000 } // a second after the end: the window alone would say live
            val s = assertNotNull(TranscriptScanner.summarize(f))
            assertEquals(ended, s.lastModified, "recency is the last conversation record")
            assertFalse(s.live, "a turn_duration record ends the turn")
            assertEquals(TranscriptScanner.Activity(ended, turnEnded = true), TranscriptScanner.activity(f))
        } finally { TranscriptScanner.clock = saved }
    }

    @Test
    fun a_mid_turn_tail_is_activity_and_a_huge_last_record_does_not_hide_it() {
        val f = Files.createTempDirectory("ccp-scan").resolve("mid.jsonl")
        val big = "x".repeat(300_000) // wider than the first tail window
        f.writeText(
            listOf(
                """{"type":"user","cwd":"/repo","timestamp":"2026-11-29T06:51:40.000Z","message":{"role":"user","content":"go"}}""",
                """{"type":"assistant","timestamp":"2026-11-29T06:51:50.000Z","message":{"stop_reason":"tool_use","content":[{"type":"text","text":"$big"}]}}""",
                """{"type":"last-prompt","lastPrompt":"go"}""",
            ).joinToString("\n") + "\n",
        )
        val a = assertNotNull(TranscriptScanner.activity(f))
        assertEquals(java.time.Instant.parse("2026-11-29T06:51:50.000Z").toEpochMilli(), a.atMillis)
        assertFalse(a.turnEnded, "tool_use: the turn is still going")
    }

    @Test
    fun a_relocated_transcript_reports_where_it_lives_now_and_the_branch_there() {
        // Claude Code ≥ 2.1.169 moved this session from /repo into a worktree (ProjectPaths.homeCwd). The first
        // user turn still says /repo — that is where it STARTED; the row must belong to where it IS.
        val f = Files.createTempDirectory("ccp-scan").resolve("moved.jsonl")
        f.writeText(
            listOf(
                """{"type":"user","message":{"role":"user","content":"do the thing"},"cwd":"/repo","gitBranch":"main","version":"2.1.290"}""",
                """{"type":"assistant","message":{"model":"claude-opus-4-8","content":[]},"cwd":"/repo","gitBranch":"main"}""",
                """{"type":"relocated","sessionId":"moved","relocatedCwd":"/repo/.claude/worktrees/thing"}""",
                """{"type":"worktree-state","worktreeSession":{"originalCwd":"/repo"}}""",
                """{"type":"user","toolUseResult":{"x":1},"message":{"role":"user","content":[{"type":"tool_result","content":"ok"}]},"cwd":"/repo/.claude/worktrees/thing","gitBranch":"worktree-thing"}""",
                """{"type":"relocated","sessionId":"moved","relocatedCwd":"/repo/.claude/worktrees/thing"}""",
            ).joinToString("\n"),
        )
        val s = TranscriptScanner.summarize(f)!!
        assertEquals("/repo/.claude/worktrees/thing", s.cwd)
        assertEquals("worktree-thing", s.gitBranch, "the branch after the move, not the one it started on")
        assertEquals("do the thing", s.firstPrompt, "everything else still reads as before")
        assertEquals(1, s.messageCount)
    }

    @Test
    fun custom_title_overrides_ai_title_last_write_wins() {
        // Claude Code persists the user's session rename as a `custom-title` record (issue #14); it must win
        // over the AI-generated `ai-title`, and a later rename overrides an earlier one.
        val dir = Files.createTempDirectory("ccp-scan")
        val f = dir.resolve("sess-2.jsonl")
        f.writeText(
            listOf(
                """{"type":"user","message":{"role":"user","content":"hi"},"cwd":"/repo"}""",
                """{"type":"ai-title","aiTitle":"claude-session-browser-dashboard"}""",
                """{"type":"custom-title","customTitle":"cc"}""",
                """{"type":"custom-title","customTitle":"cc-renamed"}""",
            ).joinToString("\n"),
        )
        val s = assertNotNull(TranscriptScanner.summarize(f))
        assertEquals("cc-renamed", s.title)
    }

    @Test
    fun custom_title_alone_surfaces_a_renamed_session() {
        // a renamed session with no captured first prompt must still surface (the guard includes customTitle)
        val dir = Files.createTempDirectory("ccp-scan")
        val f = dir.resolve("sess-3.jsonl")
        f.writeText("""{"type":"custom-title","customTitle":"My Renamed Session"}""")
        val s = assertNotNull(TranscriptScanner.summarize(f))
        assertEquals("My Renamed Session", s.title)
    }

    @Test
    fun slash_command_opened_session_surfaces_via_last_prompt() {
        // A session whose ONLY user input is a slash command (`/record-issue …`) never gets a real
        // `type:"user"` record; Claude stores the text only in a `last-prompt` record. Before issue #341 the
        // scanner ignored that record, so summarize returned null and every such session (all issues recorded
        // through the skill) was invisible in the list. The opening last-prompt now seeds title + firstPrompt.
        val dir = Files.createTempDirectory("ccp-scan")
        val f = dir.resolve("sess-slash.jsonl")
        f.writeText(
            listOf(
                """{"type":"attachment","attachment":{"type":"skill_listing","content":"…"}}""",
                """{"type":"last-prompt","lastPrompt":"/record-issue 打开会话偶发失败"}""",
                """{"type":"assistant","message":{"model":"claude-opus-4-8","content":[]},"cwd":"/repo/proj","gitBranch":"main","version":"2.1.165"}""",
                """{"type":"user","toolUseResult":{"x":1},"message":{"role":"user","content":[{"type":"tool_result","content":"r"}]},"cwd":"/repo/other"}""",
                """{"type":"last-prompt","lastPrompt":"/record-issue a later one"}""",
            ).joinToString("\n"),
        )
        val s = assertNotNull(TranscriptScanner.summarize(f))
        assertEquals("/record-issue 打开会话偶发失败", s.title) // the OPENING prompt, not the later one
        assertEquals(0, s.messageCount) // no real user turn was written — count stays honest
        // …and the workdir must not be lost with the user turn: a cwd="" row makes the app focus directory
        // "" on open — the sidebar grows a nameless "current" project group. First cwd-bearing record wins.
        assertEquals("/repo/proj", s.cwd)
        assertEquals("main", s.gitBranch)
        assertEquals("2.1.165", s.version)
    }

    @Test
    fun last_model_returns_the_newest_assistant_model() {
        // a cold resume reads the session's real model from the last assistant turn (issue #27)
        val dir = Files.createTempDirectory("ccp-scan")
        val f = dir.resolve("sess-m.jsonl")
        f.writeText(
            listOf(
                """{"type":"user","message":{"role":"user","content":"hi"}}""",
                """{"type":"assistant","message":{"model":"claude-sonnet-4-5","content":[{"type":"text","text":"a"}]}}""",
                """{"type":"assistant","message":{"model":"claude-opus-4-8","content":[{"type":"text","text":"b"}]}}""",
            ).joinToString("\n"),
        )
        assertEquals("claude-opus-4-8", TranscriptScanner.lastModel(f))
    }

    @Test
    fun last_model_is_null_without_an_assistant_turn() {
        val dir = Files.createTempDirectory("ccp-scan")
        val f = dir.resolve("sess-n.jsonl")
        f.writeText("""{"type":"user","message":{"role":"user","content":"hi"}}""")
        assertNull(TranscriptScanner.lastModel(f))
    }

    @Test
    fun last_model_skips_sidechain_and_synthetic_records() {
        // Task-subagent turns land in the same .jsonl with isSidechain:true and may run a different model;
        // API-error placeholders carry the literal "<synthetic>". Neither must win the backfill.
        val dir = Files.createTempDirectory("ccp-scan")
        val f = dir.resolve("sess-sc.jsonl")
        f.writeText(
            listOf(
                """{"type":"assistant","message":{"model":"claude-opus-4-8","content":[{"type":"text","text":"main"}]}}""",
                """{"type":"assistant","isSidechain":true,"message":{"model":"claude-haiku-4-5","content":[{"type":"text","text":"subagent"}]}}""",
                """{"type":"assistant","message":{"model":"<synthetic>","content":[{"type":"text","text":"api error"}]}}""",
            ).joinToString("\n"),
        )
        assertEquals("claude-opus-4-8", TranscriptScanner.lastModel(f))
    }

    @Test
    fun last_context_tokens_skips_sidechain_records() {
        // the subagent's usage describes the SUBAGENT's context window — seeding the main thread's
        // occupancy from it would show a bogus statusline on resume
        val dir = Files.createTempDirectory("ccp-scan")
        val f = dir.resolve("sess-su.jsonl")
        f.writeText(
            listOf(
                """{"type":"assistant","message":{"model":"m","usage":{"input_tokens":1000,"output_tokens":10,"cache_read_input_tokens":500},"content":[]}}""",
                """{"type":"assistant","isSidechain":true,"message":{"model":"m","usage":{"input_tokens":99999,"output_tokens":10},"content":[]}}""",
            ).joinToString("\n"),
        )
        assertEquals(1510L, TranscriptScanner.lastContextTokens(f)) // input 1000 + output 10 + cache_read 500
    }

    @Test
    fun syntheticTailStreak_counts_trailing_placeholders_only() {
        val dir = Files.createTempDirectory("ccp-scan")
        val f = dir.resolve("sess-dead.jsonl")
        f.writeText(
            listOf(
                // an EARLY placeholder followed by a real reply — the real reply resets the run
                """{"type":"assistant","message":{"model":"<synthetic>","content":[{"type":"text","text":"No response requested."}]}}""",
                """{"type":"assistant","message":{"model":"claude-sonnet-5","content":[{"type":"text","text":"real"}]}}""",
                // a subagent line never counts either way
                """{"type":"assistant","isSidechain":true,"message":{"model":"<synthetic>","content":[]}}""",
                // the dead tail: two consecutive placeholders
                """{"type":"assistant","message":{"model":"<synthetic>","content":[{"type":"text","text":"No response requested."}]}}""",
                """{"type":"assistant","message":{"model":"<synthetic>","content":[{"type":"text","text":"No response requested."}]}}""",
            ).joinToString("\n"),
        )
        assertEquals(2, TranscriptScanner.syntheticTailStreak(f))

        // two user STOPS in a row leave two placeholders tagged isApiErrorMessage:false — not a dead session
        val stopped = dir.resolve("sess-stopped.jsonl")
        stopped.writeText(
            listOf(
                """{"type":"assistant","isApiErrorMessage":false,"message":{"model":"<synthetic>","content":[{"type":"text","text":"No response requested."}]}}""",
                """{"type":"assistant","isApiErrorMessage":false,"message":{"model":"<synthetic>","content":[{"type":"text","text":"No response requested."}]}}""",
            ).joinToString("\n"),
        )
        assertEquals(0, TranscriptScanner.syntheticTailStreak(stopped))
        // …while a stop followed by a real API failure counts from the failure only
        val mixed = dir.resolve("sess-mixed.jsonl")
        mixed.writeText(
            listOf(
                """{"type":"assistant","isApiErrorMessage":false,"message":{"model":"<synthetic>","content":[{"type":"text","text":"No response requested."}]}}""",
                """{"type":"assistant","isApiErrorMessage":true,"message":{"model":"<synthetic>","content":[{"type":"text","text":"limit"}]}}""",
            ).joinToString("\n"),
        )
        assertEquals(1, TranscriptScanner.syntheticTailStreak(mixed))

        val healthy = dir.resolve("sess-ok.jsonl")
        healthy.writeText("""{"type":"assistant","message":{"model":"m","content":[{"type":"text","text":"hi"}]}}""")
        assertEquals(0, TranscriptScanner.syntheticTailStreak(healthy))
        assertEquals(0, TranscriptScanner.syntheticTailStreak(dir.resolve("absent.jsonl")))
    }

    // ── the listing memo: a project listing must not re-read transcripts that did not change ──────────

    /** One transcript line that summarizes to [title]. Equal-length titles make equal-size files. */
    private fun titled(title: String) = """{"type":"custom-title","customTitle":"$title"}"""

    /** Replace [f]'s content while keeping the mtime the memo keys on — what "this file did not change" looks
     *  like to the scanner, so whatever a scan returns afterwards shows whether it read the file again. */
    private fun rewriteKeepingMtime(f: Path, text: String) {
        val mtime = Files.getLastModifiedTime(f)
        f.writeText(text)
        Files.setLastModifiedTime(f, mtime)
    }

    @Test
    fun a_listing_reuses_an_unchanged_transcript_and_rereads_a_touched_one() {
        TranscriptScanner.clearListCacheForTest()
        val dir = Files.createTempDirectory("ccp-scan")
        val f = dir.resolve("sess-memo.jsonl")
        f.writeText(titled("first"))
        assertEquals("first", TranscriptScanner.scan(dir).single().title)

        rewriteKeepingMtime(f, titled("other")) // same size, same mtime
        assertEquals("first", TranscriptScanner.scan(dir).single().title, "an unchanged stamp is served from the memo")

        Files.setLastModifiedTime(f, FileTime.fromMillis(Files.getLastModifiedTime(f).toMillis() + 5_000))
        val reread = TranscriptScanner.scan(dir).single()
        assertEquals("other", reread.title, "a moved mtime is read again")
        assertEquals(Files.getLastModifiedTime(f).toMillis(), reread.lastModified)
    }

    @Test
    fun a_grown_transcript_is_reread_even_when_its_mtime_did_not_move() {
        // a writer that keeps the file open may not move the mtime on every append — the size still gives it away
        TranscriptScanner.clearListCacheForTest()
        val dir = Files.createTempDirectory("ccp-scan")
        val f = dir.resolve("sess-grow.jsonl")
        f.writeText(titled("short"))
        assertEquals("short", TranscriptScanner.scan(dir).single().title)

        rewriteKeepingMtime(f, titled("short") + "\n" + titled("renamed later"))
        assertEquals("renamed later", TranscriptScanner.scan(dir).single().title)
    }

    @Test
    fun a_remembered_row_still_ages_out_of_live() {
        TranscriptScanner.clearListCacheForTest()
        val dir = Files.createTempDirectory("ccp-scan")
        val f = dir.resolve("sess-live.jsonl")
        f.writeText(titled("running"))
        val mtime = Files.getLastModifiedTime(f).toMillis()
        try {
            TranscriptScanner.clock = { mtime + 1_000 }
            assertTrue(TranscriptScanner.scan(dir).single().live, "touched a second ago: a session running right now")
            TranscriptScanner.clock = { mtime + TranscriptScanner.LIVE_WINDOW_MS + 1_000 }
            assertFalse(TranscriptScanner.scan(dir).single().live, "`live` is recomputed on a memo hit, never remembered")
        } finally {
            TranscriptScanner.clock = System::currentTimeMillis
        }
    }

    @Test
    fun a_transcript_with_nothing_to_list_is_remembered_too() {
        TranscriptScanner.clearListCacheForTest()
        val dir = Files.createTempDirectory("ccp-scan")
        val f = dir.resolve("sess-empty.jsonl")
        val listed = titled("now it has a title")
        f.writeText("""{"type":"mode","mode":"normal"}""".padEnd(listed.length)) // no prompt, no title → no row
        assertEquals(emptyList(), TranscriptScanner.scan(dir))

        rewriteKeepingMtime(f, listed)
        assertEquals(emptyList(), TranscriptScanner.scan(dir), "the 'no row' answer came from the memo")

        Files.setLastModifiedTime(f, FileTime.fromMillis(Files.getLastModifiedTime(f).toMillis() + 5_000))
        assertEquals("now it has a title", TranscriptScanner.scan(dir).single().title)
    }

    @Test
    fun an_oversized_first_prompt_is_not_remembered() {
        // one pasted log runs to hundreds of KB; remembering those would turn the row memo into a transcript cache
        TranscriptScanner.clearListCacheForTest()
        val dir = Files.createTempDirectory("ccp-scan")
        val f = dir.resolve("sess-big.jsonl")
        fun prompt(c: Char) = """{"type":"user","message":{"role":"user","content":"${c.toString().repeat(5_000)}"},"cwd":"/repo"}"""
        f.writeText(prompt('a'))
        assertTrue(TranscriptScanner.scan(dir).single().firstPrompt.startsWith("aaa"))

        rewriteKeepingMtime(f, prompt('b'))
        assertTrue(TranscriptScanner.scan(dir).single().firstPrompt.startsWith("bbb"), "read again: it was never remembered")
    }
}
