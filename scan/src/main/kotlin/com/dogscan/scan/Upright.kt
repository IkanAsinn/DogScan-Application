package com.dogscan.scan

import kotlin.math.min
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Rect

/** PP-LCNet_x1_0_doc_ori (Apache-2.0): is the page turned by 0, 90, 180 or 270 degrees? */
internal class Upright(private val model: OnnxModel) {
    /** The turned page, or null if it is already upright. */
    fun turn(sheet: Sheet): Sheet? = scoped {
        val page = sheet.picture
        val scale = 256.0 / min(page.cols(), page.rows())
        val small = resized(page, scale)
        val crop = small.submat(Rect((small.cols() - SIZE) / 2, (small.rows() - SIZE) / 2, SIZE, SIZE)).own()
        val input = converted(crop, CvType.CV_32F).toFloats()
        val scores = model.run(planar(input) { v, c -> (v / 255f - MEAN[c]) / STD[c] }, 1, 3, SIZE.toLong(), SIZE.toLong()).data
        val rotation = when (scores.indices.maxBy { scores[it] }) {
            1 -> Core.ROTATE_90_COUNTERCLOCKWISE
            2 -> Core.ROTATE_180
            3 -> Core.ROTATE_90_CLOCKWISE
            else -> null
        }
        if (rotation == null) null
        else Sheet(Mat().also { Core.rotate(page, it, rotation) }, Mat().also { Core.rotate(sheet.inside, it, rotation) })
    }

    private companion object {
        const val SIZE = 224
        val MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
        val STD = floatArrayOf(0.229f, 0.224f, 0.225f)
    }
}
