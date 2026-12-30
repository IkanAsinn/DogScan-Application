package com.dogscan.scan

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.MatOfInt
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/** Classic edge search, no model. Only the fallback: on real photos the model is far more reliable. */
internal object ClassicFinder {
    /** Corners in pixels of [photo] and a score, or null. */
    fun find(photo: Mat, longSide: Int = 640): Pair<List<Point>, Double>? = scoped {
        val scale = longSide.toDouble() / max(photo.cols(), photo.rows())
        val small = resized(photo, scale)
        val blur = mat().also { Imgproc.bilateralFilter(small, it, 9, 40.0, 9.0) }
        val labMat = colorConverted(blur, Imgproc.COLOR_BGR2Lab)
        val lab = LabImage(labMat)
        val area = small.total().toDouble()

        var best: List<Point>? = null
        var bestScore = 0.0
        fun consider(mask: Mat) = scoped {
            val contours = ArrayList<MatOfPoint>()
            Imgproc.findContours(mask, contours, mat(), Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)
            contours.forEach { it.own() }
            for (contour in contours) {
                if (Imgproc.contourArea(contour) < 0.08 * area) continue
                val hull = convexHull(contour)
                var q = approximate(hull) ?: continue
                q = ordered(q)
                val quad = MatOfPoint2f(*q.toTypedArray()).own()
                val a = Imgproc.contourArea(quad)
                if (a < 0.08 * area || a > 0.98 * area || !anglesOk(q)) continue
                val sides = borderContrast(lab, q)
                val hullArea = Imgproc.contourArea(hull)
                val fit = min(a, hullArea) / max(a, hullArea)
                val score = (sides[0] + 0.5 * sides[1]) * sqrt(a / area) * fit.pow(4)
                if (score > bestScore) {
                    best = q
                    bestScore = score
                }
            }
        }

        val k = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(5.0, 5.0)).own()
        // Closing removes the text, so text lines do not add edges.
        val pageOnly = mat().also { Imgproc.morphologyEx(labMat, it, Imgproc.MORPH_CLOSE, ellipse(11)) }
        val channels = ArrayList<Mat>()
        Core.split(pageOnly, channels)
        channels.forEach { it.own() }
        for (channel in channels) {
            val values = channel.toBytes()
            val med = median(DoubleArray(values.size) { (values[it].toInt() and 255).toDouble() })
            for ((low, high) in listOf(10 to 30, 30 to 80, (0.5 * med).toInt() to (1.2 * med).toInt())) {
                scoped {
                    val edges = mat().also { Imgproc.Canny(channel, it, low.toDouble(), high.toDouble()) }
                    consider(mat().also { Imgproc.dilate(edges, it, k) })
                }
            }
            scoped {
                val t = mat().also { Imgproc.threshold(channel, it, 0.0, 255.0, Imgproc.THRESH_BINARY or Imgproc.THRESH_OTSU) }
                consider(mat().also { Imgproc.morphologyEx(t, it, Imgproc.MORPH_OPEN, k) })
                val inverse = mat().also { Core.bitwise_not(t, it) }
                consider(mat().also { Imgproc.morphologyEx(inverse, it, Imgproc.MORPH_OPEN, k) })
            }
        }
        best?.let { q -> refine(lab, q).map { it * (1 / scale) } to bestScore }
    }

    private fun MatScope.convexHull(contour: MatOfPoint): MatOfPoint2f {
        val indices = MatOfInt().own()
        Imgproc.convexHull(contour, indices)
        val points = contour.toArray()
        return MatOfPoint2f(*indices.toArray().map { points[it] }.toTypedArray()).own()
    }

    private fun MatScope.approximate(hull: MatOfPoint2f): List<Point>? {
        for (eps in doubleArrayOf(0.02, 0.035, 0.05)) {
            val q = MatOfPoint2f().own()
            Imgproc.approxPolyDP(hull, q, eps * Imgproc.arcLength(hull, true), true)
            if (q.rows() == 4) return q.toList()
        }
        return null
    }
}
