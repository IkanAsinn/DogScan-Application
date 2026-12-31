package com.dogscan.app.tools

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.core.graphics.createBitmap
import com.dogscan.app.scan.session.newId
import java.io.File
import kotlin.math.hypot

const val MAX_SIGNATURES = 6

/** Saved signatures: transparent PNG files without empty borders, oldest first. */
class SignatureStore(private val folder: File) {
    fun list(): List<File> = folder.listFiles { file -> file.extension == "png" }.orEmpty().sortedBy { it.lastModified() }

    fun add(signature: Bitmap): File {
        folder.mkdirs()
        val file = File(folder, "${newId()}.png")
        file.outputStream().use { check(signature.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        return file
    }
}

/** The part of the picture that has anything on it, with a small border; null for an empty one. */
fun trimmed(picture: Bitmap): Bitmap? {
    val width = picture.width
    val row = IntArray(width)
    var left = width
    var right = -1
    var top = -1
    var bottom = -1
    for (y in 0 until picture.height) {
        picture.getPixels(row, 0, width, 0, y, width, 1)
        for (x in 0 until width) {
            if (row[x] ushr 24 > 32) {
                if (top < 0) top = y
                bottom = y
                if (x < left) left = x
                if (x > right) right = x
            }
        }
    }
    if (right < 0) return null
    val x = maxOf(0, left - 4)
    val y = maxOf(0, top - 4)
    return Bitmap.createBitmap(picture, x, y, minOf(width, right + 5) - x, minOf(picture.height, bottom + 5) - y)
}

/**
 * Makes the paper of a photographed signature transparent. A pixel is ink when it is clearly darker than the paper
 * around it, so shadows and uneven light do not matter. The ink keeps its color.
 */
fun removePaper(pixels: IntArray, width: Int, height: Int): IntArray {
    val light = IntArray(pixels.size) {
        val p = pixels[it]
        ((p shr 16 and 255) * 77 + (p shr 8 and 255) * 150 + (p and 255) * 29) shr 8
    }
    val radius = maxOf(width, height) / 16 + 2
    val rough = localMean(light, width, height, radius) { true }
    // Again without the dark pixels, so that the ink does not pull down the brightness of the paper next to it.
    val paper = localMean(light, width, height, radius) { light[it] >= rough[it] * .92f }
    return IntArray(pixels.size) {
        val darker = (paper[it] - light[it]) / maxOf(1f, paper[it])
        val alpha = ((darker - .14f) / .16f * 255).toInt().coerceIn(0, 255)
        if (alpha == 0) 0 else alpha shl 24 or (pixels[it] and 0xFFFFFF)
    }
}

/** The mean of the counted pixels in a square around every pixel, through a table of sums. */
private fun localMean(values: IntArray, width: Int, height: Int, radius: Int, counts: (Int) -> Boolean): FloatArray {
    val stride = width + 1
    val sum = LongArray(stride * (height + 1))
    val count = IntArray(stride * (height + 1))
    for (y in 0 until height) {
        var rowSum = 0L
        var rowCount = 0
        for (x in 0 until width) {
            val i = y * width + x
            if (counts(i)) {
                rowSum += values[i]
                rowCount++
            }
            val at = (y + 1) * stride + x + 1
            sum[at] = sum[at - stride] + rowSum
            count[at] = count[at - stride] + rowCount
        }
    }
    return FloatArray(width * height) {
        val x = it % width
        val y = it / width
        val left = maxOf(0, x - radius)
        val right = minOf(width, x + radius + 1)
        val top = maxOf(0, y - radius) * stride
        val bottom = minOf(height, y + radius + 1) * stride
        val n = count[bottom + right] - count[bottom + left] - count[top + right] + count[top + left]
        // Nothing counted means a large dark area: not paper.
        if (n == 0) 0f else (sum[bottom + right] - sum[bottom + left] - sum[top + right] + sum[top + left]).toFloat() / n
    }
}

/** The signature in a photo of it on paper; null when no ink is found. */
fun signatureFromPhoto(photo: Bitmap): Bitmap? {
    val pixels = IntArray(photo.width * photo.height)
    photo.getPixels(pixels, 0, photo.width, 0, 0, photo.width, photo.height)
    val ink = removePaper(pixels, photo.width, photo.height)
    val out = createBitmap(photo.width, photo.height)
    out.setPixels(ink, 0, photo.width, 0, 0, photo.width, photo.height)
    return trimmed(out)
}

/** One line of the finger: x, y and the time in milliseconds for every point. */
class Stroke(val color: Int, val points: FloatArray) : java.io.Serializable

/**
 * Draws smooth lines: quadratic curves between the middles of neighboring points, thinner where the finger was fast.
 * [base] is the usual line width in pixels.
 */
fun drawStrokes(canvas: Canvas, strokes: List<Stroke>, base: Float) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    for (stroke in strokes) {
        val p = stroke.points
        val count = p.size / 3
        if (count == 0) continue
        paint.color = stroke.color
        var width = base
        var fromX = p[0]
        var fromY = p[1]
        if (count == 1) canvas.drawCircle(fromX, fromY, base * .7f, paint.apply { style = Paint.Style.FILL })
        for (i in 1 until count) {
            val at = i * 3
            val speed = hypot(p[at] - p[at - 3], p[at + 1] - p[at - 2]) / maxOf(1f, p[at + 2] - p[at - 1])
            val target = base * (1.35f - .75f * (speed / (base * .35f)).coerceAtMost(1f))
            val next = width + (target - width) * .35f
            val last = i == count - 1
            val endX = if (last) p[at] else (p[at] + p[at + 3]) / 2
            val endY = if (last) p[at + 1] else (p[at + 1] + p[at + 4]) / 2
            val controlX = p[at]
            val controlY = p[at + 1]
            val steps = (hypot(endX - fromX, endY - fromY) / 4).toInt().coerceIn(1, 24)
            var x = fromX
            var y = fromY
            for (step in 1..steps) {
                val t = step.toFloat() / steps
                val u = 1 - t
                val nextX = u * u * fromX + 2 * u * t * controlX + t * t * endX
                val nextY = u * u * fromY + 2 * u * t * controlY + t * t * endY
                paint.strokeWidth = width + (next - width) * t
                canvas.drawLine(x, y, nextX, nextY, paint)
                x = nextX
                y = nextY
            }
            fromX = endX
            fromY = endY
            width = next
        }
    }
}

/** The drawing as a picture of at most 1200 pixels, without empty borders; null when nothing was drawn. */
fun signatureFromStrokes(strokes: List<Stroke>, base: Float): Bitmap? {
    val xs = strokes.flatMap { s -> (s.points.indices step 3).map { s.points[it] } }
    val ys = strokes.flatMap { s -> (s.points.indices step 3).map { s.points[it + 1] } }
    if (xs.isEmpty()) return null
    val pad = base * 2
    val width = xs.max() - xs.min() + 2 * pad
    val height = ys.max() - ys.min() + 2 * pad
    val scale = minOf(1.5f, 1200 / maxOf(width, height))
    val bitmap = createBitmap((width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1))
    val canvas = Canvas(bitmap)
    canvas.scale(scale, scale)
    canvas.translate(pad - xs.min(), pad - ys.min())
    drawStrokes(canvas, strokes, base)
    return trimmed(bitmap)
}
