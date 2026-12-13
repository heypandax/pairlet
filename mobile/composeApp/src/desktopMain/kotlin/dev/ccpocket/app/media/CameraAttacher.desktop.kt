package dev.ccpocket.app.media

import androidx.compose.runtime.Composable

// Only used by the mobile UI when mounted in desktop tests.
@Composable
actual fun rememberCameraAttacher(onResult: (CameraResult) -> Unit): (CaptureMode) -> Unit =
    { onResult(CameraResult.Failed) }
