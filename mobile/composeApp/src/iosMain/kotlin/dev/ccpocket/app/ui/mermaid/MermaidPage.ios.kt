package dev.ccpocket.app.ui.mermaid

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.CoreGraphics.CGRectMake
import platform.UIKit.UIApplication
import platform.UIKit.UIWindow
import platform.UIKit.setAccessibilityElementsHidden
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration
import platform.WebKit.WKWebsiteDataStore
import kotlin.coroutines.resume

@OptIn(ExperimentalForeignApi::class)
internal actual suspend fun openMermaidPage(html: String): MermaidPage = withContext(Dispatchers.Main) {
    val configuration = WKWebViewConfiguration().apply { websiteDataStore = WKWebsiteDataStore.nonPersistentDataStore() }
    val view = WKWebView(frame = CGRectMake(0.0, 0.0, 1.0, 1.0), configuration = configuration)
    view.userInteractionEnabled = false
    view.setAccessibilityElementsHidden(true)
    // WebKit throttles and may suspend a page that is in no window. One point behind the app's root view
    // counts as on screen and is never seen.
    (UIApplication.sharedApplication.keyWindow ?: UIApplication.sharedApplication.windows.firstOrNull() as? UIWindow)
        ?.insertSubview(view, atIndex = 0)
    view.loadHTMLString(html, baseURL = null)
    object : MermaidPage {
        override suspend fun eval(script: String): String? = withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                view.evaluateJavaScript(script) { value, _ -> if (cont.isActive) cont.resume(value as? String) }
            }
        }

        override fun close() {
            CoroutineScope(Dispatchers.Main).launch {
                view.stopLoading()
                view.removeFromSuperview()
            }
        }
    }
}
