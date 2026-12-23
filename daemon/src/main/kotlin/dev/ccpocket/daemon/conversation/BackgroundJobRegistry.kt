package dev.ccpocket.daemon.conversation

import dev.ccpocket.observability.*
import dev.ccpocket.protocol.BackgroundJob
import dev.ccpocket.protocol.JobKind
import dev.ccpocket.protocol.JobStatus
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/**
 * Tracks a conversation's background work — backgrounded shells (`Bash` with `run_in_background`),
 * sub-agents (`Task`), and monitors (`Monitor`) — by watching claude's stream.
 *
 * Internally synchronized (lifecycle design S6): the stdout pump is the main writer, but the phone's panel
 * "stop" ([markKilled]), the reaper's [reapStale], a reattach's [snapshot] and a process stop ([clear]) run
 * on other threads. Every public method holds this instance's monitor for its whole (non-suspending) body,
 * so no reader iterates the maps mid-mutation (ConcurrentModificationException) and a compound update such
 * as [putNew]'s eviction is atomic. Observable behaviour is unchanged.
 *
 * Lifecycle signals (verified against claude 2.1.x stream-json):
 *  - A job is born on its `tool_use` (Bash+run_in_background / Task / Monitor), keyed by the tool_use id.
 *  - Task / Monitor are synchronous-from-the-turn: their `tool_result` IS the completion (ok -> DONE, error -> FAILED).
 *  - A backgrounded Bash's `tool_result` only marks that it STARTED; it finishes later via dedicated
 *    `system` events: `task_started {task_id, tool_use_id}` then `task_updated`/`task_notification {status}`.
 *    Those are routed here through [onTaskStarted] / [onTaskUpdated] and keyed back via [taskToKey].
 */
class BackgroundJobRegistry {
    private data class Job(
        val key: String,
        var kind: JobKind,
        var label: String,
        var status: JobStatus,
        val startedAt: Long,
        var lastUpdate: Long,
        // launched with run_in_background (bg Bash always; a sub-agent can be too): its tool_result is
        // only the launch ack — completion arrives via the system task_* events instead
        var background: Boolean = false,
        // A plain shell process (bg Bash / Monitor) that the model already authorized at launch: once
        // running it can only print, never send another tool-permission request. Anything we cannot
        // positively classify (sub-agents, workflows, an unknown task_type) is NOT inert.
        val permissionInert: Boolean = false,
    ) { val diagnostic = Diagnostics.begin(ErrorPath.BACKGROUND)?.also { it.stage(Stage.EXECUTE) } }

    private val jobs = LinkedHashMap<String, Job>()    // keyed by tool_use id (insertion-ordered)
    private val taskToKey = HashMap<String, String>()  // system task_id -> job key

    // tool_use ids of FOREGROUND Bash calls (no run_in_background). Current CLIs (probed on 2.1.206)
    // run plain foreground commands through the SAME task machinery as real background shells: a
    // system task_started + task_notification pair — task_type "local_bash", carrying this very
    // tool_use_id — fires at command COMPLETION. Those are not background work, but task_started is
    // field-identical between fore- and background (only timing and task_notification's output_file
    // differ, both too weak to key on), so the tool_use we already saw is the only reliable ground
    // truth. Without this memory, onTaskStarted minted a phantom "background job" for EVERY foreground
    // command — one dead row flashing through the phone's task panel per command (issue #105 residual).
    // Bounded LRU: a long session must not accumulate ids forever; an evicted id merely falls back to
    // the old create-on-task_started behavior. Guarded by scripts/probe-claude-wire.py `fgtask`.
    private val foregroundBash = LinkedHashSet<String>()

    /** A tool_use crossed the stream. Returns true if the visible job set/status changed (caller re-emits). */
    fun onToolUse(id: String?, name: String, input: JsonObject?, now: Long): Boolean =
        synchronized(this) { onToolUseLocked(id, name, input, now) }

