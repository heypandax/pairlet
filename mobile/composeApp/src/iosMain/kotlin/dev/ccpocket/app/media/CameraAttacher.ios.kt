package dev.ccpocket.app.media

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import dev.ccpocket.app.data.PocketRepository
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVMediaTypeAudio
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.requestAccessForMediaType
import platform.Foundation.NSURL
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIImagePickerController
import platform.UIKit.UIImagePickerControllerCameraCaptureMode.UIImagePickerControllerCameraCaptureModePhoto
import platform.UIKit.UIImagePickerControllerCameraCaptureMode.UIImagePickerControllerCameraCaptureModeVideo
import platform.UIKit.UIImagePickerControllerDelegateProtocol
import platform.UIKit.UIImagePickerControllerMediaURL
import platform.UIKit.UIImagePickerControllerOriginalImage
import platform.UIKit.UIImagePickerControllerQualityTypeMedium
import platform.UIKit.UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypeCamera
import platform.UIKit.UIModalPresentationFullScreen
import platform.UIKit.UINavigationControllerDelegateProtocol
import platform.UniformTypeIdentifiers.UTTypeImage
import platform.UniformTypeIdentifiers.UTTypeMovie
import platform.darwin.NSObject
import kotlin.coroutines.resume

// UIImagePickerController holds its delegate weakly.
private var activeCamera: CameraDelegate? = null

private class CameraDelegate(
    val complete: (UIImagePickerController, UIImage?, NSURL?) -> Unit,
    val cancel: () -> Unit,
) : NSObject(), UIImagePickerControllerDelegateProtocol, UINavigationControllerDelegateProtocol {
    override fun imagePickerControllerDidCancel(picker: UIImagePickerController) {
        picker.dismissViewControllerAnimated(true, completion = null)
        activeCamera = null
        cancel()
    }

    override fun imagePickerController(picker: UIImagePickerController, didFinishPickingMediaWithInfo: Map<Any?, *>) {
        val photo = didFinishPickingMediaWithInfo[UIImagePickerControllerOriginalImage] as? UIImage
        val movie = didFinishPickingMediaWithInfo[UIImagePickerControllerMediaURL] as? NSURL
        complete(picker, photo, movie)
    }
}

private suspend fun requestAccess(type: String?): Boolean = suspendCancellableCoroutine { cont ->
    AVCaptureDevice.requestAccessForMediaType(type) { granted -> cont.resume(granted) }
}

@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun rememberCameraAttacher(onResult: (CameraResult) -> Unit): (CaptureMode) -> Unit {
    val scope = rememberCoroutineScope()
    return { mode ->
        scope.launch {
            val video = mode == CaptureMode.VIDEO
            val camera = UIImagePickerControllerSourceTypeCamera
            val type = if (video) UTTypeMovie.identifier else UTTypeImage.identifier
            if (!UIImagePickerController.isSourceTypeAvailable(camera) ||
                UIImagePickerController.availableMediaTypesForSourceType(camera)?.contains(type) != true
            ) {
                onResult(CameraResult.Failed)
                return@launch
            }
            if (!requestAccess(AVMediaTypeVideo) || (video && !requestAccess(AVMediaTypeAudio))) {
                onResult(CameraResult.PermissionDenied)
                return@launch
            }
            val top = topViewController()
            if (top == null || activeCamera != null || !scope.isActive) {
                onResult(CameraResult.Failed)
                return@launch
            }
            val delegate = CameraDelegate(
                complete = { picker, photo, movie ->
                    // The movie URL is picker-owned. Copy it off the main thread before dismissing,
                    // even if the composer disappears while the camera is up.
                    val job = scope.launch {
                        val result = withContext(Dispatchers.Default) {
                            when {
                                photo != null -> resizePhoto(photo, PocketRepository.IMG_MAX_DIM)
                                    ?.let { UIImageJPEGRepresentation(it, 0.9) }?.toByteArray()?.let(CameraResult::Photo)
                                movie != null -> copyToOwnTemp(movie)?.let(::readPickedUrl)
                                    ?.takeIf { it.size > 0 }?.let(CameraResult::Video)
                                else -> null
                            }
                        }
                        onResult(result ?: CameraResult.Failed)
                    }
                    job.invokeOnCompletion {
                        platform.darwin.dispatch_async(platform.darwin.dispatch_get_main_queue()) {
                            picker.dismissViewControllerAnimated(true, completion = null)
                            activeCamera = null
                        }
                    }
                },
                cancel = { onResult(CameraResult.Cancelled) },
            )
            activeCamera = delegate
            val picker = UIImagePickerController()
            picker.sourceType = camera
            picker.mediaTypes = listOf(type)
            picker.cameraCaptureMode = if (video) UIImagePickerControllerCameraCaptureModeVideo else UIImagePickerControllerCameraCaptureModePhoto
            if (video) picker.videoQuality = UIImagePickerControllerQualityTypeMedium
            picker.modalPresentationStyle = UIModalPresentationFullScreen
            picker.delegate = delegate
            top.presentViewController(picker, animated = true, completion = null)
        }
    }
}
