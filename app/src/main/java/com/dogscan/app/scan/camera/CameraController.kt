package com.dogscan.app.scan.camera

import android.content.Context
import android.graphics.Bitmap
import android.util.Size
import android.view.Surface
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.dogscan.app.scan.imaging.turned
import java.io.File
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

enum class Flash { OFF, ON, AUTO, TORCH }

/** CameraX behind the viewfinder. Preview, analysis and capture all use 4:3, so their pictures match. */
class CameraController(private val context: Context) {
    val view = PreviewView(context).apply {
        scaleType = PreviewView.ScaleType.FILL_CENTER
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
    }
    private val analysisThread = Executors.newSingleThreadExecutor()
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var capture: ImageCapture? = null
    private var released = false

    /** [onFrame] runs on a background thread with upright frames; frames are dropped while it is busy. */
    fun bind(owner: LifecycleOwner, onFrame: (Bitmap) -> Unit, onReady: (hasFlash: Boolean) -> Unit, onError: () -> Unit) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (released) return@addListener
            runCatching {
                val cameras = future.get()
                val rotation = view.display?.rotation ?: Surface.ROTATION_0
                val preview = Preview.Builder().setResolutionSelector(selector(null)).setTargetRotation(rotation).build()
                    .also { it.surfaceProvider = view.surfaceProvider }
                val still = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                    .setResolutionSelector(selector(Size(4160, 3120)))
                    .setTargetRotation(rotation).build()
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(selector(Size(640, 480)))
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setTargetRotation(rotation).build()
                analysis.setAnalyzer(analysisThread) { image ->
                    image.use {
                        val frame = it.toBitmap()
                        val upright = frame.turned(it.imageInfo.rotationDegrees)
                        runCatching { onFrame(upright) }
                        if (upright !== frame) upright.recycle()
                        frame.recycle()
                    }
                }
                cameras.unbindAll()
                val selector = if (cameras.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) CameraSelector.DEFAULT_BACK_CAMERA
                else CameraSelector.DEFAULT_FRONT_CAMERA
                val bound = cameras.bindToLifecycle(owner, selector, preview, still, analysis)
                provider = cameras
                camera = bound
                capture = still
                onReady(bound.cameraInfo.hasFlashUnit())
            }.onFailure { onError() }
        }, ContextCompat.getMainExecutor(context))
    }

    fun setFlash(flash: Flash) {
        camera?.cameraControl?.enableTorch(flash == Flash.TORCH)
        capture?.flashMode = when (flash) {
            Flash.ON -> ImageCapture.FLASH_MODE_ON
            Flash.AUTO -> ImageCapture.FLASH_MODE_AUTO
            Flash.OFF, Flash.TORCH -> ImageCapture.FLASH_MODE_OFF
        }
    }

    /** [x] and [y] are pixels of [view]. */
    fun focus(x: Float, y: Float) {
        val point = view.meteringPointFactory.createPoint(x, y)
        camera?.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(point).build())
    }

    suspend fun takePicture(out: File): File = suspendCoroutine { result ->
        val still = capture ?: return@suspendCoroutine result.resumeWithException(IllegalStateException("No camera"))
        still.takePicture(
            ImageCapture.OutputFileOptions.Builder(out).build(), ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) = result.resume(out)
                override fun onError(exception: ImageCaptureException) = result.resumeWithException(exception)
            },
        )
    }

    fun release() {
        released = true
        provider?.unbindAll()
        analysisThread.shutdown()
    }

    private fun selector(size: Size?) = ResolutionSelector.Builder()
        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
        .apply {
            if (size != null) setResolutionStrategy(ResolutionStrategy(size, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
        }
        .build()
}
