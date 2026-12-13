package dev.ccpocket.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.text.AnnotatedString
import dev.ccpocket.app.advanceFrameAndWait
import dev.ccpocket.app.data.PocketRepository
import dev.ccpocket.app.resources.Res
import dev.ccpocket.app.resources.file_not_found
import dev.ccpocket.app.resources.file_retry
import dev.ccpocket.app.str
import dev.ccpocket.app.theme.PocketTheme
import dev.ccpocket.protocol.FileContent
import dev.ccpocket.protocol.FileDiff
import dev.ccpocket.protocol.ReadFile
import dev.ccpocket.protocol.ReadFileDiff
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlin.test.Test
import kotlin.test.assertEquals

/** The phone's file viewer offers the file's path in its header, whatever the file's state. */
@OptIn(ExperimentalTestApi::class)
class FileViewerCopyPathTest {
    @Suppress("DEPRECATION")
    private class Clipboard : ClipboardManager {
        var copied: AnnotatedString? = null
        override fun getText() = copied
        override fun setText(annotatedString: AnnotatedString) { copied = annotatedString }
    }

    private fun copiedFromHeader(path: String, content: FileContent?): String? {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val clipboard = Clipboard()
        val repo = PocketRepository(scope).apply {
            workdir.value = WORKDIR
            viewedFilePath.value = path
            viewedFile.value = content
        }
        try {
            runDesktopComposeUiTest(402, 874) {
                setContent {
                    CompositionLocalProvider(LocalClipboardManager provides clipboard) {
                        PocketTheme { FileViewerScreen(repo, onBack = {}) }
                    }
                }
                advanceFrameAndWait()
                onNodeWithTag(FILE_VIEWER_COPY_PATH_TAG).performClick()
                advanceFrameAndWait()
            }
        } finally {
            scope.cancel()
        }
        return clipboard.copied?.text
    }

    @Test
    fun aRelativePathCopiesAsTheAbsolutePathUnderTheWorkdir() {
        val content = FileContent(WORKDIR, "sid", "docs/设计说明.txt", text = "hello")
        assertEquals("$WORKDIR/docs/设计说明.txt", copiedFromHeader("docs/设计说明.txt", content))
    }

    @Test
    fun aPlannedRelativeFileUsesTheSamePathForOpenCopyAndRetry() {
        val relative = "_local/example-20260101/NOTES.md"
        val target = "$WORKDIR/$relative"
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val reads = mutableListOf<String>()
        val diffs = mutableListOf<String>()
        val repo = PocketRepository(scope).apply {
            workdir.value = WORKDIR
            sessionKey.value = "sid"
            onSendForTest = {
                if (it is ReadFile) reads += it.path
                if (it is ReadFileDiff) diffs += it.path
            }
        }
        try {
            val opener = RemotePathOpener(repo::openTappedFile)
            val link = recognizeEntities(inline("Writing into `$relative`."), WORKDIR, opener::exists).single()
            assertEquals(target, link.copyValue)
            opener.open(link.target)
            assertEquals(listOf(relative), reads)
            repo.receiveForTest(FileContent(WORKDIR, "sid", relative, ok = false, error = "that file no longer exists on the computer"))
            repo.receiveForTest(FileDiff(WORKDIR, "sid", relative, ok = false, error = "not a file this session changed"))
            runDesktopComposeUiTest(402, 874) {
                setContent { PocketTheme { FileViewerScreen(repo, onBack = {}) } }
                advanceFrameAndWait()
                onNodeWithText(str(Res.string.file_not_found)).assertExists()
                onNodeWithText(str(Res.string.file_retry)).performClick()
                advanceFrameAndWait()
                assertEquals(listOf(relative, relative), reads)
                assertEquals(reads, diffs)
                runOnUiThread { repo.receiveForTest(FileContent(WORKDIR, "sid", relative, text = "Ready")) }
                advanceFrameAndWait()
                onNodeWithText("Ready").assertExists()
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun anAbsolutePathCopiesVerbatimEvenWhileLoading() {
        assertEquals("/srv/other/notes.txt", copiedFromHeader("/srv/other/notes.txt", content = null))
    }

    private companion object { const val WORKDIR = "/Users/alex/app" }
}
