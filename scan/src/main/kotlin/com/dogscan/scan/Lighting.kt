package com.dogscan.scan

import kotlin.math.max
import kotlin.math.min
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc

internal object Lighting {
    private const val WHITE = 250.0

    /** Estimates the light falling on blank paper, per color channel, ignoring ink. */
    fun MatScope.paperLight(picture: Mat, longSide: Int = 700): Mat {
        val scale = min(1.0, longSide.toDouble() / max(picture.cols(), picture.rows()))
        val small = resized(picture, scale)
        val k = max(9, (max(small.cols(), small.rows()) * 0.022).toInt() or 1)
        val closed = mat().also { Imgproc.morphologyEx(small, it, Imgproc.MORPH_CLOSE, ellipse(k)) } // fills dark strokes
        val median = mat().also { Imgproc.medianBlur(closed, it, k) }
        return resized(blurred(median, k * 0.25), picture.cols(), picture.rows(), Imgproc.INTER_CUBIC)
    }

    /** Divides by the light. [strength] 0..1 is the slider in the app. */
    fun even(page: Mat, strength: Float): Mat = scoped {
        val light = paperLight(page)
        Core.max(light, Scalar(12.0, 12.0, 12.0), light)
        // 16 bit, so that values above white survive until after the blend.
        val out = mat().also { Core.divide(page, light, it, WHITE, CvType.CV_16S) }
        Core.min(out, Scalar(1.15 * WHITE, 1.15 * WHITE, 1.15 * WHITE), out)
        val s = strength.toDouble().coerceIn(0.0, 1.0)
        Mat().also {
            if (s < 1) Core.addWeighted(out, s, converted(page, CvType.CV_16S), 1 - s, 0.0, it, CvType.CV_8U)
            else out.convertTo(it, CvType.CV_8U)
        }
    }
}
