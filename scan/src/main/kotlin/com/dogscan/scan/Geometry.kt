package com.dogscan.scan

import kotlin.math.acos
import kotlin.math.hypot
import org.opencv.core.Point

internal operator fun Point.plus(o: Point) = Point(x + o.x, y + o.y)
internal operator fun Point.minus(o: Point) = Point(x - o.x, y - o.y)
internal operator fun Point.times(k: Double) = Point(x * k, y * k)
internal fun Point.dot(o: Point) = x * o.x + y * o.y
internal fun Point.length() = hypot(x, y)
internal fun Point.unit() = this * (1 / (length() + 1e-6))
internal fun lerp(a: Point, b: Point, t: Double) = a * (1 - t) + b * t

internal fun linspace(from: Double, to: Double, count: Int) =
    DoubleArray(count) { from + (to - from) * it / (count - 1) }

internal fun median(values: DoubleArray): Double {
    val sorted = values.sortedArray()
    val n = sorted.size
    return if (n % 2 == 1) sorted[n / 2] else (sorted[n / 2 - 1] + sorted[n / 2]) / 2
}

/** Corners as points, clockwise from the top left. */
internal fun Quad.points() = corners.map { Point(it.x.toDouble(), it.y.toDouble()) }

internal fun quadOf(p: List<Point>): Quad {
    val c = p.map { Corner(it.x.toFloat(), it.y.toFloat()) }
    return Quad(c[0], c[1], c[2], c[3])
}

/** Sorts four arbitrary points into top left, top right, bottom right, bottom left. */
internal fun ordered(q: List<Point>) = listOf(
    q.minBy { it.x + it.y }, q.minBy { it.y - it.x }, q.maxBy { it.x + it.y }, q.maxBy { it.y - it.x },
)

/** Rejects shapes that no photo of a rectangle produces. */
internal fun anglesOk(q: List<Point>, low: Double = 50.0, high: Double = 130.0) = (0 until 4).all { i ->
    val a = q[(i + 3) % 4] - q[i]
    val b = q[(i + 1) % 4] - q[i]
    val cos = a.dot(b) / (a.length() * b.length() + 1e-6)
    val degrees = Math.toDegrees(acos(cos.coerceIn(-1.0, 1.0)))
    degrees > low && degrees < high
}
