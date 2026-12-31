package com.dogscan.scan

import kotlin.math.max
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc

/**
 * A page on its way through the warps. Where a warp reaches past the edge of the photo, the picture only holds
 * repeated pixels; [inside] (one channel) is 0 there and 255 where the photo really shows something.
 */
internal class Sheet(val picture: Mat, val inside: Mat) {
    fun remapped(x: Mat, y: Mat) = Sheet(
        Mat().also { Imgproc.remap(picture, it, x, y, Imgproc.INTER_CUBIC, Core.BORDER_REPLICATE) },
        Mat().also { Imgproc.remap(inside, it, x, y, Imgproc.INTER_NEAREST, Core.BORDER_CONSTANT, Scalar(0.0)) },
    )

    fun release() {
        picture.release()
        inside.release()
    }

    /** The page without the invented edges: cut off where a side is mostly invented, painted like the paper elsewhere. */
    fun finished(): Mat = scoped {
        val area = photographed()
        val page = picture.submat(area).own()
        val valid = inside.submat(area).own()
        val out = page.clone()
        if (Core.countNonZero(valid) == area.width * area.height) return@scoped out

        val scale = minOf(1.0, 500.0 / max(area.width, area.height))
        val known = mat().also { Imgproc.threshold(resized(valid, scale), it, 254.0, 255.0, Imgproc.THRESH_BINARY) }
        val missing = mat().also { Core.bitwise_not(known, it) }
        val paper = resized(filled(with(Lighting) { closedPaper(resized(page, scale)) }, missing), area.width, area.height)
        // Soft at the seam, and all paper from the seam outwards.
        val invented = mat().also { Core.bitwise_not(valid, it) }
        val reach = max(3, max(area.width, area.height) / 400 or 1)
        val grown = mat().also { Imgproc.dilate(invented, it, ellipse(reach)) }
        val soft = mat().also { Core.max(blurred(grown, reach / 2.0), invented, it) }
        blendInto(out, converted(paper, CvType.CV_8U), soft)
        out
    }

    /** Takes away lines from the sides, the worst first, as long as a quarter of the line is invented. */
    private fun MatScope.photographed(): Rect {
        val scale = minOf(1.0, 1000.0 / max(inside.cols(), inside.rows()))
        val small = resized(inside, scale)
        val width = small.cols()
        val values = small.toBytes()
        fun invented(from: Int, count: Int, step: Int) = (0 until count).count { values[from + it * step] != (-1).toByte() }.toDouble() / count
        var left = 0
        var top = 0
        var right = width
        var bottom = small.rows()
        // Never more than a tenth of the page in each direction, whatever the mask says.
        val most = intArrayOf(width / 10, small.rows() / 10)
        while (true) {
            val h = bottom - top
            val w = right - left
            val sides = listOf(
                if (width - w < most[0]) invented(top * width + left, h, width) else 0.0,
                if (width - w < most[0]) invented(top * width + right - 1, h, width) else 0.0,
                if (small.rows() - h < most[1]) invented(top * width + left, w, 1) else 0.0,
                if (small.rows() - h < most[1]) invented((bottom - 1) * width + left, w, 1) else 0.0,
            )
            val worst = sides.max()
            if (worst <= 0.25) break
            when (sides.indexOf(worst)) {
                0 -> left++
                1 -> right--
                2 -> top++
                else -> bottom--
            }
        }
        fun full(value: Int, of: Int, size: Int) = if (value == of) size else Math.round(value.toDouble() * size / of).toInt()
        val x = full(left, width, inside.cols())
        val y = full(top, small.rows(), inside.rows())
        return Rect(x, y, full(right, width, inside.cols()) - x, full(bottom, small.rows(), inside.rows()) - y)
    }
}
