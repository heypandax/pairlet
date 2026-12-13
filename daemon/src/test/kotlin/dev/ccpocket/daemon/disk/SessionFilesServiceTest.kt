package dev.ccpocket.daemon.disk

import dev.ccpocket.protocol.AgentKind
import dev.ccpocket.protocol.FileContent
import dev.ccpocket.protocol.FileContentChunk
import dev.ccpocket.protocol.Frame
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import java.util.UUID
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SessionFilesServiceTest {

    @TempDir
    lateinit var tmp: Path

    /** One Claude tool call as the CLI records it: the assistant's `tool_use` line, then the user line
     *  carrying its `tool_result` (released CLIs omit `is_error` on success; a rejected or failed call has
     *  `is_error:true` and a string `toolUseResult`). */
    private fun claudeCall(id: String, name: String, path: String, rejected: Boolean = false): List<String> {
        val inputKey = if (name == "NotebookEdit") "notebook_path" else "file_path"
        val result = if (rejected) {
            """{"type":"user","message":{"content":[{"type":"tool_result","tool_use_id":"$id","is_error":true,"content":"The user doesn't want to proceed with this tool use."}]},"toolUseResult":"User rejected tool use"}"""
        } else {
            """{"type":"user","message":{"content":[{"type":"tool_result","tool_use_id":"$id","content":"ok"}]}}"""
        }
        return listOf(
            """{"type":"assistant","message":{"content":[{"type":"tool_use","id":"$id","name":"$name","input":{"$inputKey":"$path","content":"x"}},{"type":"text","text":"done"}]}}""",
            result,
        )
    }

    private fun claudeTranscript(vararg toolUses: Pair<String, String>): Path {
        // (toolName, file_path) pairs, one successful call each, plus noise lines the scan must skip
        val lines = buildList {
            add("""{"type":"user","cwd":"/w","message":{"content":"do it"}}""")
            toolUses.forEachIndexed { i, (name, p) -> addAll(claudeCall("toolu_$i", name, p)) }
            add("""{"type":"assistant","message":{"content":[{"type":"tool_use","name":"Read","input":{"file_path":"/w/ignored.txt"}}]}}""")
            add("not json at all")
        }
        return tmp.resolve("session.jsonl").also { Files.write(it, lines) }
    }

    @Test
    fun claude_changed_files_extracts_write_edit_notebook_and_skips_reads() {
        val t = claudeTranscript("Write" to "/w/a.md", "Edit" to "/w/b.kt", "NotebookEdit" to "/w/n.ipynb")
        val files = SessionFilesService.changedFilesIn(AgentKind.CLAUDE, t, "/w")
        assertEquals(listOf("/w/n.ipynb", "/w/b.kt", "/w/a.md"), files.map { it.path }) // newest first
        assertEquals(listOf("notebook", "edit", "write"), files.map { it.op })
        assertFalse(files.any { it.path.endsWith("ignored.txt") }) // Read is not a change
    }

    @Test
    fun claude_repeat_touches_collapse_with_last_op_and_count() {
        val t = claudeTranscript("Write" to "/w/a.md", "Edit" to "/w/a.md", "Edit" to "/w/a.md")
        val files = SessionFilesService.changedFilesIn(AgentKind.CLAUDE, t, "/w")
        assertEquals(1, files.size)
        assertEquals("edit", files[0].op)
        assertEquals(3, files[0].edits)
    }

    @Test
    fun codex_changed_files_parses_patch_envelopes_in_both_call_shapes() {
        // function_call carries the patch nested inside a JSON string (escaped \n); custom_tool_call raw
        val fnArgs = """{\"command\":[\"apply_patch\",\"*** Begin Patch\\n*** Update File: src/App.kt\\n@@\\n*** End Patch\"]}"""
        val lines = listOf(
            """{"type":"session_meta","payload":{"cwd":"/w"}}""",
            """{"type":"response_item","payload":{"type":"function_call","name":"shell","arguments":"$fnArgs","call_id":"call_1"}}""",
            FN_PATCH_OK.replace("CALL", "call_1"),
            """{"type":"response_item","payload":{"type":"custom_tool_call","name":"apply_patch","input":"*** Begin Patch\n*** Add File: docs/new.md\n+hi\n*** Delete File: old.txt\n*** End Patch","call_id":"call_2"}}""",
            CUSTOM_PATCH_OK.replace("CALL", "call_2"),
        )
        val t = tmp.resolve("rollout.jsonl").also { Files.write(it, lines) }
        val files = SessionFilesService.changedFilesIn(AgentKind.CODEX, t, "/w")
        assertEquals(
            mapOf("/w/src/App.kt" to "edit", "/w/docs/new.md" to "write", "/w/old.txt" to "delete"),
            files.associate { it.path to it.op },
        )
    }

    @Test
    fun read_serves_changed_paths_and_any_path_inside_the_workdir() {
        val target = tmp.resolve("a.md").also { Files.writeString(it, "# hello") }
        // issue #133: an in-tree file the session did NOT change is served too (the @-browse view lane)
        val untouched = tmp.resolve("untouched.txt").also { Files.writeString(it, "readable") }
        val t = claudeTranscript("Write" to target.toString())

        val ok = SessionFilesService.readFileIn(AgentKind.CLAUDE, t, tmp.toString(), "s", target.toString())
        assertTrue(ok.ok)
        assertEquals("# hello", ok.text)
        assertFalse(ok.truncated)

        val inTree = SessionFilesService.readFileIn(AgentKind.CLAUDE, t, tmp.toString(), "s", untouched.toString())
        assertTrue(inTree.ok)
        assertEquals("readable", inTree.text)
        // a workdir-RELATIVE in-tree path (what the @-completion inserts) works the same
        val relative = SessionFilesService.readFileIn(AgentKind.CLAUDE, t, tmp.toString(), "s", "untouched.txt")
        assertTrue(relative.ok)
        assertEquals("readable", relative.text)
    }

    @Test
    fun planned_markdown_path_is_readable_as_soon_as_the_file_is_created() {
        val transcript = claudeTranscript()
        val relative = "_local/example-20260101/NOTES.md"
        val target = tmp.resolve(relative)
        fun read(path: String) = streamFrames(transcript, tmp.toString(), path, allowChunks = true).single() as FileContent

        assertEquals("that file no longer exists on the computer", read(relative).error)
        Files.createDirectories(target.parent)
        Files.writeString(target, "# Context")
        for (path in listOf(relative, "./$relative", target.toString())) {
            val reply = read(path)
            assertEquals(path, reply.path)
            assertEquals("# Context", reply.text)
        }
    }

    @Test
    fun read_refuses_dotdot_symlink_and_absolute_escapes_outside_the_workdir() {
        val proj = Files.createDirectories(tmp.resolve("proj"))
        val secret = Files.writeString(tmp.resolve("secret.txt"), "nope")
        Files.createSymbolicLink(proj.resolve("link.txt"), secret)
        val t = claudeTranscript("Write" to proj.resolve("a.md").toString())

        for (path in listOf("../secret.txt", secret.toString(), "link.txt")) {
            val r = SessionFilesService.readFileIn(AgentKind.CLAUDE, t, proj.toString(), "s", path)
            assertFalse(r.ok, "should refuse: $path")
            assertTrue("outside" in r.error!!, r.error)
            assertNull(r.text)
        }
        // gone-from-the-tree, never changed → an honest "no such file", not a scary refusal
        val gone = SessionFilesService.readFileIn(AgentKind.CLAUDE, t, proj.toString(), "s", "ghost.md")
        assertFalse(gone.ok)
        assertTrue("no longer exists" in gone.error!!, gone.error)
    }

    @Test
    fun read_still_serves_a_changed_file_outside_the_tree() {
        // Claude can edit absolute paths outside the cwd; the changed-set lane keeps serving those
        val proj = Files.createDirectories(tmp.resolve("proj"))
        val outside = Files.writeString(tmp.resolve("notes.txt"), "edited elsewhere")
        val t = claudeTranscript("Edit" to outside.toString())
        val r = SessionFilesService.readFileIn(AgentKind.CLAUDE, t, proj.toString(), "s", outside.toString())
        assertTrue(r.ok)
        assertEquals("edited elsewhere", r.text)
    }

    @Test
    fun read_expands_a_tilde_path_against_the_daemon_home() {
        // ToolMeta abbreviates an in-home file path to "~/…" on the tool card; a phone tap sends that tilde
        // form, so the daemon must expand it against its OWN home before the containment check — otherwise a
        // Write/Edit card can never open its file. Expansion is pure normalization: the red line still holds.
        val home = Path.of(System.getProperty("user.home"))
        val proj = Files.createTempDirectory(home, "ccpocket-tilde-test-")
        try {
            val report = Files.writeString(proj.resolve("report.md"), "# from bash")
            val t = claudeTranscript("Write" to report.toString())
            val tilde = "~/" + home.relativize(report) // e.g. ~/ccpocket-tilde-test-xxx/report.md
            val r = SessionFilesService.readFileIn(AgentKind.CLAUDE, t, proj.toString(), "s", tilde)
            assertTrue(r.ok, r.error)
            assertEquals("# from bash", r.text)
            assertNull(r.base64) // md rides the TEXT channel — renders inline, never a base64 doc card
            // containment red line survives expansion: a ~ path OUTSIDE the workdir is still refused, not widened
            val outside = SessionFilesService.readFileIn(AgentKind.CLAUDE, t, proj.toString(), "s", "~/.ccpocket-not-in-proj.md")
            assertFalse(outside.ok)
        } finally {
            proj.toFile().deleteRecursively()
        }
    }

    @Test
    fun export_serves_a_text_document_inline_not_as_base64() {
        // P1: an approved export of a text-class file (md/txt/log) must ride FileContent.text so the viewer
        // renders it inline via MarkdownText — it must NOT come back as base64 (which the viewer would hand to
        // a native doc card instead of reading in place).
        val md = Files.writeString(tmp.resolve("summary.md"), "# report\n\n- done")
        val out = SessionFilesService.serveExport(tmp.toString(), "s", md.toString())
        assertTrue(out.ok, out.error)
        assertEquals("# report\n\n- done", out.text)
        assertNull(out.base64)
    }

    @Test
    fun read_caps_text_and_flags_truncation() {
        val big = tmp.resolve("big.txt").also { Files.writeString(it, "x".repeat(SessionFilesService.TEXT_CAP_BYTES + 500)) }
        val t = claudeTranscript("Write" to big.toString())
        val r = SessionFilesService.readFileIn(AgentKind.CLAUDE, t, tmp.toString(), "s", big.toString())
        assertTrue(r.ok)
        assertTrue(r.truncated)
        assertEquals(SessionFilesService.TEXT_CAP_BYTES, r.text!!.length)
        assertEquals((SessionFilesService.TEXT_CAP_BYTES + 500).toLong(), r.totalBytes)
    }

    @Test
    fun read_returns_images_and_binaries_as_base64() {
        val png = tmp.resolve("shot.png").also { Files.write(it, byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0, 1, 2)) }
        val bin = tmp.resolve("blob.dat").also { Files.write(it, byteArrayOf(1, 0, 2, 0)) }
        val t = claudeTranscript("Write" to png.toString(), "Write" to bin.toString())

        val img = SessionFilesService.readFileIn(AgentKind.CLAUDE, t, tmp.toString(), "s", png.toString())
        assertTrue(img.ok)
        assertEquals("image/png", img.mediaType)
        assertNull(img.text)

        // unknown-extension binary: exportable via base64 (issue #67), never a dead "can't preview"
        val blob = SessionFilesService.readFileIn(AgentKind.CLAUDE, t, tmp.toString(), "s", bin.toString())
        assertTrue(blob.ok)
        assertEquals("application/octet-stream", blob.mediaType)
        assertNull(blob.text)
        assertFalse(blob.truncated)
    }

    @Test
    fun read_serves_documents_whole_and_fails_oversized_ones_with_a_clear_error() {
        // xlsx is a zip container — starts with PK and full of NULs; must arrive intact, never truncated
        val xlsx = tmp.resolve("report.xlsx").also { Files.write(it, byteArrayOf(0x50, 0x4B, 3, 4, 0, 0, 9)) }
        val huge = tmp.resolve("big.pdf").also { Files.write(it, ByteArray(SessionFilesService.BINARY_CAP_BYTES + 1)) }
        val t = claudeTranscript("Write" to xlsx.toString(), "Write" to huge.toString())

        val doc = SessionFilesService.readFileIn(AgentKind.CLAUDE, t, tmp.toString(), "s", xlsx.toString())
        assertTrue(doc.ok)
        assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", doc.mediaType)
        assertFalse(doc.truncated)
        assertEquals(7L, doc.totalBytes)

        val over = SessionFilesService.readFileIn(AgentKind.CLAUDE, t, tmp.toString(), "s", huge.toString())
        assertFalse(over.ok)
        assertTrue(over.error!!.contains("too large"))
    }

    @Test
    fun read_reports_a_deleted_file_gracefully() {
        val gone = tmp.resolve("gone.md")
        val t = claudeTranscript("Write" to gone.toString())
        val r = SessionFilesService.readFileIn(AgentKind.CLAUDE, t, tmp.toString(), "s", gone.toString())
        assertFalse(r.ok)
    }

    // ── line-level diffs (changed-files v2) ──────────────────────────────────

    private var callSeq = 0

    /** An Edit tool_use line plus its successful tool_result + toolUseResult line, the way the CLI records them. */
    private fun editWithPatch(path: String, hunkJson: String): List<String> {
        val id = "toolu_e${callSeq++}"
        return listOf(
            """{"type":"assistant","message":{"content":[{"type":"tool_use","id":"$id","name":"Edit","input":{"file_path":"$path"}}]}}""",
            """{"type":"user","message":{"content":[{"type":"tool_result","tool_use_id":"$id","content":"ok"}]},"toolUseResult":{"filePath":"$path","oldString":"a","newString":"b","structuredPatch":[$hunkJson]}}""",
        )
    }

    @Test
    fun claude_structured_patch_yields_stats_and_a_unified_diff() {
        val hunk = """{"oldStart":10,"oldLines":3,"newStart":10,"newLines":4,"lines":[" ctx","-old","+new one","+new two"]}"""
        val lines = editWithPatch("/w/a.kt", hunk) + editWithPatch("/w/a.kt", hunk)
        val t = tmp.resolve("s.jsonl").also { Files.write(it, lines) }

        val row = SessionFilesService.changedFilesIn(AgentKind.CLAUDE, t, "/w").single()
        assertEquals(4, row.adds) // two edits × 2 added lines
        assertEquals(2, row.dels)
        assertEquals(2, row.edits)

        val diff = SessionFilesService.fileDiffIn(AgentKind.CLAUDE, t, "/w", "s", "/w/a.kt")
        assertTrue(diff.ok)
        assertEquals(4, diff.adds)
        assertEquals(2, diff.dels)
        // one hunk group per tool call, in transcript order, headers carrying the CLI's line numbers
        assertEquals(2, Regex("""@@ -10,3 \+10,4 @@""").findAll(diff.diff!!).count())
        assertTrue(diff.diff!!.startsWith("@@ -10,3 +10,4 @@\n ctx\n-old\n+new one\n+new two\n"))
        assertFalse(diff.truncated)
    }

    @Test
    fun claude_write_create_synthesizes_an_all_added_hunk() {
        val lines = listOf(
            """{"type":"assistant","message":{"content":[{"type":"tool_use","id":"toolu_w","name":"Write","input":{"file_path":"/w/new.md"}}]}}""",
            """{"type":"user","message":{"content":[{"type":"tool_result","tool_use_id":"toolu_w","content":"ok"}]},"toolUseResult":{"type":"create","filePath":"/w/new.md","content":"one\ntwo","structuredPatch":[]}}""",
        )
        val t = tmp.resolve("s.jsonl").also { Files.write(it, lines) }
        val row = SessionFilesService.changedFilesIn(AgentKind.CLAUDE, t, "/w").single()
        assertEquals(2, row.adds)
        assertEquals(0, row.dels)
        val diff = SessionFilesService.fileDiffIn(AgentKind.CLAUDE, t, "/w", "s", "/w/new.md")
        assertEquals("@@ -0,0 +1,2 @@\n+one\n+two\n", diff.diff)
    }

    @Test
    fun claude_without_patch_data_keeps_null_stats_and_refuses_the_diff() {
        val t = claudeTranscript("Edit" to "/w/b.kt") // successful result, but no toolUseResult patch data
        val row = SessionFilesService.changedFilesIn(AgentKind.CLAUDE, t, "/w").single()
        assertNull(row.adds)
        assertNull(row.dels)
        val diff = SessionFilesService.fileDiffIn(AgentKind.CLAUDE, t, "/w", "s", "/w/b.kt")
        assertFalse(diff.ok)

        // and a path outside the changed set is refused outright
        assertFalse(SessionFilesService.fileDiffIn(AgentKind.CLAUDE, t, "/w", "s", "/w/secret.txt").ok)
    }

    @Test
    fun codex_patches_yield_stats_and_hunks_in_both_call_shapes() {
        // custom_tool_call: raw patch text with real newlines (context line keeps its leading space)
        val raw = "*** Begin Patch\n*** Update File: src/App.kt\n@@ class App\n ctx\n-gone\n+here\n*** Add File: docs/new.md\n+hi\n+yo\n*** Delete File: old.txt\n*** End Patch"
        // function_call: the patch rides inside the arguments JSON document, escaped
        val fnArgs = """{\"command\":[\"apply_patch\",\"*** Begin Patch\\n*** Update File: src/B.kt\\n@@\\n-x\\n+y\\n*** End Patch\"]}"""
        val lines = listOf(
            """{"type":"response_item","payload":{"type":"custom_tool_call","name":"apply_patch","input":"${raw.replace("\n", "\\n")}","call_id":"call_a"}}""",
            CUSTOM_PATCH_OK.replace("CALL", "call_a"),
            """{"type":"response_item","payload":{"type":"function_call","name":"shell","arguments":"$fnArgs","call_id":"call_b"}}""",
            FN_PATCH_OK.replace("CALL", "call_b"),
        )
        val t = tmp.resolve("rollout.jsonl").also { Files.write(it, lines) }

        val rows = SessionFilesService.changedFilesIn(AgentKind.CODEX, t, "/w").associateBy { it.path }
        assertEquals(1 to 1, rows.getValue("/w/src/App.kt").let { it.adds to it.dels })
        assertEquals(2 to 0, rows.getValue("/w/docs/new.md").let { it.adds to it.dels })
        assertNull(rows.getValue("/w/old.txt").adds) // Delete has no line data — stays honest null
        assertEquals(1 to 1, rows.getValue("/w/src/B.kt").let { it.adds to it.dels })

        val update = SessionFilesService.fileDiffIn(AgentKind.CODEX, t, "/w", "s", "/w/src/App.kt")
        assertEquals("@@ -0,0 +0,0 @@\n ctx\n-gone\n+here\n", update.diff) // locator has no numbers → sentinel header
        val add = SessionFilesService.fileDiffIn(AgentKind.CODEX, t, "/w", "s", "/w/docs/new.md")
        assertEquals("@@ -0,0 +0,0 @@\n+hi\n+yo\n", add.diff)
        val escaped = SessionFilesService.fileDiffIn(AgentKind.CODEX, t, "/w", "s", "/w/src/B.kt")
        assertEquals("@@ -0,0 +0,0 @@\n-x\n+y\n", escaped.diff)
    }

    @Test
    fun file_diff_caps_and_flags_truncation() {
        val bigLine = "x".repeat(1000)
        val manyLines = (1..300).joinToString(",") { """"+$bigLine"""" }
        val hunk = """{"oldStart":1,"oldLines":0,"newStart":1,"newLines":300,"lines":[$manyLines]}"""
        val t = tmp.resolve("s.jsonl").also { Files.write(it, editWithPatch("/w/big.kt", hunk)) }
        val diff = SessionFilesService.fileDiffIn(AgentKind.CLAUDE, t, "/w", "s", "/w/big.kt")
        assertTrue(diff.ok)
        assertTrue(diff.truncated)
        assertTrue(diff.diff!!.length <= SessionFilesService.DIFF_CAP_BYTES)
        assertTrue(diff.diff!!.endsWith("\n")) // cut on a whole-line boundary, not mid-line
    }

    @Test
    fun file_diff_cap_counts_encoded_bytes_not_characters() {
        // audit 2026-10-04 D: ANSI output is mostly ESC, which JSON writes as a 6-byte \u001b — 240k characters
        // were under the old character cap yet encoded to ~1.4 MB, over a 1 MiB iOS client's frame limit
        val escaped = "\\u001b".repeat(1_200) // the transcript's own JSON spelling of 1200 ESC characters
        val manyLines = (1..200).joinToString(",") { "\"+$escaped\"" }
        val hunk = """{"oldStart":1,"oldLines":0,"newStart":1,"newLines":200,"lines":[$manyLines]}"""
        val t = tmp.resolve("s.jsonl").also { Files.write(it, editWithPatch("/w/ansi.log", hunk)) }
        val diff = SessionFilesService.fileDiffIn(AgentKind.CLAUDE, t, "/w", "s", "/w/ansi.log")
        assertTrue(diff.ok, diff.error)
        val encoded = kotlinx.serialization.json.JsonPrimitive(diff.diff!!).toString().encodeToByteArray().size // quoted + escaped
        assertTrue(encoded <= SessionFilesService.DIFF_CAP_BYTES + 2, "encoded $encoded B")
        assertTrue(diff.truncated)
        assertTrue(diff.diff!!.endsWith("\n"))
        assertTrue(diff.diff!!.lines().size > 1, "a whole-line prefix survives")
    }

    // ── chunked reads (issue #134) ────────────────────────────────────────────

    /** Collect every frame [SessionFilesService.streamFileIn] emits for [path]. */
    private fun streamFrames(
        transcript: Path,
        workdir: String,
        path: String,
        allowChunks: Boolean,
        chunkRawBytes: Int = 300_000, // multiple of 3, small enough for multi-chunk tests
        maxChunkedBytes: Long = dev.ccpocket.protocol.MAX_CHUNKED_READ_BYTES,
    ): List<Frame> = runBlocking {
        buildList {
            SessionFilesService.streamFileIn(
                AgentKind.CLAUDE, transcript, workdir, "s", path, allowChunks,
                chunkRawBytes = chunkRawBytes, maxChunkedBytes = maxChunkedBytes,
            ) { add(it) }
        }
    }

    @Test
    fun chunked_read_streams_an_oversized_document_and_the_pieces_reassemble_exactly() {
        val bytes = ByteArray(SessionFilesService.BINARY_CAP_BYTES + 50_000) { (it % 251).toByte() }
        val doc = tmp.resolve("big.docx").also { Files.write(it, bytes) }
        val t = claudeTranscript("Write" to doc.toString())

        val frames = streamFrames(t, tmp.toString(), doc.toString(), allowChunks = true)
        val chunks = frames.map { it as FileContentChunk }
        assertTrue(chunks.size > 1, "expected a multi-chunk stream, got ${chunks.size}")
        assertEquals(chunks.indices.toList(), chunks.map { it.idx })      // contiguous, in order
        assertTrue(chunks.last().last)
        assertTrue(chunks.dropLast(1).none { it.last })
        assertTrue(chunks.all { it.mediaType!!.startsWith("application/vnd.openxmlformats") })
        assertTrue(chunks.all { it.totalBytes == bytes.size.toLong() })   // stateless: identity on every piece
        // the concat-without-decode contract: joined base64 IS the whole file
        val whole = Base64.getDecoder().decode(chunks.joinToString("") { it.base64 })
        assertContentEquals(bytes, whole)
    }

    @Test
    fun chunked_read_without_opt_in_keeps_the_single_frame_too_large_refusal() {
        val doc = tmp.resolve("big.pdf").also { Files.write(it, ByteArray(SessionFilesService.BINARY_CAP_BYTES + 1)) }
        val t = claudeTranscript("Write" to doc.toString())
        val only = streamFrames(t, tmp.toString(), doc.toString(), allowChunks = false).single() as FileContent
        assertFalse(only.ok)
        assertTrue("too large" in only.error!!, only.error)
    }

    @Test
    fun chunked_read_refuses_files_over_the_chunked_cap_with_the_new_limit() {
        val doc = tmp.resolve("huge.pdf").also { Files.write(it, ByteArray(SessionFilesService.BINARY_CAP_BYTES + 200_001)) }
        val t = claudeTranscript("Write" to doc.toString())
        val only = streamFrames(
            t, tmp.toString(), doc.toString(), allowChunks = true,
            maxChunkedBytes = (SessionFilesService.BINARY_CAP_BYTES + 200_000).toLong(),
        ).single() as FileContent
        assertFalse(only.ok)
        assertTrue("too large" in only.error!!, only.error)
        assertTrue("${(SessionFilesService.BINARY_CAP_BYTES + 200_000) / 1024} KB" in only.error!!, only.error)
    }

    @Test
    fun chunked_read_leaves_oversized_text_on_the_capped_single_frame_path() {
        // text never chunks: the capped prefix is useful (unlike a truncated docx), so opt-in changes nothing
        val txt = tmp.resolve("big.log").also { Files.writeString(it, "y".repeat(SessionFilesService.BINARY_CAP_BYTES + 10)) }
        val t = claudeTranscript("Write" to txt.toString())
        val only = streamFrames(t, tmp.toString(), txt.toString(), allowChunks = true).single() as FileContent
        assertTrue(only.ok)
        assertTrue(only.truncated)
        assertEquals(SessionFilesService.TEXT_CAP_BYTES, only.text!!.length)
    }

    @Test
    fun chunked_read_still_enforces_the_containment_gate() {
        val proj = Files.createDirectories(tmp.resolve("proj"))
        Files.write(tmp.resolve("outside.docx"), ByteArray(SessionFilesService.BINARY_CAP_BYTES + 10))
        val t = claudeTranscript("Write" to proj.resolve("a.md").toString())
        val only = streamFrames(t, proj.toString(), "../outside.docx", allowChunks = true).single() as FileContent
        assertFalse(only.ok)
        assertTrue("outside" in only.error!!, only.error)
    }

    // ── export containment (issue #67 v2 / #79) — the "no arbitrary-path read" red line ──────

    @Test
    fun export_containment_allows_inside_and_refuses_dotdot_and_symlink_escapes() {
        val proj = Files.createDirectories(tmp.resolve("proj"))
        val inside = Files.writeString(proj.resolve("out.csv"), "a,b")
        val secret = Files.writeString(tmp.resolve("secret.txt"), "nope")
        Files.createSymbolicLink(proj.resolve("link.csv"), secret)

        val ok = SessionFilesService.containedForExport(proj.toString(), "out.csv")
        assertTrue(ok is SessionFilesService.ExportGate.Allowed)
        assertEquals(inside.toRealPath(), (ok as SessionFilesService.ExportGate.Allowed).file)

        // `..` escape: refused on canonical containment
        assertEquals(SessionFilesService.ExportGate.Outside, SessionFilesService.containedForExport(proj.toString(), "../secret.txt"))
        // an absolute IN-tree path spelled through a symlinked parent (macOS /var → /private/var) is
        // still Allowed — the canonical form is the final word both ways
        assertTrue(SessionFilesService.containedForExport(proj.toString(), inside.toString()) is SessionFilesService.ExportGate.Allowed)
        // symlink escape: inside lexically, outside canonically — refused
        assertEquals(SessionFilesService.ExportGate.Outside, SessionFilesService.containedForExport(proj.toString(), "link.csv"))
        // absolute path pointing elsewhere resolves outside too
        assertEquals(SessionFilesService.ExportGate.Outside, SessionFilesService.containedForExport(proj.toString(), secret.toString()))
        // gone / a directory → Missing, not Outside (an honest "no such file", not a scary refusal)
        assertEquals(SessionFilesService.ExportGate.Missing, SessionFilesService.containedForExport(proj.toString(), "ghost.csv"))
        assertEquals(SessionFilesService.ExportGate.Missing, SessionFilesService.containedForExport(proj.toString(), "."))
    }

    @Test
    fun serve_export_reads_contained_files_and_gives_readable_refusals() {
        val proj = Files.createDirectories(tmp.resolve("proj"))
        Files.writeString(proj.resolve("report.md"), "# generated")
        Files.writeString(tmp.resolve("secret.txt"), "nope")

        val served = SessionFilesService.serveExport(proj.toString(), "s", "report.md")
        assertTrue(served.ok)
        assertEquals("# generated", served.text)

        val escaped = SessionFilesService.serveExport(proj.toString(), "s", "../secret.txt")
        assertFalse(escaped.ok)
        assertTrue("outside" in escaped.error!!, escaped.error)

        val gone = SessionFilesService.serveExport(proj.toString(), "s", "ghost.md")
        assertFalse(gone.ok)
        assertTrue("no longer exists" in gone.error!!, gone.error)
    }

    // ── (workdir, sessionId) binding — audit 2026-10-04 A ─────────────────────────────────────────
    // The in-tree lane serves anything under the CLIENT-supplied workdir, so that workdir must be the
    // session's own recorded project — a real session id must not turn "/" into the project tree.

    private fun rootsAt(claude: Path = tmp.resolve("claude-projects"), codex: Path = tmp.resolve("codex-sessions")) =
        SessionFilesService.TranscriptRoots(claudeProjects = { claude }, codexSessions = { codex })

    private fun codexRollout(sessions: Path, id: String, cwd: String, vararg lines: String): Path {
        val dir = Files.createDirectories(sessions.resolve("2026/10/04"))
        return dir.resolve("rollout-2026-10-04T00-00-00-$id.jsonl").also {
            Files.write(it, listOf("""{"type":"session_meta","payload":{"id":"$id","cwd":"$cwd"}}""") + lines)
        }
    }

    @Test
    fun codex_read_refuses_a_workdir_the_session_was_not_recorded_in() {
        val proj = Files.createDirectories(tmp.resolve("proj"))
        Files.writeString(proj.resolve("in.txt"), "inside")
        val secret = Files.writeString(tmp.resolve("secret.txt"), "nope")
        val id = "019a0000-" + UUID.randomUUID()
        codexRollout(tmp.resolve("codex-sessions"), id, proj.toString())
        fun read(workdir: String, path: String) =
            SessionFilesService.readFileWithSources(AgentKind.CODEX, workdir, id, path, BackendSessionFiles(), rootsAt())

        val own = read(proj.toString(), "in.txt")
        assertTrue(own.ok, own.error)
        assertEquals("inside", own.text)
        for (root in listOf("/", tmp.toString())) {
            val widened = read(root, secret.toString())
            assertFalse(widened.ok, "workdir=$root served ${widened.text}")
            assertNull(widened.text)
        }
    }

    @Test
    fun claude_read_refuses_a_lossy_dirkey_sibling_of_the_recorded_project() {
        val dotted = Files.createDirectories(tmp.resolve("a.b"))
        val dashed = Files.createDirectories(tmp.resolve("a-b"))
        Files.writeString(dashed.resolve("mine.txt"), "mine")
        Files.writeString(dotted.resolve("other.txt"), "another project")
        assertEquals(ProjectPaths.dirKey(dotted.toString()), ProjectPaths.dirKey(dashed.toString()))
        val projects = tmp.resolve("claude-projects")
        val dir = Files.createDirectories(projects.resolve(ProjectPaths.dirKey(dashed.toString())))
        Files.write(dir.resolve("sid.jsonl"), listOf("""{"type":"user","cwd":"$dashed","message":{"content":"hi"}}"""))
        fun read(workdir: Path, path: String) =
            SessionFilesService.readFileWithSources(AgentKind.CLAUDE, workdir.toString(), "sid", path, BackendSessionFiles(), rootsAt(claude = projects))

        val own = read(dashed, "mine.txt")
        assertTrue(own.ok, own.error)
        val sibling = read(dotted, "other.txt")
        assertFalse(sibling.ok, "served ${sibling.text}")
        assertNull(sibling.text)
    }

    // ── malformed ids answer instead of throwing — audit 2026-10-04 C ──────────────────────────────
    // A throw inside the router's launched branch sends nothing, so the phone waits for its timeout.

    @Test
    fun a_malformed_session_id_answers_with_a_refusal_instead_of_throwing() {
        val proj = Files.createDirectories(tmp.resolve("proj"))
        val nul = "a\u0000b"
        val roots = rootsAt()
        val sources = BackendSessionFiles()
        assertEquals(emptyList(), SessionFilesService.changedFilesWithSources(AgentKind.CLAUDE, proj.toString(), nul, sources, roots))
        assertFalse(SessionFilesService.readFileWithSources(AgentKind.CLAUDE, proj.toString(), nul, "a.md", sources, roots).ok)
        assertFalse(SessionFilesService.fileDiffWithSources(AgentKind.CLAUDE, proj.toString(), nul, "a.md", sources, roots).ok)
        assertFalse(SessionFilesService.isChangedWithSources(AgentKind.CLAUDE, proj.toString(), nul, "a.md", sources, roots))
        val streamed = runBlocking {
            buildList { SessionFilesService.streamFileWithSources(AgentKind.CLAUDE, proj.toString(), nul, "a.md", true, sources, { add(it) }, roots) }
        }
        assertFalse((streamed.single() as FileContent).ok)
    }

    // ── the changed set is what the session SUCCESSFULLY changed — audit 2026-10-04 B ───────────────
    // An outside-project path in the changed set becomes readable, so an attempt (a rejected Edit, a failed
    // patch, patch-shaped text in some other command) must not count.

    private fun codexLine(type: String, vararg payload: Pair<String, JsonElement>): String =
        buildJsonObject {
            put("type", JsonPrimitive(type))
            put("payload", JsonObject(payload.toMap()))
        }.toString()

    private fun s(v: String) = JsonPrimitive(v)

    private fun fileChange(id: String, status: String, changes: JsonObject) = codexLine(
        "event_msg", "type" to s("item_completed"),
        "item" to buildJsonObject {
            put("type", s("FileChange")); put("id", s(id)); put("status", s(status)); put("changes", changes)
        },
    )

    @Test
    fun claude_a_rejected_or_unanswered_edit_is_not_a_change_and_opens_no_outside_read() {
        val proj = Files.createDirectories(tmp.resolve("proj"))
        val secret = Files.writeString(tmp.resolve("ssh-config"), "Host *")
        val kept = Files.writeString(tmp.resolve("notes.txt"), "edited elsewhere")
        val lines = listOf("""{"type":"user","cwd":"$proj","message":{"content":"go"}}""") +
            claudeCall("toolu_r", "Edit", secret.toString(), rejected = true) +
            claudeCall("toolu_i", "Write", tmp.resolve("interrupted.txt").toString()).take(1) + // no result at all
            claudeCall("toolu_ok", "Edit", kept.toString())
        val t = tmp.resolve("s.jsonl").also { Files.write(it, lines) }

        assertEquals(listOf(kept.toString()), SessionFilesService.changedFilesIn(AgentKind.CLAUDE, t, proj.toString()).map { it.path })
        val refused = SessionFilesService.readFileIn(AgentKind.CLAUDE, t, proj.toString(), "s", secret.toString())
        assertFalse(refused.ok, "served ${refused.text}")
        assertNull(refused.text)
        // the owner's ordinary case is untouched: a successful outside edit stays readable
        assertEquals("edited elsewhere", SessionFilesService.readFileIn(AgentKind.CLAUDE, t, proj.toString(), "s", kept.toString()).text)
    }

    @Test
    fun codex_failed_patches_and_patch_shaped_text_are_not_changes() {
        val proj = Files.createDirectories(tmp.resolve("proj"))
        val secret = Files.writeString(tmp.resolve("secret.txt"), "nope")
        fun patch(path: String) = "*** Begin Patch\n*** Update File: $path\n@@\n-a\n+b\n*** End Patch"
        val lines = listOf(
            """{"type":"session_meta","payload":{"cwd":"$proj"}}""",
            // a real apply_patch whose verification failed
            codexLine("response_item", "type" to s("custom_tool_call"), "name" to s("apply_patch"), "input" to s(patch(secret.toString())), "call_id" to s("c_fail")),
            codexLine("response_item", "type" to s("custom_tool_call_output"), "call_id" to s("c_fail"),
                "output" to s("Exit code: 1\nWall time: 0 seconds\nOutput:\napply_patch verification failed: Failed to find expected lines")),
            // a successful command that merely printed patch-shaped text
            codexLine("response_item", "type" to s("function_call"), "name" to s("exec_command"),
                "arguments" to s(buildJsonObject { put("cmd", s("echo '${patch(secret.toString())}'")) }.toString()), "call_id" to s("c_echo")),
            codexLine("response_item", "type" to s("function_call_output"), "call_id" to s("c_echo"),
                "output" to s("Chunk ID: 1\nWall time: 0.0 seconds\nProcess exited with code 0\nOutput:\nok\n")),
            // a code-mode script mentioning a patch (non-JSON body: the old fallback regex matched it) that failed
            codexLine("response_item", "type" to s("custom_tool_call"), "name" to s("exec"),
                "input" to s("text(await tools.apply_patch(\"${patch(secret.toString()).replace("\n", "\\n")}\"))"), "call_id" to s("c_exec")),
            codexLine("response_item", "type" to s("custom_tool_call_output"), "call_id" to s("c_exec"), "output" to s("Script failed\nError: apply_patch failed")),
            // a FileChange record that did not complete
            fileChange("exec-2", "failed", buildJsonObject {
                put(secret.toString(), buildJsonObject { put("type", s("update")); put("unified_diff", s("@@ -1 +1 @@\n-a\n+b\n")) })
            }),
        )
        val t = tmp.resolve("rollout.jsonl").also { Files.write(it, lines) }

        assertEquals(emptyList(), SessionFilesService.changedFilesIn(AgentKind.CODEX, t, proj.toString()).map { it.path })
        val refused = SessionFilesService.readFileIn(AgentKind.CODEX, t, proj.toString(), "s", secret.toString())
        assertFalse(refused.ok, "served ${refused.text}")
    }

    @Test
    fun codex_code_mode_changes_come_from_completed_file_change_records() {
        val proj = Files.createDirectories(tmp.resolve("proj"))
        val target = proj.resolve("report.py").toString()
        val outside = Files.writeString(tmp.resolve("outside.md"), "# out\n")
        val direct = proj.resolve("x.kt").toString()
        val lines = listOf(
            """{"type":"session_meta","payload":{"cwd":"$proj"}}""",
            codexLine("response_item", "type" to s("custom_tool_call"), "name" to s("exec"),
                "input" to s("text(await tools.apply_patch(\"*** Begin Patch\\n*** Update File: $target\\n@@\\n-b\\n+c\\n*** End Patch\"))"), "call_id" to s("c_exec")),
            fileChange("exec-1", "completed", buildJsonObject {
                put(target, buildJsonObject { put("type", s("update")); put("unified_diff", s("@@ -1,2 +1,3 @@\n a\n-b\n+c\n+d\n")); put("move_path", JsonNull) })
                put(outside.toString(), buildJsonObject { put("type", s("add")); put("content", s("# out\n")) })
            }),
            codexLine("response_item", "type" to s("custom_tool_call_output"), "call_id" to s("c_exec"), "output" to s("Script completed\nWall time 0.0 seconds\nOutput:\n")),
            // a direct apply_patch that ALSO produced a FileChange record with its call id: counted once
            codexLine("response_item", "type" to s("custom_tool_call"), "name" to s("apply_patch"),
                "input" to s("*** Begin Patch\n*** Update File: x.kt\n@@\n-1\n+2\n*** End Patch"), "call_id" to s("call_x")),
            fileChange("call_x", "completed", buildJsonObject {
                put(direct, buildJsonObject { put("type", s("update")); put("unified_diff", s("@@ -1 +1 @@\n-1\n+2\n")) })
            }),
            CUSTOM_PATCH_OK.replace("CALL", "call_x"),
        )
        val t = tmp.resolve("rollout.jsonl").also { Files.write(it, lines) }

        val rows = SessionFilesService.changedFilesIn(AgentKind.CODEX, t, proj.toString()).associateBy { it.path }
        assertEquals(setOf(target, outside.toString(), direct), rows.keys)
        assertEquals(Triple("edit", 2, 1), rows.getValue(target).let { Triple(it.op, it.adds, it.dels) })
        assertEquals(Triple("write", 1, 0), rows.getValue(outside.toString()).let { Triple(it.op, it.adds, it.dels) })
        assertEquals(1, rows.getValue(direct).edits)
        assertEquals("@@ -1,2 +1,3 @@\n a\n-b\n+c\n+d\n", SessionFilesService.fileDiffIn(AgentKind.CODEX, t, proj.toString(), "s", target).diff)
        assertEquals("@@ -0,0 +1,1 @@\n+# out\n", SessionFilesService.fileDiffIn(AgentKind.CODEX, t, proj.toString(), "s", outside.toString()).diff)
        assertEquals("# out\n", SessionFilesService.readFileIn(AgentKind.CODEX, t, proj.toString(), "s", outside.toString()).text)
    }

    @Test
    fun a_successfully_edited_outside_file_behind_a_symlink_is_still_readable() {
        // Only the changed-set rule tightened; the outside read still follows symlinks like before (a
        // dotfiles-managed ~/.zshrc is a link, and so may be a parent directory of the edited path).
        val proj = Files.createDirectories(tmp.resolve("proj"))
        val dotfiles = Files.createDirectories(tmp.resolve("dotfiles"))
        Files.writeString(dotfiles.resolve("zshrc"), "export A=1")
        val linkedFile = Files.createSymbolicLink(tmp.resolve(".zshrc"), dotfiles.resolve("zshrc"))
        Files.writeString(dotfiles.resolve("gitconfig"), "[user]")
        val linkedDir = Files.createSymbolicLink(tmp.resolve("config"), dotfiles)
        val viaDir = linkedDir.resolve("gitconfig")
        val t = claudeTranscript("Edit" to linkedFile.toString(), "Write" to viaDir.toString())

        assertEquals("export A=1", SessionFilesService.readFileIn(AgentKind.CLAUDE, t, proj.toString(), "s", linkedFile.toString()).text)
        assertEquals("[user]", SessionFilesService.readFileIn(AgentKind.CLAUDE, t, proj.toString(), "s", viaDir.toString()).text)
    }

    private companion object {
        /** A successful shell-style apply_patch output (JSON envelope with an exit code). */
        const val FN_PATCH_OK =
            """{"type":"response_item","payload":{"type":"function_call_output","call_id":"CALL","output":"{\"output\":\"Success. Updated the following files:\\nM src/App.kt\\n\",\"metadata\":{\"exit_code\":0,\"duration_seconds\":0.0}}"}}"""

        /** A successful freeform apply_patch output. */
        const val CUSTOM_PATCH_OK =
            """{"type":"response_item","payload":{"type":"custom_tool_call_output","call_id":"CALL","output":"Exit code: 0\nWall time: 0 seconds\nOutput:\nSuccess. Updated the following files:\nA docs/new.md\n"}}"""
    }
}
