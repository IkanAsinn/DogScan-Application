package com.dogscan.scan

import com.dogscan.scan.Lighting.closedPaper
import com.dogscan.scan.Lighting.paperLight
import kotlin.math.max
import kotlin.math.min
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc

internal object Looks {
    fun apply(even: Mat, page: Mat, look: Look, keepInk: Boolean): Mat = scoped {
        val out = Mat()
        when (look) {
            Look.NONE -> page.copyTo(out)
            Look.COLOR -> lut(even, curveTable(10, 246), out)
            Look.CLEAN -> {
                val smooth = mat().also { Imgproc.bilateralFilter(even, it, 5, 18.0, 3.0) }
                lut(smooth, curveTable(35, 232, 1.1), out)
                val pictures = pictures(page)
                if (keepInk) keepColor(even, out, page, pictures)
                if (pictures != null) keepPictures(even, out, pictures)
            }
            Look.GRAY -> {
                val gray = lut(colorConverted(even, Imgproc.COLOR_BGR2GRAY), curveTable(20, 238))
                Imgproc.cvtColor(gray, out, Imgproc.COLOR_GRAY2BGR)
            }
            Look.BLACK_WHITE -> {
                val smooth = blurred(colorConverted(even, Imgproc.COLOR_BGR2GRAY), 0.8)
                val block = max(31, (max(even.cols(), even.rows()) * 0.02).toInt() or 1)
                val bw = mat().also {
                    Imgproc.adaptiveThreshold(
                        smooth, it, 255.0, Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C, Imgproc.THRESH_BINARY, block, 18.0,
                    )
                }
                Imgproc.cvtColor(bw, out, Imgproc.COLOR_GRAY2BGR)
                if (keepInk) keepColor(even, out, page, pictures(page))
            }
        }
        out
    }

    /** Printed photos on the page, at no more than 700 px, or null. */
    private fun MatScope.pictures(page: Mat): Mat? =
        pictureAreas(closedPaper(resized(page, min(1.0, 700.0 / max(page.cols(), page.rows())))))

    /** Photos get the gentle curve of [Look.COLOR]: the strong one for text would eat their dark and light parts. */
    private fun MatScope.keepPictures(even: Mat, out: Mat, pictures: Mat) {
        val mask = resized(blurred(pictures, 1.5), out.cols(), out.rows())
        val area = nonZeroBounds(mask) ?: return
        blendInto(out.submat(area).own(), lut(even.submat(area).own(), curveTable(10, 246)), mask.submat(area).own())
    }

    /**
     * Map (0..255) of stamps, signatures and other colored ink, also pale ones, at no more than 700 px.
     *
     * Works on the picture before the light is evened (evening it per channel takes color out of a pale
     * stamp). Black ink on tinted paper has the paper's tint times its darkness; anything else is colored.
     */
    private fun MatScope.colorArea(page: Mat): Mat {
        val scale = min(1.0, 700.0 / max(page.cols(), page.rows()))
        val small = resized(page, scale)
        val light = converted(paperLight(small), CvType.CV_32F)
        val level = mat().also { Core.transform(light, it, row(1f / 3, 1f / 3, 1f / 3)) }
        Core.max(level, Scalar(12.0), level)
        val ratio = converted(small, CvType.CV_32F)
        Core.divide(ratio, threeChannels(level), ratio)
        val x = blurred(ratio, 1.2)
        val lum = threeChannels(mat().also { Core.transform(x, it, row(1f / 3, 1f / 3, 1f / 3)) })
        val color = mat().also { Core.subtract(x, lum, it) }

        // A wide median gives the tint of the bare paper around each spot.
        val quarter = resized(color, 0.25)
        val k = max(5, (min(quarter.cols(), quarter.rows()) * 0.5).toInt() or 1)
        val bytes = converted(quarter, CvType.CV_8U, 400.0, 127.5) // 127.5 truncates like the reference
        val median = mat().also { Imgproc.medianBlur(bytes, it, k) }
        val wide = blurred(converted(median, CvType.CV_32F), k / 6.0)
        val tint = resized(wide, color.cols(), color.rows())
        tint.convertTo(tint, CvType.CV_32F, 1.0 / 400, -128.0 / 400)

        Core.multiply(tint, lum, tint)
        val difference = mat().also { Core.subtract(color, tint, it) }
        val smooth = blurred(difference, 3.5)
        Core.multiply(smooth, smooth, smooth)
        val distance = mat().also { Core.transform(smooth, it, row(1f, 1f, 1f)) }
        Core.sqrt(distance, distance)
        val sorted = distance.toFloats().also { it.sort() }
        val typical = (sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2.0

        // (d - typical - 0.012) / 0.010, clipped to 0..1 by the 8-bit conversion.
        val mask = converted(distance, CvType.CV_8U, 255 / 0.010, -(typical + 0.012) * 255 / 0.010)
        val grown = mat().also { Imgproc.dilate(mask, it, ellipse(35)) }
        return blurred(grown, 4.0)
    }

    private fun MatScope.row(vararg values: Float): Mat =
        Mat(1, values.size, CvType.CV_32F).own().also { it.put(0, 0, values) }

    /** Pale stamps and colored ink must survive the whitening, in their own color. Changes [out]. */
    private fun MatScope.keepColor(even: Mat, out: Mat, page: Mat, pictures: Mat?) {
        val ink = colorArea(page)
        if (pictures != null) ink.setTo(Scalar(0.0), pictures) // photos have their own colors
        val mask = resized(ink, out.cols(), out.rows())
        // Stamps cover little of a page, so the full-size work is limited to where the mask is set.
        val area = nonZeroBounds(mask) ?: return
        val smooth = blurred(even.submat(area).own(), 0.8)

        // Same picture, more ink, paper still white: 252 - max(246 - e, 0) * 1.6, then more saturation.
        // Held in eighths of a level in 16 bit, to stay precise without full-size float pictures.
        val boost = ShortArray(256) { Math.round((252 - max(246 - it, 0) * 1.6f) * 8).toShort() }
        val table = Mat(1, 256, CvType.CV_16S).own().also { it.put(0, 0, boost) }
        val strong = lut(smooth, table)
        // grey + (ink - grey) * 1.8 written as one matrix.
        val own = 1.8f - 0.8f / 3
        val other = -0.8f / 3
        val saturate = Mat(3, 3, CvType.CV_32F).own()
        saturate.put(0, 0, floatArrayOf(own, other, other, other, own, other, other, other, own))
        Core.transform(strong, strong, saturate)
        val vivid = converted(strong, CvType.CV_8U, 1.0 / 8)

        val text = lut(even.submat(area).own(), curveTable(35, 232, 1.1)) // black text next to a stamp stays black
        Core.min(text, vivid, vivid)
        blendInto(out.submat(area).own(), vivid, mask.submat(area).own())
    }
}
