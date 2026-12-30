package com.dogscan.scan

import kotlin.math.max
import kotlin.math.min
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc

/**
 * DocAligner LCNet100 (Apache-2.0) predicts the four corners as heatmaps.
 *
 * The photo gets a black frame first, so corners at or beyond the photo border still work.
 * Several frame sizes are tried and the answer that agrees best with the real paper edges wins.
 */
internal class PageFinder(private val model: OnnxModel) {
    fun find(photo: Mat): FoundPage? = scoped {
        val scale = LONG_SIDE.toDouble() / max(photo.cols(), photo.rows())
        val small = resized(photo, scale)
        val blur = mat().also { Imgproc.bilateralFilter(small, it, 9, 40.0, 9.0) }
        val lab = LabImage(colorConverted(blur, Imgproc.COLOR_BGR2Lab))
        val area = small.total().toDouble()

        var best: List<Point>? = null
        var bestScore = 0.0
        var confidence = 0f
        for (frame in FRAMES) {
            val (q, peak) = corners(small, frame)
            if (!plausible(q, peak, area)) continue
            val sides = borderContrast(lab, q, insidePhotoOnly = true)
            val score = peak * (4 + min(sides[0], 25.0) + 0.5 * min(sides[1], 25.0))
            if (score > bestScore) {
                best = q
                bestScore = score
                confidence = peak
            }
        }
        val found = best
        if (found != null) {
            page(refine(lab, found, reach = 5).map { it * (1 / scale) }, confidence)
        } else {
            ClassicFinder.find(photo, LONG_SIDE)?.takeIf { it.second > 15 }?.let { page(it.first, FALLBACK_CONFIDENCE) }
        }
    }

    /** A single model pass without edge checks, with the one frame size that found the page most often. */
    fun findFast(frame: Mat): FoundPage? = scoped {
        val scale = LONG_SIDE.toDouble() / max(frame.cols(), frame.rows())
        val small = resized(frame, scale)
        val (q, peak) = corners(small, FAST_FRAME)
        if (plausible(q, peak, small.total().toDouble())) page(q.map { it * (1 / scale) }, peak) else null
    }

    private fun page(q: List<Point>, confidence: Float) = FoundPage(quadOf(q), confidence.coerceIn(0f, 1f))

    private fun MatScope.plausible(q: List<Point>, peak: Float, area: Double): Boolean {
        if (peak < 0.3f) return false
        val points = MatOfPoint2f(*q.toTypedArray()).own()
        // isContourConvex only takes integer points in the Java API, so test the turn direction here.
        val turns = (0 until 4).map { i ->
            val a = q[(i + 1) % 4] - q[i]
            val b = q[(i + 2) % 4] - q[(i + 1) % 4]
            a.x * b.y - a.y * b.x
        }
        val convex = turns.all { it >= 0 } || turns.all { it <= 0 }
        return convex && anglesOk(q, 40.0, 140.0) && Imgproc.contourArea(points) >= 0.05 * area
    }

    /** Corners in pixels of [small] and the weakest of the four heatmap peaks. */
    private fun corners(small: Mat, frame: Double): Pair<List<Point>, Float> = scoped {
        val pad = (max(small.cols(), small.rows()) * frame).toInt()
        val framed = mat().also {
            Core.copyMakeBorder(small, it, pad, pad, pad, pad, Core.BORDER_CONSTANT, Scalar(0.0, 0.0, 0.0))
        }
        val input = converted(resized(framed, INPUT, INPUT, Imgproc.INTER_AREA), CvType.CV_32F).toFloats()
        val output = model.run(planar(input) { v, _ -> v / 255f }, 1, 3, INPUT.toLong(), INPUT.toLong())
        val mapHeight = output.shape[2].toInt()
        val mapWidth = output.shape[3].toInt()

        var weakest = Float.MAX_VALUE
        val points = (0 until 4).map { corner ->
            val from = corner * mapWidth * mapHeight
            var top = 0
            for (i in 1 until mapWidth * mapHeight) if (output.data[from + i] > output.data[from + top]) top = i
            val peak = output.data[from + top]
            weakest = min(weakest, peak)

            // Weighted center of the blob around the peak, for sub-cell accuracy.
            val iy = top / mapWidth
            val ix = top % mapWidth
            var sum = 0.0
            var sumX = 0.0
            var sumY = 0.0
            for (y in max(0, iy - 4) until min(mapHeight, iy + 5)) {
                for (x in max(0, ix - 4) until min(mapWidth, ix + 5)) {
                    val v = output.data[from + y * mapWidth + x]
                    if (v > 0.4f * peak) {
                        sum += v
                        sumX += x * v.toDouble()
                        sumY += y * v.toDouble()
                    }
                }
            }
            sum += 1e-9
            Point(
                (sumX / sum + 0.5) * framed.cols() / mapWidth - pad,
                (sumY / sum + 0.5) * framed.rows() / mapHeight - pad,
            )
        }
        points to weakest
    }

    private companion object {
        const val LONG_SIDE = 640
        const val INPUT = 256
        val FRAMES = doubleArrayOf(0.0, 0.06, 0.12, 0.2)
        const val FAST_FRAME = 0.12
        const val FALLBACK_CONFIDENCE = 0.2f
    }
}
