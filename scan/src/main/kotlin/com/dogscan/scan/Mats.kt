package com.dogscan.scan

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/** Releases every temporary Mat at the end of a block: native memory is not seen by the garbage collector. */
internal class MatScope {
    private val owned = ArrayList<Mat>()

    fun <T : Mat> T.own(): T = also { owned.add(it) }

    fun mat(): Mat = Mat().own()

    fun release() = owned.forEach { it.release() }
}

internal inline fun <T> scoped(block: MatScope.() -> T): T {
    val scope = MatScope()
    try {
        return scope.block()
    } finally {
        scope.release()
    }
}

internal fun MatScope.resized(src: Mat, scale: Double, interpolation: Int = Imgproc.INTER_AREA): Mat =
    mat().also { Imgproc.resize(src, it, Size(), scale, scale, interpolation) }

internal fun MatScope.resized(src: Mat, width: Int, height: Int, interpolation: Int = Imgproc.INTER_LINEAR): Mat =
    mat().also { Imgproc.resize(src, it, Size(width.toDouble(), height.toDouble()), 0.0, 0.0, interpolation) }

internal fun MatScope.converted(src: Mat, type: Int, alpha: Double = 1.0, beta: Double = 0.0): Mat =
    mat().also { src.convertTo(it, type, alpha, beta) }

internal fun MatScope.colorConverted(src: Mat, code: Int): Mat = mat().also { Imgproc.cvtColor(src, it, code) }

internal fun MatScope.blurred(src: Mat, sigma: Double): Mat =
    mat().also { Imgproc.GaussianBlur(src, it, Size(), sigma) }

internal fun MatScope.ellipse(size: Int): Mat =
    Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(size.toDouble(), size.toDouble())).own()

/** Repeats a single channel three times, to combine a mask with a BGR picture. */
internal fun MatScope.threeChannels(src: Mat): Mat = mat().also { Core.merge(listOf(src, src, src), it) }

internal fun Mat.toBytes(): ByteArray = ByteArray(total().toInt() * channels()).also { get(0, 0, it) }

internal fun Mat.toFloats(): FloatArray = FloatArray(total().toInt() * channels()).also { get(0, 0, it) }

/** A lookup table applying a levels-and-gamma curve. */
internal fun MatScope.curveTable(black: Int, white: Int, gamma: Double = 1.0): Mat {
    val table = ByteArray(256) { i ->
        val x = ((i - black).toFloat() / (white - black)).coerceIn(0f, 1f)
        (Math.pow(x.toDouble(), gamma).toFloat() * 255f).toInt().toByte()
    }
    return Mat(1, 256, CvType.CV_8U).own().also { it.put(0, 0, table) }
}

internal fun MatScope.lut(src: Mat, table: Mat, out: Mat = mat()): Mat = out.also { Core.LUT(src, table, it) }

/** Writes `base * (1 - mask) + top * mask` into [base]; mask is 8-bit, one channel, 255 = all [top]. */
internal fun MatScope.blendInto(base: Mat, top: Mat, mask: Mat) {
    val m = threeChannels(mask)
    val inverse = mat().also { Core.bitwise_not(m, it) }
    val a = mat().also { Core.multiply(base, inverse, it, 1.0 / 255) }
    val b = mat().also { Core.multiply(top, m, it, 1.0 / 255) }
    Core.add(a, b, base)
}

/** The smallest rectangle holding all non-zero pixels of a one-channel mask, or null if there are none. */
internal fun MatScope.nonZeroBounds(mask: Mat): org.opencv.core.Rect? {
    fun range(dim: Int): IntRange? {
        val line = mat().also { Core.reduce(mask, it, dim, Core.REDUCE_MAX) }.toBytes()
        val first = line.indexOfFirst { it != 0.toByte() }
        return if (first < 0) null else first..line.indexOfLast { it != 0.toByte() }
    }
    val columns = range(0) ?: return null
    val rows = range(1) ?: return null
    return org.opencv.core.Rect(columns.first, rows.first, columns.last - columns.first + 1, rows.last - rows.first + 1)
}
