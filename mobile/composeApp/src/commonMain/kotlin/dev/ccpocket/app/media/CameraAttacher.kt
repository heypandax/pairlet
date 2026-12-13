package dev.ccpocket.app.media

import androidx.compose.runtime.Composable

enum class CaptureMode { PHOTO, VIDEO }

sealed interface CameraResult {
    class Photo(val jpeg: ByteArray) : CameraResult
    class Video(val file: PickedFile) : CameraResult
    data object Cancelled : CameraResult
    data object PermissionDenied : CameraResult
    data object Failed : CameraResult
}

/** A system camera launched only on explicit request. Every outcome, including cancel, ends the capture. */
@Composable
expect fun rememberCameraAttacher(onResult: (CameraResult) -> Unit): (CaptureMode) -> Unit
