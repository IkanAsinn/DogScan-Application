package com.dogscan.scan

import kotlin.math.abs
import kotlin.math.sqrt
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.imgproc.Imgproc

/** Reads of a Lab picture held in a plain array, for the many single-pixel samples along page edges. */
internal class LabImage(lab: Mat) {
    val width = lab.cols()
    val height = lab.rows()
    private val data = lab.toBytes()

    /** Distance between the colors at two positions; positions outside are clamped to the border. */
    fun distance(a: Point, b: Point): Double {
        val i = index(a)
        val j = index(b)
        var sum = 0
        for (c in 0 until 3) {
            val d = (data[i + c].toInt() and 255) - (data[j + c].toInt() and 255)
            sum += d * d
        }
        return sqrt(sum.toDouble())
    }

    private fun index(p: Point): Int {
        val x = Math.rint(p.x).toInt().coerceIn(0, width - 1)
        val y = Math.rint(p.y).toInt().coerceIn(0, height - 1)
        return (y * width + x) * 3
    }

    fun contains(p: Point) = p.x >= 0 && p.y >= 0 && p.x < width && p.y < height
}

/** How different the strip just inside the quad is from the strip just outside, worst side first. */
internal fun borderContrast(lab: LabImage, q: List<Point>, insidePhotoOnly: Boolean = false): DoubleArray {
    val center = (q[0] + q[1] + q[2] + q[3]) * 0.25
    val sides = DoubleArray(4) { i ->
        val points = linspace(0.08, 0.92, 40).map { lerp(q[i], q[(i + 1) % 4], it) }
        val middle = points.fold(Point(0.0, 0.0)) { sum, p -> sum + p } * (1.0 / points.size)
        val edge = q[(i + 1) % 4] - q[i]
        var normal = center - middle
        normal = (normal - edge * (normal.dot(edge) / (edge.dot(edge) + 1e-6))).unit()

        if (insidePhotoOnly && points.count { !lab.contains(it - normal * 6.0) } > points.size / 2) {
            12.0 // the page runs out of the photo here: no edge to check
        } else {
            median(DoubleArray(points.size) { lab.distance(points[it] + normal * 6.0, points[it] - normal * 6.0) })
        }
    }
    sides.sort()
    return sides
}

/** Fits a line to the strongest edge along each side, then intersects the lines. */
internal fun refine(lab: LabImage, q: List<Point>, reach: Int = 9): List<Point> {
    val lines = (0 until 4).map { i ->
        val a = q[i]
        val b = q[(i + 1) % 4]
        val along = (b - a).unit()
        val normal = Point(-along.y, along.x)
        val found = ArrayList<Point>()
        for (t in linspace(0.06, 0.94, 60)) {
            val p = lerp(a, b, t)
            var best = 0.0
            var at = 0
            for (k in 0 until 2 * reach - 1) {
                val offset = (k - reach).toDouble()
                val g = lab.distance(p + normal * (offset + 2), p + normal * offset)
                if (g > best) {
                    best = g
                    at = k
                }
            }
            if (best > 6) found.add(p + normal * (at - reach + 1).toDouble())
        }
        if (found.size < 20) a to along else fitLine(found)
    }
    val out = (0 until 4).map { i ->
        val (p, d) = lines[(i + 3) % 4]
        val (r, e) = lines[i]
        val det = e.x * d.y - d.x * e.y
        if (abs(det) < 1e-3) return q
        val rp = r - p
        p + d * ((e.x * rp.y - e.y * rp.x) / det)
    }
    return if ((0 until 4).maxOf { (out[it] - q[it]).length() } < 2.5 * reach) out else q
}

/** Robust straight line through points, as (a point on it, its direction). */
internal fun fitLine(points: List<Point>): Pair<Point, Point> = scoped {
    val input = MatOfPoint2f(*points.toTypedArray()).own()
    val line = mat()
    Imgproc.fitLine(input, line, Imgproc.DIST_HUBER, 0.0, 0.01, 0.01)
    val v = line.toFloats()
    Point(v[2].toDouble(), v[3].toDouble()) to Point(v[0].toDouble(), v[1].toDouble())
}