    private fun onToolUseLocked(id: String?, name: String, input: JsonObject?, now: Long): Boolean {
        when (name) {
            "Bash" -> if (id != null) {
                if (input.flag("run_in_background")) {
                    putNew(id, JobKind.BASH_BACKGROUND, input.str("command")?.summary() ?: "background shell", now, background = true, permissionInert = true); return true
                }
                rememberForeground(id) // fg run — its completion-time task_* events must not mint a job
            }
            // "Task" through CLI 2.1.x; renamed "Agent" on current CLIs (probed 07-08). A sub-agent can
            // itself be backgrounded (run_in_background) — then its tool_result is only the launch ack.
            "Task", "Agent" -> if (id != null) {
                val label = listOfNotNull(input.str("subagent_type"), input.str("description")).joinToString(": ").ifBlank { "sub-agent" }
                putNew(id, JobKind.SUBAGENT, label.summary(), now, background = input.flag("run_in_background")); return true
            }
            "Monitor" -> if (id != null) {
                putNew(id, JobKind.MONITOR, (input.str("description") ?: input.str("command") ?: "monitor").summary(), now, permissionInert = true); return true
            }
            "KillShell", "KillBash" -> {
                val sid = input.str("shell_id") ?: input.str("bash_id") ?: input.str("task_id") ?: return false
                return markKilled(taskToKey[sid] ?: sid, now)
            }
        }
        return false
    }

    /** A tool_result crossed the stream. Completes a synchronous Task/Monitor; a backgrounded job's
     *  result only marks "started" (bg Bash always, a run_in_background sub-agent too). */
    fun onToolResult(toolUseId: String?, content: String?, isError: Boolean, now: Long, asyncLaunch: Boolean = false): Boolean =
        synchronized(this) { onToolResultLocked(toolUseId, content, isError, now, asyncLaunch) }

    private fun onToolResultLocked(toolUseId: String?, content: String?, isError: Boolean, now: Long, asyncLaunch: Boolean): Boolean {
        val job = jobs[toolUseId] ?: return false
        job.lastUpdate = now
        // CLI 2.1.347 backgrounds a sub-agent by default without run_in_background in its input: the
        // launch ack is the first place we learn it. Settling it DONE here made the conversation look idle
        // while the sub-agents ran, and the Feishu bridge's release then killed them seconds later.
        if (asyncLaunch && !isError && job.kind == JobKind.SUBAGENT && job.status == JobStatus.RUNNING) job.background = true
        if (job.background) {
            // a backgrounded job reports "started" here and finishes later via a system task_* event — so a
            // success result is NOT terminal. But an ERROR result means the launch never backgrounded: that
            // later task_* event will never come, so settle it now instead of leaking a forever-RUNNING job.
            if (isError && job.status == JobStatus.RUNNING) { job.status = JobStatus.FAILED; finishDiagnostic(job); return true }
            return false
        }
        if (job.status != JobStatus.RUNNING) return false
        job.status = if (isError) JobStatus.FAILED else JobStatus.DONE
        finishDiagnostic(job)
        return true
    }

    /** `system/task_started` — links the background task_id to its job (created earlier by the tool_use). */
    fun onTaskStarted(taskId: String, toolUseId: String?, description: String?, taskType: String?, now: Long): Boolean =
        synchronized(this) { onTaskStartedLocked(taskId, toolUseId, description, taskType, now) }

    private fun onTaskStartedLocked(taskId: String, toolUseId: String?, description: String?, taskType: String?, now: Long): Boolean {
        // a remembered FOREGROUND call's completion-time task event (see [foregroundBash]) — not
        // background work, and not worth a taskToKey entry either (its later task_notification has
        // nothing to update; unbounded fg traffic must not grow the map)
        if (toolUseId != null && toolUseId in foregroundBash) return false
        val key = toolUseId ?: taskId
        taskToKey[taskId] = key
        val existing = jobs[key]
        if (existing != null) { existing.lastUpdate = now; return false } // the tool_use already created it
        // a task_started-born job by definition completes via later task_* events, never a tool_result
        putNew(key, kindOf(taskType), description?.summary() ?: "background task", now, background = true, permissionInert = isShellTaskType(taskType))
        return true
    }

