package dev.ccpocket.app.ui.mermaid

import android.annotation.SuppressLint
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import android.webkit.WebViewClient
import dev.ccpocket.app.voice.VoiceHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.coroutines.resume

@SuppressLint("SetJavaScriptEnabled")
internal actual suspend fun openMermaidPage(html: String): MermaidPage = withContext(Dispatchers.Main) {
    var gone = false // main thread only
    val view = WebView(VoiceHost.appContext).apply {
        settings.javaScriptEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.blockNetworkLoads = true
        webViewClient = object : WebViewClient() {
            // unhandled, a dead renderer process takes the whole app down with it
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                gone = true
                view.destroy()
                return true
            }
        }
        loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
    }
    object : MermaidPage {
        override suspend fun eval(script: String): String? = withContext(Dispatchers.Main) {
            check(!gone) { "WebView renderer is gone" }
            // the callback value is JSON-encoded, so a string arrives quoted and escaped
            suspendCancellableCoroutine<String?> { cont ->
                view.evaluateJavascript(script) { if (cont.isActive) cont.resume(it) }
            }?.let { (Json.parseToJsonElement(it) as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.contentOrNull }
        }

        override fun close() {
            CoroutineScope(Dispatchers.Main).launch { if (!gone) { gone = true; view.stopLoading(); view.destroy() } }
        }
    }
}
