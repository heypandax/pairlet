package dev.ccpocket.app.ui.mermaid

/** A hidden web page that runs the diagram script. Both calls are safe from any thread. */
internal interface MermaidPage {
    /** Runs [script] and returns its string value, or null when it has none (yet). */
    suspend fun eval(script: String): String?
    fun close()
}

/** Starts loading [html] in an off-screen native web engine and returns without waiting for it to finish.
 *  Throws when the host has no usable engine. */
internal expect suspend fun openMermaidPage(html: String): MermaidPage
