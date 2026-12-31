package com.dogscan.app.scan.imaging

import android.content.Context
import android.graphics.Bitmap
import com.dogscan.app.scan.session.Half
import com.dogscan.scan.FoundPage
import com.dogscan.scan.Look
import com.dogscan.scan.ScanEngine
import java.io.File
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.MatOfInt
import org.opencv.core.Rect
import org.opencv.core.Size
import org.opencv.imgcodecs.Imgcodecs
import org.opencv.imgproc.Imgproc

/** One per process, so the models are loaded once. */
class OpenCvImaging private constructor(private val context: Context) : Imaging {
    private val models by lazy {
        check(OpenCVLoader.initLocal()) { "OpenCV did not load" }
        copyModels()
    }
    // Camera frames get their own engine, so the live outline keeps moving while pages are processed.
    private val engine by lazy { ScanEngine(models) }
    private val liveEngine by lazy { ScanEngine(models) }
    private val lock = Any()
    private val liveLock = Any()

    override fun findPage(photo: File): FoundPage? = synchronized(lock) {
        models
        read(photo).use { engine.findPage(it) }
    }

    override fun findPageFast(frame: Bitmap): FoundPage? = synchronized(liveLock) {
        models
        Mat().use { rgba ->
            Utils.bitmapToMat(frame, rgba)
            Mat().use { bgr ->
                Imgproc.cvtColor(rgba, bgr, Imgproc.COLOR_RGBA2BGR)
                liveEngine.findPageFast(bgr)
            }
        }
    }

    override fun cut(photo: File, cut: Cut, out: File): Unit = synchronized(lock) {
        models
        var page = read(photo).use { engine.cutPage(it, cut.quad, flatten = cut.flatten) }
        try {
            rotationCode(cut.rotation)?.let { code -> page = page.replacedBy { Core.rotate(page, it, code) } }
            cut.half?.let { half ->
                val width = page.cols() / 2
                val left = if (half == Half.LEFT) 0 else page.cols() - width
                page.submat(Rect(left, 0, width, page.rows())).use { write(it, out) }
            } ?: write(page, out)
        } finally {
            page.release()
        }
    }

    override fun finish(cut: File, finish: Finish, out: File, maxSide: Int): Unit = synchronized(lock) {
        models
        var page = read(cut)
        try {
            val scale = maxSide.toDouble() / maxOf(page.cols(), page.rows())
            if (scale < 1) page = page.replacedBy { Imgproc.resize(page, it, Size(), scale, scale, Imgproc.INTER_AREA) }
            if (finish.look == Look.NONE) write(page, out)
            else engine.evenLight(page, finish.strength).use { even ->
                engine.applyLook(even, page, finish.look, finish.keepInk).use { write(it, out) }
            }
        } finally {
            page.release()
        }
    }

    override fun merge(flashOff: File, flashOn: File, out: File): Boolean = synchronized(lock) {
        models
        read(flashOff).use { off ->
            read(flashOn).use { on -> engine.mergeTwoShots(off, on)?.use { write(it, out); true } ?: false }
        }
    }

    companion object {
        private var instance: OpenCvImaging? = null

        @Synchronized
        fun get(context: Context) = instance ?: OpenCvImaging(context.applicationContext).also { instance = it }
    }

    private fun copyModels(): File {
        val folder = File(context.filesDir, "models").apply { mkdirs() }
        for (name in context.assets.list("models").orEmpty()) {
            val target = File(folder, name)
            val size = context.assets.openFd("models/$name").use { it.length }
            if (target.length() == size) continue
            context.assets.open("models/$name").use { input -> target.outputStream().use(input::copyTo) }
        }
        return folder
    }

    private fun read(file: File): Mat = Imgcodecs.imread(file.path, Imgcodecs.IMREAD_COLOR).also {
        check(!it.empty()) { "Cannot read ${file.name}" }
    }

    private fun write(picture: Mat, out: File) =
        check(Imgcodecs.imwrite(out.path, picture, MatOfInt(Imgcodecs.IMWRITE_JPEG_QUALITY, 92))) { "Cannot write ${out.name}" }

    private fun rotationCode(degrees: Int) = when (degrees) {
        90 -> Core.ROTATE_90_CLOCKWISE
        180 -> Core.ROTATE_180
        270 -> Core.ROTATE_90_COUNTERCLOCKWISE
        else -> null
    }

    private inline fun <T> Mat.use(block: (Mat) -> T): T = try {
        block(this)
    } finally {
        release()
    }

    /** Fills a new Mat and releases this one, which keeps only one full-size picture alive. */
    private inline fun Mat.replacedBy(fill: (Mat) -> Unit): Mat = Mat().also(fill).also { release() }
}
