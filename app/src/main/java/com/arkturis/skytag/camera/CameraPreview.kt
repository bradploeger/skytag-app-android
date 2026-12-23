package com.arkturis.skytag.camera

import android.graphics.Bitmap
import android.hardware.camera2.CameraCharacteristics
import android.util.Range
import android.util.Size
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner

/** Optics of the back camera, used to match the overlay to the preview. */
data class LensInfo(val focalMm: Float, val sensorLongMm: Float, val streamAspect: Float)

/**
 * Reads the picture now on screen, to find the sun or moon while sighting. The picture is used on the spot and thrown
 * away: it's never saved or sent anywhere.
 */
class PreviewReader {
    internal var view: PreviewView? = null

    /** Null before the camera has started. Call on the main thread. */
    fun picture(): Bitmap? = runCatching { view?.bitmap }.getOrNull()
}

/**
 * Live camera preview only. No ImageCapture, VideoCapture or ImageAnalysis use case is bound, so frames are never saved
 * or sent anywhere. The only thing that ever looks at the picture is [PreviewReader].
 */
@OptIn(ExperimentalCamera2Interop::class)
@Composable
fun CameraPreview(
    modifier: Modifier = Modifier,
    lowExposure: Boolean = false,
    reader: PreviewReader? = null,
    onLens: (LensInfo?) -> Unit,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            // SurfaceView path: the camera frames go straight to the display compositor instead of being
            // copied through a texture each frame, which uses noticeably less GPU and battery.
            implementationMode = PreviewView.ImplementationMode.PERFORMANCE
        }
    }
    var camera by remember { mutableStateOf<Camera?>(null) }
    // Darker preview while sighting the sun or moon, so the disc isn't a washed-out blob.
    LaunchedEffect(camera, lowExposure) {
        val cam = camera ?: return@LaunchedEffect
        val state = cam.cameraInfo.exposureState
        if (!state.isExposureCompensationSupported) return@LaunchedEffect
        runCatching { cam.cameraControl.setExposureCompensationIndex(if (lowExposure) state.exposureCompensationRange.lower else 0) }
    }
    DisposableEffect(reader) {
        reader?.view = previewView
        onDispose { reader?.view = null }
    }
    DisposableEffect(owner) {
        val future = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        future.addListener({
            val p = runCatching { future.get() }.getOrNull() ?: return@addListener onLens(null)
            provider = p
            // A preview only has to look right on the phone's screen: about 960×720 at 10-15 fps is plenty
            // (low power mode too), rather than the camera's maximum.
            val target = Size(960, 720)
            val preview = Preview.Builder()
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                        .setResolutionStrategy(
                            ResolutionStrategy(target, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER),
                        )
                        .build(),
                )
                .setTargetFrameRate(Range(10, 15))
                .build()
            preview.setSurfaceProvider(previewView.surfaceProvider)
            runCatching {
                p.unbindAll()
                val bound = p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview)
                camera = bound
                val info = Camera2CameraInfo.from(bound.cameraInfo)
                val focal = info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
                val size = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
                val res = preview.resolutionInfo?.resolution
                val aspect = res?.let { maxOf(it.width, it.height).toFloat() / minOf(it.width, it.height) } ?: (4f / 3f)
                onLens(
                    if (focal != null && size != null && focal > 0f) {
                        LensInfo(focal, maxOf(size.width, size.height), aspect)
                    } else null,
                )
            }.onFailure { onLens(null) }
        }, ContextCompat.getMainExecutor(context))
        onDispose { provider?.unbindAll(); camera = null }
    }
    AndroidView(factory = { previewView }, modifier = modifier)
}
