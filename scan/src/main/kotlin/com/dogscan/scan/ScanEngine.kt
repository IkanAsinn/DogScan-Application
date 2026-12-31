package com.dogscan.scan

import java.io.Closeable
import java.io.File
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar

/**
 * Turns a photo of paper into a clean page. All pictures are 8-bit BGR. Functions never change their input
 * and return a new Mat that the caller releases. Safe to call from any one thread at a time.
 *
 * [models] is a folder with docaligner-lcnet100.onnx, doc_ori.onnx and uvdoc_grid.onnx.
 */
class ScanEngine(private val models: File) : Closeable {
    private val finderModel = OnnxModel(File(models, "docaligner-lcnet100.onnx"))
    private val uprightModel = OnnxModel(File(models, "doc_ori.onnx"))
    private val flattenModel = OnnxModel(File(models, "uvdoc_grid.onnx"))

    private val finder = PageFinder(finderModel)
    private val upright = Upright(uprightModel)
    private val flattener = Flattener(flattenModel)

    /** Slow and exact, for a taken photo. */
    fun findPage(photo: Mat): FoundPage? = finder.find(photo)

    /** One quick pass for camera frames. */
    fun findPageFast(frame: Mat): FoundPage? = finder.findFast(frame)

    /** Cuts the page out, straightens it, optionally turns it upright and flattens curved paper. */
    fun cutPage(photo: Mat, quad: Quad, flatten: Boolean = true, upright: Boolean = true): Mat {
        // A quad covering the whole photo means "no page found": warping it would only invent borders.
        val whole = quad == Quad.whole(photo.cols(), photo.rows())
        if (whole && !flatten && !upright) return photo.clone()
        var sheet = if (whole) Sheet(photo.clone(), Mat(photo.size(), CvType.CV_8U, Scalar(255.0)))
        // The margin gives the flattener room around curved edges.
        else straighten(photo, quad, if (flatten) FLATTEN_MARGIN else 0f)

        // Each full-size step is released as soon as the next one exists, to keep the peak memory low.
        fun advance(next: Sheet?) {
            if (next == null) return
            sheet.release()
            sheet = next
        }
        if (upright) advance(this.upright.turn(sheet))
        if (flatten) {
            advance(flattener.flatten(sheet))
            advance(levelLines(sheet))
        }
        return sheet.finished().also { sheet.release() }
    }

    /** Removes shadows and tint. [strength] from 0 (as photographed) to 1. */
    fun evenLight(page: Mat, strength: Float = 1f): Mat = Lighting.even(page, strength)

    /** [even] is the result of [evenLight] for [page]. [keepInk] keeps stamps and signatures in color. */
    fun applyLook(even: Mat, page: Mat, look: Look, keepInk: Boolean = true): Mat =
        Looks.apply(even, page, look, keepInk)

    /** Joins a photo without flash and one with flash. Returns null when they cannot be matched. */
    fun mergeTwoShots(flashOff: Mat, flashOn: Mat): Mat? = TwoShots.merge(flashOff, flashOn)

    override fun close() {
        finderModel.close()
        uprightModel.close()
        flattenModel.close()
    }

    private companion object {
        const val FLATTEN_MARGIN = 0.06f
    }
}
