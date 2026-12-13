package dev.ccpocket.app.media

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import dev.ccpocket.app.data.PocketRepository
import dev.ccpocket.protocol.MAX_UPLOAD_BYTES
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class RecordVideo : ActivityResultContracts.CaptureVideo() {
    override fun createIntent(context: Context, input: Uri) =
        super.createIntent(context, input).putExtra(MediaStore.EXTRA_SIZE_LIMIT, MAX_UPLOAD_BYTES)
}

@Composable
actual fun rememberCameraAttacher(onResult: (CameraResult) -> Unit): (CaptureMode) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var output by rememberSaveable { mutableStateOf<String?>(null) }
    var mode by rememberSaveable { mutableStateOf(CaptureMode.PHOTO) }
    fun finish(ok: Boolean) {
        val file = output?.let(::File)
        output = null
        if (!ok || file == null) {
            file?.delete()
            onResult(if (!ok) CameraResult.Cancelled else CameraResult.Failed)
            return
        }
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                val capture = runCatching {
                    require(file.length() > 0)
                    if (file.extension == "jpg") {
                        CameraResult.Photo(readCameraPhoto(file))
                    } else {
                        val size = file.length()
                        val bytes = if (size > MAX_UPLOAD_BYTES) ByteArray(0) else file.readBytes()
                        CameraResult.Video(PickedFile(file.name, size, bytes, "video/mp4", file.uri(context).toString()))
                    }
                }.getOrDefault(CameraResult.Failed)
                // Successful videos stay in the app cache for local playback.
                if (capture !is CameraResult.Video || capture.file.bytes.isEmpty()) file.delete()
                capture
            }
            onResult(result)
        }
    }
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture(), ::finish)
    val video = rememberLauncherForActivityResult(RecordVideo(), ::finish)
    fun start() {
        runCatching {
            val dir = File(context.cacheDir, "captures").apply { mkdirs() }
            val file = File.createTempFile("capture-", if (mode == CaptureMode.PHOTO) ".jpg" else ".mp4", dir)
            output = file.absolutePath
            if (mode == CaptureMode.PHOTO) photo.launch(file.uri(context)) else video.launch(file.uri(context))
        }.onFailure {
            output?.let { File(it).delete() }
            output = null
            onResult(CameraResult.Failed)
        }
    }
    // Pairlet declares CAMERA for QR scanning, so even delegating to a camera app needs this grant.
    // The external camera app owns its microphone and writes only to the granted content URI.
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) start() else onResult(CameraResult.PermissionDenied)
    }
    return {
        mode = it
        if (context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) start()
        else permission.launch(Manifest.permission.CAMERA)
    }
}

private fun File.uri(context: Context): Uri =
    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", this)

// Sample before decoding (a full sensor frame can exhaust the heap) and bake in the camera's EXIF
// orientation before the shared JPEG compressor strips metadata.
private fun readCameraPhoto(file: File): ByteArray {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, options)
    options.inJustDecodeBounds = false
    options.inSampleSize = 1
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 2 * PocketRepository.IMG_MAX_DIM) {
        options.inSampleSize *= 2
    }
    val bitmap = requireNotNull(BitmapFactory.decodeFile(file.path, options))
    val orientation = ExifInterface(file).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    val matrix = Matrix().apply {
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { setRotate(90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { setRotate(-90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(-90f)
        }
    }
    val upright = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    if (upright !== bitmap) bitmap.recycle()
    val out = ByteArrayOutputStream()
    check(upright.compress(Bitmap.CompressFormat.JPEG, 90, out))
    upright.recycle()
    return out.toByteArray()
}
