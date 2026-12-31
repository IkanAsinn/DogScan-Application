package com.dogscan.scan

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/** Slope of a piece of a text line, at a position in -1..1 page coordinates. */
private class Slope(val x: Double, val y: Double, val slope: Double, val weight: Double)

/**
 * Second flattening pass: measures how text lines and rules still slope, then levels them.
 *
 * Every run of text gives a slope at its position. A smooth surface D(x, y) is fitted so that
 * dD/dx matches those slopes, and the picture is shifted vertically by D.
 *
 * Returns null when there is too little text to measure or the fit would not help.
 */
internal fun levelLines(sheet: Sheet, longSide: Int = 1400): Sheet? = scoped {
    val page = sheet.picture
    val scale = min(1.0, longSide.toDouble() / max(page.cols(), page.rows()))
    val gray = colorConverted(resized(page, scale), Imgproc.COLOR_BGR2GRAY)
    val width = gray.cols()
    val height = gray.rows()
    val slopes = lineSlopes(textRuns(gray), width, height)
    if (slopes.size < 12) return@scoped null

    val terms = buildList { for (i in 1..3) for (j in 0 until if (i < 3) 5 else 3) add(i to j) }
    val rows = slopes.map { s -> DoubleArray(terms.size) { t -> terms[t].let { (i, j) -> i * s.x.pow(i - 1) * s.y.pow(j) } } }
    val target = DoubleArray(slopes.size) { slopes[it].slope * width / 2 } // slope in units of D per normalised x
    val meanWeight = slopes.sumOf { it.weight } / slopes.size
    val weight = DoubleArray(slopes.size) { slopes[it].weight / meanWeight }
    val ridge = DoubleArray(terms.size) { 0.02 * slopes.size * (0.2 + terms[it].first + terms[it].second) }
    val robust = DoubleArray(slopes.size) { 1.0 }
    var coefficients = DoubleArray(terms.size)
    var errors = DoubleArray(slopes.size)
    repeat(12) { // robust: pictures and slanted handwriting must not pull the surface
        val a = Array(terms.size) { r -> DoubleArray(terms.size).also { it[r] = ridge[r] } }
        val b = DoubleArray(terms.size)
        for (n in slopes.indices) {
            val q = weight[n] * robust[n]
            for (r in terms.indices) {
                b[r] += rows[n][r] * q * target[n]
                for (c in terms.indices) a[r][c] += rows[n][r] * q * rows[n][c]
            }
        }
        coefficients = solve(a, b)
        errors = DoubleArray(slopes.size) { n -> abs(terms.indices.sumOf { rows[n][it] * coefficients[it] } - target[n]) }
        val typical = 1.5 * median(errors) + 1e-6
        for (n in slopes.indices) robust[n] = 1 / (1 + (errors[n] / typical).pow(2))
    }
    var total = 0.0
    var before = 0.0
    var after = 0.0
    for (n in slopes.indices) {
        val q = weight[n] * robust[n]
        total += q
        before += q * abs(target[n])
        after += q * errors[n]
    }
    if (after / total > 0.85 * before / total) null else shift(sheet, terms, coefficients, scale)
}

private fun MatScope.textRuns(gray: Mat): Mat {
    val k = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(25.0, 25.0)).own()
    val smooth = mat().also { Imgproc.GaussianBlur(gray, it, Size(3.0, 3.0), 0.0) }
    val hat = mat().also { Imgproc.morphologyEx(smooth, it, Imgproc.MORPH_BLACKHAT, k) }
    val otsu = Imgproc.threshold(hat, mat(), 0.0, 255.0, Imgproc.THRESH_BINARY + Imgproc.THRESH_OTSU)
    val ink = mat().also { Imgproc.threshold(hat, it, max(18.0, otsu * 0.8), 1.0, Imgproc.THRESH_BINARY) }
    val edge = (ink.rows() * 0.01).toInt()
    if (edge > 0) {
        ink.rowRange(0, edge).own().setTo(org.opencv.core.Scalar(0.0))
        ink.rowRange(ink.rows() - edge, ink.rows()).own().setTo(org.opencv.core.Scalar(0.0))
    }
    fun line(length: Int) = Mat.ones(1, length, CvType.CV_8U).own()
    val closed = mat().also { Imgproc.morphologyEx(ink, it, Imgproc.MORPH_CLOSE, line(max(9, ink.cols() / 40))) }
    return mat().also { Imgproc.morphologyEx(closed, it, Imgproc.MORPH_OPEN, line(max(5, ink.cols() / 90))) }
}