    /** `system/task_updated` / `task_notification` — the authoritative completion of a backgrounded shell. */
    fun onTaskUpdated(taskId: String, status: String?, now: Long): Boolean =
        synchronized(this) { onTaskUpdatedLocked(taskId, status, now) }

    private fun onTaskUpdatedLocked(taskId: String, status: String?, now: Long): Boolean {
        val job = jobs[taskToKey[taskId] ?: return false] ?: return false
        job.lastUpdate = now
        val next = when (status?.lowercase()) {
            "completed", "complete", "done", "success" -> JobStatus.DONE
            "failed", "error" -> JobStatus.FAILED
            "killed", "cancelled", "canceled", "interrupted" -> JobStatus.KILLED
            else -> JobStatus.RUNNING
        }
        if (job.status == next || next == JobStatus.RUNNING) return false // never resurrect a finished job
        job.status = next
        finishDiagnostic(job)
        return true
    }

    /**
     * Backstop for the case onToolResult can't see: a backgrounded job whose completion `task_*` event
     * never arrives (turn ended, the phone was away, the event was dropped). A backgrounded job (bg Bash /
     * bg sub-agent) that has been RUNNING with NO update for [staleMs] is almost certainly long dead —
     * settle it as KILLED so the count clears and the session becomes idle-reapable. Foreground sub-agents /
     * monitors complete synchronously from the turn and are never reaped here. Returns true if anything
     * changed (caller re-emits the snapshot).
     */
    fun reapStale(now: Long, staleMs: Long): Boolean =
        synchronized(this) { reapStaleLocked(now, staleMs) }

    private fun reapStaleLocked(now: Long, staleMs: Long): Boolean {
        var changed = false
        for (job in jobs.values) {
            if (job.background && job.status == JobStatus.RUNNING && now - job.lastUpdate > staleMs) {
                job.diagnostic?.finish(Outcome.FAILURE, Stage.RECONCILE, ErrorCode.INCOMPLETE, metrics = SafeMetrics(resultQuality = ResultQuality.UNKNOWN))
                job.status = JobStatus.KILLED
        finishDiagnostic(job)
                job.lastUpdate = now
                changed = true
            }
        }
        return changed
    }

    /**
     * Force one RUNNING job to KILLED — the phone's panel "stop" (issue #80), keyed by its snapshot id
     * ([BackgroundJob.id] == the originating tool_use key). Same terminal state the model's own KillShell
     * lands here; returns true when it actually flipped (RUNNING → KILLED) so the caller re-emits. No-op
     * for an unknown id or an already-settled job.
     */
    fun markKilled(jobId: String, now: Long): Boolean =
        synchronized(this) { markKilledLocked(jobId, now) }

    private fun markKilledLocked(jobId: String, now: Long): Boolean {
        val job = jobs[jobId] ?: return false
        if (job.status != JobStatus.RUNNING) return false
        job.status = JobStatus.KILLED
        finishDiagnostic(job)
        job.lastUpdate = now
        return true
    }

    fun hasRunning(): Boolean = synchronized(this) { jobs.values.any { it.status == JobStatus.RUNNING } }

    /** A RUNNING job that may still emit its own tool-permission requests (a sub-agent, a workflow, or
     *  anything not positively known to be a plain shell). Background shells and monitors are excluded:
     *  they were authorized at launch and can no longer ask for anything, so they cannot borrow a later
     *  prompt's one-turn bridge grant. */
    fun hasRunningPermissionCapable(): Boolean = synchronized(this) {
        jobs.values.any { it.status == JobStatus.RUNNING && !it.permissionInert }
    }

    /** A backgrounded sub-agent or Workflow run is still RUNNING (issue #389). Each one wakes the main agent
     *  for another turn when it finishes, so a turn ending now is not the end of the task. Background shells
     *  and monitors are deliberately excluded: a dev server may never finish. */
    fun hasRunningBackgroundAgents(): Boolean = synchronized(this) {
        jobs.values.any { it.status == JobStatus.RUNNING && it.background && it.kind == JobKind.SUBAGENT }
    }

