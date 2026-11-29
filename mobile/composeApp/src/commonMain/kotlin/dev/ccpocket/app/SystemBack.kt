package dev.ccpocket.app

import androidx.compose.runtime.Composable

/**
 * Routes the platform back gesture/button into in-app navigation while [enabled]; when disabled
 * the system default applies (Android: leave the app). iOS routes its left-edge swipe through the
 * same handlers; desktop has no system back and navigates with the on-screen ← buttons.
 */
@Composable
expect fun SystemBackHandler(enabled: Boolean, onBack: () -> Unit)
