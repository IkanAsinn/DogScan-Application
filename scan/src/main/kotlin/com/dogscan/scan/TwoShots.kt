package com.dogscan.scan

import kotlin.math.abs
import kotlin.math.max
import org.opencv.calib3d.Calib3d
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.MatOfDMatch
import org.opencv.core.MatOfKeyPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.features2d.BFMatcher
import org.opencv.features2d.SIFT
import org.opencv.imgproc.Imgproc

/** Takes each area from the shot where it is readable: glare comes out of the flash shot, shadow out of the other. */
internal object TwoShots {
    fun merge(flashOff: Mat, flashOn: Mat): Mat? = scoped {
        val scale = 1000.0 / max(flashOff.cols(), flashOff.rows())
        val off = colorConverted(resized(flashOff, scale), Imgproc.COLOR_BGR2GRAY)
        val on = colorConverted(resized(flashOn, scale), Imgproc.COLOR_BGR2GRAY)
        val transform = align(off, on) ?: return@scoped null

        // From the small pictures back to full size: S^-1 H S.
        val h = DoubleArray(9).also { transform.get(0, 0, it) }
        val d = doubleArrayOf(scale, scale, 1.0)
        for (i in 0 until 9) h[i] *= d[i % 3] / d[i / 3]
        transform.put(0, 0, *h)

        val size = Size(flashOff.cols().toDouble(), flashOff.rows().toDouble())
        val moved = mat().also {
            Imgproc.warpPerspective(flashOn, it, transform, size, Imgproc.INTER_CUBIC, Core.BORDER_REPLICATE)
        }
        val mask = glare(moved)
        val out = Lighting.even(moved, 1f)
        nonZeroBounds(mask)?.let { area ->
            // Evened as a whole page, because the light estimate needs the surroundings.
            val other = Lighting.even(flashOff, 1f).own()
            blendInto(out.submat(area).own(), other.submat(area).own(), mask.submat(area).own())
        }
        out
    }

    /** Homography from [on] to [off], or null when the shots do not match. */
    private fun MatScope.align(off: Mat, on: Mat): Mat? {
        val clahe = Imgproc.createCLAHE(3.0, Size(8.0, 8.0))
        val sift = SIFT.create(4000)
        val offKeys = MatOfKeyPoint().own()
        val onKeys = MatOfKeyPoint().own()
        val offDescriptors = mat()
        val onDescriptors = mat()
        sift.detectAndCompute(mat().also { clahe.apply(off, it) }, mat(), offKeys, offDescriptors)
        // Saturated pixels are judged on the picture before equalisation.
        val usable = mat().also { Core.inRange(on, Scalar(0.0), Scalar(245.0), it) }
        sift.detectAndCompute(mat().also { clahe.apply(on, it) }, usable, onKeys, onDescriptors)
        if (offDescriptors.rows() < 2 || onDescriptors.rows() < 2) return null

        val matches = ArrayList<MatOfDMatch>()
        BFMatcher.create().knnMatch(onDescriptors, offDescriptors, matches, 2)
        matches.forEach { it.own() }
        val a = offKeys.toArray()
        val b = onKeys.toArray()
        val from = ArrayList<Point>()
        val to = ArrayList<Point>()
        // The shots are under a second apart, so a letter can only match a letter that is close by.
        val reach = 0.12 * max(off.cols(), off.rows())
        for (pair in matches) {
            val two = pair.toArray()
            if (two.size < 2) continue
            val (m, n) = two
            if (m.distance < 0.8f * n.distance && (b[m.queryIdx].pt - a[m.trainIdx].pt).length() < reach) {
                from.add(b[m.queryIdx].pt)
                to.add(a[m.trainIdx].pt)
            }
        }
        if (from.size < MIN_MATCHES) return null

        val inliers = mat()
        val transform = Calib3d.findHomography(
            MatOfPoint2f(*from.toTypedArray()).own(), MatOfPoint2f(*to.toTypedArray()).own(),
            Calib3d.USAC_MAGSAC, 2.0, inliers, 5000, 0.999,
        ).own()
        if (transform.empty() || Core.countNonZero(inliers) < MIN_MATCHES) return null
        val w = off.cols().toDouble()
        val h = off.rows().toDouble()
        val corners = MatOfPoint2f(Point(0.0, 0.0), Point(w, 0.0), Point(w, h), Point(0.0, h)).own()
        val mapped = MatOfPoint2f().own()
        Core.perspectiveTransform(corners, mapped, transform)
        val moved = corners.toArray().zip(mapped.toArray()).maxOf { (p, q) -> max(abs(q.x - p.x), abs(q.y - p.y)) }
        return if (moved > 0.15 * max(w, h)) null else transform
    }

    /** Soft mask of the blown-out areas of the flash shot. */
    private fun MatScope.glare(on: Mat): Mat {
        val width = on.cols()
        val smooth = blurred(colorConverted(on, Imgproc.COLOR_BGR2GRAY), width * 0.004)
        val hot = mat().also { Imgproc.threshold(smooth, it, 246.0, 255.0, Imgproc.THRESH_BINARY) }
        val grown = mat().also { Imgproc.dilate(hot, it, ellipse((width * 0.03).toInt() or 1)) }
        return blurred(grown, width * 0.008)
    }

    private const val MIN_MATCHES = 25
}
