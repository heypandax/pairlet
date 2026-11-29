package dev.ccpocket.app

import androidx.compose.runtime.Composable

/**
 * Compose for iOS installs a UIScreenEdgePanGestureRecognizer (UIKitBackGestureRecognizer) on the
 * ComposeUIViewController and routes it into the NavigationEvent dispatcher. Registering here lets the
 * left-edge swipe run the same ladder as Android's system back (chat → sessions → projects, overlays
 * first); without a registered handler the gesture does nothing, which is what iOS users reported.
 */
@Suppress("DEPRECATION") // BackHandler → NavigationEventHandler; same dispatcher, kept for the shared signature
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
actual fun SystemBackHandler(enabled: Boolean, onBack: () -> Unit) {
    androidx.compose.ui.backhandler.BackHandler(enabled, onBack)
}
