package dev.ccpocket.daemon.antigravity

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AntigravityUsageScannerTest {

    private fun store(): Path =
        Files.createTempDirectory("agy-usage-test").also { it.toFile().deleteOnExit() }

    private fun writeTranscript(
        root: Path,
        surface: String,
        uuid: String,
        lines: List<String>,
    ): Path {
        val dir = root.resolve(surface).resolve("brain").resolve(uuid).resolve(".system_generated/logs")
        dir.createDirectories()
        val file = dir.resolve("transcript.jsonl")
        file.writeText(lines.joinToString("\n") + "\n")
        return file
    }

    @Test
    fun `reads planner response and checkpoint records across cli and desktop surfaces`() {
        val root = store()
        val cliUuid = "11111111-1111-4111-8111-111111111111"
        val appUuid = "22222222-2222-4222-8222-222222222222"

        writeTranscript(
            root, "antigravity-cli", cliUuid,
            listOf(
                """{"step_index":0,"source":"USER_EXPLICIT","type":"USER_INPUT","status":"DONE","created_at":"2026-12-18T03:00:00Z","content":"hi"}""",
                """{"step_index":1,"source":"MODEL","type":"PLANNER_RESPONSE","status":"DONE","created_at":"2026-12-18T03:00:05Z","model":"gemini-4-neon-high","input_tokens":3284,"cache_read_tokens":12329,"output_tokens":399,"content":"ok"}""",
            ),
        )
        writeTranscript(
            root, "antigravity", appUuid,
            listOf(
                """{"step_index":1,"source":"MODEL","type":"PLANNER_RESPONSE","status":"DONE","created_at":"2026-12-18T04:00:05Z","model":"gemini-4-hydrogen-tiered-high","input_tokens":1000,"cache_read_tokens":5000,"output_tokens":200,"content":"hello"}""",
                """{"step_index":2,"source":"SYSTEM","type":"CHECKPOINT","status":"DONE","created_at":"2026-12-18T04:05:00Z","input_tokens":500,"cache_read_tokens":6000,"output_tokens":300,"content":"# Resuming"}""",
            ),
        )

        val records = AntigravityUsageScanner.usageRecords(0L, root)
        assertEquals(3, records.size)

        val cli = records.first { it.model == "gemini-4-neon-high" }
        assertEquals(3284L, cli.input, "input_tokens and cache_read_tokens are disjoint")
        assertEquals(12329L, cli.cacheRead)
        assertEquals(399L, cli.output)
        assertEquals(0L, cli.cacheCreation)

        val appRows = records.filter { it.model == "gemini-4-hydrogen-tiered-high" }
        assertEquals(2, appRows.size, "CHECKPOINT inherits the conversation's last seen model")
        assertEquals(1500L, appRows.sumOf { it.input })
        assertEquals(11000L, appRows.sumOf { it.cacheRead })
        assertEquals(500L, appRows.sumOf { it.output })
    }

    @Test
    fun `keeps retried steps distinct while deduplicating identical copies across surfaces`() {
        val root = store()
        val uuid = "33333333-3333-4333-8333-333333333333"
        val lineA = """{"step_index":535,"type":"PLANNER_RESPONSE","status":"CANCELED","created_at":"2026-12-17T16:51:15Z","model":"gemini-4-neon-high","input_tokens":2725,"cache_read_tokens":313508,"output_tokens":206}"""
        val lineB = """{"step_index":535,"type":"PLANNER_RESPONSE","status":"DONE","created_at":"2026-12-17T16:51:29Z","model":"gemini-4-neon-high","input_tokens":2723,"cache_read_tokens":313508,"output_tokens":947}"""

        writeTranscript(root, "antigravity-cli", uuid, listOf(lineA, lineB))
        writeTranscript(root, "antigravity", uuid, listOf(lineA))

        val records = AntigravityUsageScanner.usageRecords(0L, root)
        assertEquals(3, records.size)
        val distinctIds = records.map { it.id }.distinct()
        assertEquals(2, distinctIds.size, "retried step_index gets distinct ids; identical cross-surface copy shares one id")
    }

    @Test
    fun `skips old transcripts, malformed lines, zero-token rows, invalid uuids and escaping symlinks`() {
        val root = store()
        val validUuid = "44444444-4444-4444-8444-444444444444"
        writeTranscript(
            root, "antigravity-cli", validUuid,
            listOf(
                "not-json-at-all",
                """{"step_index":1,"type":"PLANNER_RESPONSE","created_at":"2026-12-18T03:00:05Z","input_tokens":0,"cache_read_tokens":0,"output_tokens":0}""",
                """{"step_index":2,"type":"CHECKPOINT","created_at":"2026-12-18T03:01:05Z","input_tokens":10,"cache_read_tokens":0,"output_tokens":5}""",
            ),
        )
        // Invalid UUID dir must be ignored
        writeTranscript(
            root, "antigravity-cli", "not-a-uuid",
            listOf("""{"step_index":1,"type":"PLANNER_RESPONSE","created_at":"2026-12-18T03:00:05Z","input_tokens":999,"output_tokens":1}"""),
        )
        // Escaping symlink must be ignored
        val outside = Files.createTempFile("outside-agy", ".jsonl").also {
            it.toFile().deleteOnExit()
            it.writeText("""{"step_index":1,"type":"PLANNER_RESPONSE","created_at":"2026-12-18T03:00:05Z","input_tokens":888,"output_tokens":1}""" + "\n")
        }
        val symDir = root.resolve("antigravity-cli/brain/55555555-5555-4555-8555-555555555555/.system_generated/logs")
        symDir.createDirectories()
        Files.createSymbolicLink(symDir.resolve("transcript.jsonl"), outside)

        val records = AntigravityUsageScanner.usageRecords(0L, root)
        val r = records.single()
        assertEquals("antigravity", r.model, "fallback model when no prior model was seen")
        assertEquals(10L, r.input)
        assertEquals(5L, r.output)

        // Window cutoff in the future skips the file via mtime
        assertTrue(AntigravityUsageScanner.usageRecords(System.currentTimeMillis() + 60_000L, root).isEmpty())
        assertTrue(AntigravityUsageScanner.usageRecords(0L, root.resolve("missing")).isEmpty())
    }
}
