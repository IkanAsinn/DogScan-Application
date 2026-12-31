package com.dogscan.scan

import kotlin.math.max
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

private const val A4 = 297.0 / 210.0

/** Perspective correction. [margin] > 0 keeps some background, for curved pages. */
internal fun straighten(photo: Mat, quad: Quad, margin: Float): Sheet = scoped {
    var q = quad.points()
    if (margin != 0f) {
        val center = (q[0] + q[1] + q[2] + q[3]) * 0.25
        q = q.map { center + (it - center) * (1 + 2.0 * margin) }
    }
    var w = max((q[1] - q[0]).length(), (q[2] - q[3]).length()).toInt()
    var h = max((q[3] - q[0]).length(), (q[2] - q[1]).length()).toInt()
    require(w > 0 && h > 0) { "the corners do not span a page" }
    // Near A4: snap to it, because a tilted photo squeezes the page.
    if (h.toDouble() / w > 1.2 && h.toDouble() / w < 1.65) {
        h = max(h.toDouble(), w * A4).toInt()
        w = (h / A4).toInt()
    } else if (w.toDouble() / h > 1.2 && w.toDouble() / h < 1.65) {
        w = max(w.toDouble(), h * A4).toInt()
        h = (w / A4).toInt()
    }
    val from = MatOfPoint2f(*q.toTypedArray()).own()
    val to = MatOfPoint2f(
        Point(0.0, 0.0), Point(w.toDouble(), 0.0), Point(w.toDouble(), h.toDouble()), Point(0.0, h.toDouble()),
    ).own()
    val transform = Imgproc.getPerspectiveTransform(from, to).own()
    val size = Size(w.toDouble(), h.toDouble())
    val all = Mat(photo.size(), CvType.CV_8U, Scalar(255.0)).own()
    Sheet(
        Mat().also { Imgproc.warpPerspective(photo, it, transform, size, Imgproc.INTER_CUBIC, Core.BORDER_REPLICATE) },
        Mat().also { Imgproc.warpPerspective(all, it, transform, size, Imgproc.INTER_NEAREST, Core.BORDER_CONSTANT) },
    )
}