private fun MatScope.lineSlopes(runs: Mat, width: Int, height: Int): List<Slope> {
    val labelMat = mat()
    val statsMat = mat()
    val count = Imgproc.connectedComponentsWithStats(runs, labelMat, statsMat, mat(), 8)
    val labels = IntArray(width * height).also { labelMat.get(0, 0, it) }
    val stats = IntArray(count * 5).also { statsMat.get(0, 0, it) }
    val slopes = ArrayList<Slope>()
    for (label in 1 until count) {
        val left = stats[label * 5]
        val top = stats[label * 5 + 1]
        val w = stats[label * 5 + 2]
        val h = stats[label * 5 + 3]
        if (w < width * 0.07 || h > height * 0.05 || h > w * 0.5) continue

        val middle = DoubleArray(w) { Double.NaN } // vertical center of the run in each column
        for (x in 0 until w) {
            var first = -1
            var last = -1
            for (y in 0 until h) {
                if (labels[(top + y) * width + left + x] != label) continue
                if (first < 0) first = y
                last = y
            }
            if (first >= 0) middle[x] = (first + last) / 2.0
        }

        val piece = max((width * 0.07).toInt(), w / 3)
        var a = 0
        while (a + piece <= w) {
            val points = (a until a + piece).filter { !middle[it].isNaN() }.map { Point(it.toDouble(), middle[it]) }
            if (points.size >= piece * 0.6) {
                val direction = fitLine(points).second
                val slope = direction.y / direction.x
                if (abs(slope) < 0.15) {
                    val x = (left + a + piece / 2.0) / width * 2 - 1
                    val y = (top + points.sumOf { it.y } / points.size) / height * 2 - 1
                    slopes.add(Slope(x, y, slope, piece.toDouble()))
                }
            }
            a += piece
        }
    }
    return slopes
}

/** Gaussian elimination with partial pivoting; the ridge term keeps the system well conditioned. */
private fun solve(a: Array<DoubleArray>, b: DoubleArray): DoubleArray {
    val n = b.size
    for (col in 0 until n) {
        val pivot = (col until n).maxBy { abs(a[it][col]) }
        a[col] = a[pivot].also { a[pivot] = a[col] }
        b[col] = b[pivot].also { b[pivot] = b[col] }
        for (row in col + 1 until n) {
            val f = a[row][col] / a[col][col]
            for (c in col until n) a[row][c] -= f * a[col][c]
            b[row] -= f * b[col]
        }
    }
    val x = DoubleArray(n)
    for (row in n - 1 downTo 0) {
        var rest = b[row]
        for (c in row + 1 until n) rest -= a[row][c] * x[c]
        x[row] = rest / a[row][row]
    }
    return x
}

/** Moves every pixel vertically by the fitted surface. */
private fun MatScope.shift(sheet: Sheet, terms: List<Pair<Int, Int>>, coefficients: DoubleArray, scale: Double): Sheet {
    val page = sheet.picture
    val grid = linspace(-1.0, 1.0, GRID)
    val values = FloatArray(GRID * GRID) { n ->
        val x = grid[n % GRID]
        val y = grid[n / GRID]
        (terms.indices.sumOf { coefficients[it] * x.pow(terms[it].first) * y.pow(terms[it].second) } / scale).toFloat()
    }
    val coarse = Mat(GRID, GRID, CvType.CV_32F).own().also { it.put(0, 0, values) }
    val surface = resized(coarse, page.cols(), page.rows(), Imgproc.INTER_CUBIC)

    val row = Mat(1, page.cols(), CvType.CV_32F).own().also { m -> m.put(0, 0, FloatArray(page.cols()) { it.toFloat() }) }
    val column = Mat(page.rows(), 1, CvType.CV_32F).own().also { m -> m.put(0, 0, FloatArray(page.rows()) { it.toFloat() }) }
    val y = mat().also { Core.repeat(column, 1, page.cols(), it) }
    Core.add(y, surface, y)
    surface.release()
    val x = mat().also { Core.repeat(row, page.rows(), 1, it) }
    return sheet.remapped(x, y)
}

private const val GRID = 65
