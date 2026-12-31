package com.dogscan.scan

import kotlin.math.abs
import kotlin.math.max
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfInt
import org.opencv.core.MatOfPoint
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc

/**
 * Finds printed photos and colored boxes on a page: a mask with 255 on them, or null if there are none.
 *
 * [closed] is the page with its writing painted over. A shadow also makes paper darker, but it keeps the color of the
 * paper and has a soft inside, while a picture has other colors or a lively inside.
 */
internal fun MatScope.pictureAreas(closed: Mat): Mat? {
    val width = closed.cols()
    val height = closed.rows()

    // The paper level around each place: the brightest wide neighborhood.
    val quarter = resized(closed, 0.25)
    val wide = max(5, (max(width, height) * 0.075).toInt() or 1)
    val bright = mat().also { Imgproc.morphologyEx(quarter, it, Imgproc.MORPH_CLOSE, ellipse(wide)) }
    val paper = resized(blurred(bright, wide * 0.15), width, height).toBytes()
    val page = closed.toBytes()
    val gray = colorConverted(closed, Imgproc.COLOR_BGR2GRAY)
    val steep = mat().also { Imgproc.morphologyEx(gray, it, Imgproc.MORPH_GRADIENT, ellipse(5)) }.toBytes()
    val level = gray.toBytes()

    val count = width * height
    val tint = FloatArray(count) // how far the color is from the color of the paper
    val sure = ByteArray(count)
    val perhaps = ByteArray(count)
    for (i in 0 until count) {
        fun ratio(channel: Int) = (page[3 * i + channel].toInt() and 255) / max(12f, (paper[3 * i + channel].toInt() and 255).toFloat())
        val b = ratio(0)
        val g = ratio(1)
        val r = ratio(2)
        val mean = (b + g + r) / 3
        tint[i] = max(abs(b - mean), max(abs(g - mean), abs(r - mean))) / max(mean, 0.1f)
        if (mean < 0.80f || tint[i] > 0.10f) sure[i] = -1
        if (mean < 0.92f || tint[i] > 0.05f) perhaps[i] = -1
    }
    fun mask(values: ByteArray) = Mat(height, width, CvType.CV_8U).own().also { it.put(0, 0, values) }
    val solid = mat().also { Imgproc.morphologyEx(mask(sure), it, Imgproc.MORPH_OPEN, ellipse(7)) }
    Imgproc.morphologyEx(solid, solid, Imgproc.MORPH_CLOSE, ellipse(9))

    val labelMat = mat()
    val parts = Imgproc.connectedComponents(solid, labelMat, 8, CvType.CV_32S)
    if (parts < 2) return null
    val labels = IntArray(count).also { labelMat.get(0, 0, it) }
    val area = IntArray(parts)
    val tints = DoubleArray(parts)
    val lively = IntArray(parts)
    for (i in 0 until count) {
        val label = labels[i]
        area[label]++
        tints[label] += tint[i].toDouble()
        if ((steep[i].toInt() and 255) > 0.12f * max(12, level[i].toInt() and 255)) lively[label]++
    }

    val out = Mat.zeros(height, width, CvType.CV_8U).own()
    val loose = mask(perhaps)
    for (label in 1 until parts) {
        if (area[label] < count * 0.002) continue
        if (tints[label] / area[label] < 0.10 && lively[label] < area[label] / 2) continue
        val part = mat().also { Core.inRange(labelMat, Scalar(label.toDouble()), Scalar(label.toDouble()), it) }
        // Pale corners of a photo belong to it as well, as far as they are close to the sure part.
        repeat(4) {
            Imgproc.dilate(part, part, ellipse(9))
            Core.bitwise_and(part, loose, part)
        }
        fillOutline(part, out)
    }
    return if (Core.countNonZero(out) == 0) null else out
}

/** Paints the convex outline of [part] into [out]. */
private fun MatScope.fillOutline(part: Mat, out: Mat) {
    val contours = ArrayList<MatOfPoint>()
    Imgproc.findContours(part, contours, mat(), Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
    val points = contours.flatMap { it.toList() }
    contours.forEach { it.release() }
    if (points.isEmpty()) return
    val all = MatOfPoint(*points.toTypedArray()).own()
    val hull = MatOfInt().own().also { Imgproc.convexHull(all, it) }
    val outline = MatOfPoint(*hull.toArray().map { points[it] }.toTypedArray()).own()
    Imgproc.fillConvexPoly(out, outline, Scalar(255.0))
}

/**
 * [picture] (BGR, 8 bit) with everything under [mask] replaced by a smooth mix of what surrounds it.
 * Wider and wider blurs reach into large areas; the result is 32-bit float.
 */
internal fun MatScope.filled(picture: Mat, mask: Mat): Mat {
    val source = converted(picture, CvType.CV_32F)
    val known = mat().also { Core.bitwise_not(mask, it) }
    val weight = converted(known, CvType.CV_32F, 1.0 / 255)
    val out = source.clone().own()
    if (Core.countNonZero(known) < mask.total() * 0.03) {
        // Nothing but picture: take plain white light as bright as its brightest part.
        val values = colorConverted(picture, Imgproc.COLOR_BGR2GRAY).toBytes().map { it.toInt() and 255 }.sorted()
        val white = values[(values.size - 1) * 98 / 100].toDouble()
        return out.also { it.setTo(Scalar(white, white, white)) }
    }
    val outside = mat().also { Core.multiply(source, threeChannels(weight), it) }
    val open = mask.clone().own() // what is still to be filled
    var sigma = 4.0
    while (Core.countNonZero(open) > 0 && sigma < 3000) {
        // Wide blurs on a small copy cost the same as narrow ones.
        val shrink = 4.0 / sigma
        val w = resized(blurred(resized(weight, shrink), 4.0), mask.cols(), mask.rows())
        val sum = resized(blurred(resized(outside, shrink), 4.0), mask.cols(), mask.rows())
        val enough = mat().also { Core.compare(w, Scalar(0.05), it, Core.CMP_GT) }
        Core.bitwise_and(enough, open, enough)
        Core.max(w, Scalar(1e-3), w)
        Core.divide(sum, threeChannels(w), sum)
        sum.copyTo(out, enough)
        open.setTo(Scalar(0.0), enough)
        sigma *= 2
    }
    val soft = blurred(out, 6.0)
    soft.copyTo(out, mask)
    return out
}