    fun snapshot(): List<BackgroundJob> = synchronized(this) {
        jobs.values.map { BackgroundJob(it.key, it.kind, it.label, it.status, it.startedAt, it.lastUpdate) }
    }

    /** Drop everything (a relaunch kills the process tree, taking its background shells with it). */
    fun clear(): Boolean =
        synchronized(this) { clearLocked() }

    private fun clearLocked(): Boolean {
        val had = jobs.isNotEmpty()
        jobs.clear()
        taskToKey.clear()
        foregroundBash.clear() // the dead process's pending task events are never coming
        return had
    }

    private fun rememberForeground(id: String) {
        foregroundBash.add(id)
        // a foreground command's task_started lands when the command COMPLETES — a long build's id must
        // survive the sub-agent tool traffic that can interleave meanwhile, hence a roomy cap
        while (foregroundBash.size > MAX_FOREGROUND_IDS) foregroundBash.iterator().run { next(); remove() }
    }

    private fun finishDiagnostic(job: Job) {
        job.diagnostic?.finish(when (job.status) {
            JobStatus.DONE -> Outcome.SUCCESS
            JobStatus.KILLED -> Outcome.CANCELLED
            else -> Outcome.FAILURE
        }, Stage.COMPLETE, if (job.status == JobStatus.FAILED) ErrorCode.PROCESS_EXITED else ErrorCode.OK)
    }

    private fun putNew(
        key: String,
        kind: JobKind,
        label: String,
        now: Long,
        background: Boolean = false,
        permissionInert: Boolean = false,
    ) {
        jobs[key] = Job(key, kind, label, JobStatus.RUNNING, now, now, background = background, permissionInert = permissionInert)
        // keep memory bounded on long sessions: evict the oldest terminal job once over the cap
        while (jobs.size > MAX_JOBS) {
            val victim = jobs.values.firstOrNull { it.status != JobStatus.RUNNING } ?: break
            jobs.remove(victim.key)
            taskToKey.values.remove(victim.key)
        }
    }

    /** Only task types positively known to be a shell/monitor process count as permission-inert; a
     *  missing or unfamiliar type fails closed (unlike [kindOf]'s display fallback). */
    private fun isShellTaskType(taskType: String?): Boolean {
        val t = taskType?.lowercase() ?: return false
        if ("agent" in t || "task" in t || "workflow" in t) return false
        return "bash" in t || "shell" in t || "monitor" in t
    }

    private fun kindOf(taskType: String?): JobKind {
        val t = taskType?.lowercase() ?: return JobKind.BASH_BACKGROUND
        return when {
            // a Workflow run ("local_workflow") is a fan-out of sub-agents — the SUBAGENT kind keeps
            // old apps' job panels honest (it is agent work, not a shell) while new apps render the
            // dedicated card from WorkflowUpdate; RUNNING here also keeps the session un-reapable
            // for the whole run (issue #106)
            "agent" in t || "task" in t || "workflow" in t -> JobKind.SUBAGENT
            "monitor" in t -> JobKind.MONITOR
            else -> JobKind.BASH_BACKGROUND
        }
    }

    private fun JsonObject?.str(key: String): String? = (this?.get(key) as? JsonPrimitive)?.contentOrNull

    private fun JsonObject?.flag(key: String): Boolean {
        val p = this?.get(key) as? JsonPrimitive ?: return false
        return p.booleanOrNull ?: (p.contentOrNull == "true")
    }

    private fun String.summary(maxLen: Int = 80): String =
        trim().replace(WHITESPACE, " ").let { if (it.length > maxLen) it.take(maxLen - 1) + "…" else it }

    private companion object {
        const val MAX_JOBS = 12
        const val MAX_FOREGROUND_IDS = 64
        val WHITESPACE = Regex("\\s+")
    }
}
