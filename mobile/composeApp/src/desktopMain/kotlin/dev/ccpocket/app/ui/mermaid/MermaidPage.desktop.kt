package dev.ccpocket.app.ui.mermaid

import javafx.application.Platform
import javafx.embed.swing.JFXPanel
import javafx.scene.web.WebEngine
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private val toolkit by lazy {
    JFXPanel() // starts the shared JavaFX toolkit, as the HTML preview does
    Platform.setImplicitExit(false)
}

private suspend fun <T> onFx(block: () -> T): T = suspendCancellableCoroutine { cont ->
    Platform.runLater {
        if (cont.isActive) runCatching(block).fold({ cont.resume(it) }, { cont.resumeWithException(it) })
    }
}

internal actual suspend fun openMermaidPage(html: String): MermaidPage {
    toolkit
    val engine = onFx {
        WebEngine().apply {
            setCreatePopupHandler { null }
            loadContent(html, "text/html")
        }
    }
    return object : MermaidPage {
        override suspend fun eval(script: String): String? = onFx { engine.executeScript(script) as? String }

        override fun close() = Platform.runLater { engine.loadWorker.cancel(); engine.load(null) }
    }
}
