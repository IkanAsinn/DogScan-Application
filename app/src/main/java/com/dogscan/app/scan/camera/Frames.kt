package com.dogscan.app.scan.camera

import com.dogscan.scan.Corner
import com.dogscan.scan.Quad

/**
 * Maps a point of the upright frame (0 to 1) to the preview, which fills the view and is cropped
 * around the middle (PreviewView.ScaleType.FILL_CENTER).
 */
fun frameToView(point: Corner, frameWidth: Int, frameHeight: Int, viewWidth: Float, viewHeight: Float): Corner {
    val scale = maxOf(viewWidth / frameWidth, viewHeight / frameHeight)
    val width = frameWidth * scale
    val height = frameHeight * scale
    return Corner((viewWidth - width) / 2 + point.x * width, (viewHeight - height) / 2 + point.y * height)
}

/**
 * True when the brightness of the paper differs a lot across the page. [pixels] are ARGB, [quad] is 0 to 1.
 * In each cell of a grid the bright end counts, so that text does not read as shadow.
 */
fun isUnevenlyLit(pixels: IntArray, width: Int, height: Int, quad: Quad, cells: Int = 6): Boolean {
    val levels = ArrayList<Int>()
    val samples = IntArray(64)
    for (row in 0 until cells) for (column in 0 until cells) {
        // Cells are placed inside the quad by interpolating its edges, a margin keeps the desk out.
        var count = 0
        for (i in 0 until 8) for (j in 0 until 8) {
            val u = .06f + .88f * (column + (i + .5f) / 8) / cells
            val v = .06f + .88f * (row + (j + .5f) / 8) / cells
            val top = lerp(quad.topLeft, quad.topRight, u)
            val bottom = lerp(quad.bottomLeft, quad.bottomRight, u)
            val point = lerp(top, bottom, v)
            val x = (point.x * width).toInt()
            val y = (point.y * height).toInt()
            if (x !in 0 until width || y !in 0 until height) continue
            val c = pixels[y * width + x]
            samples[count++] = ((c shr 16 and 255) * 3 + (c shr 8 and 255) * 6 + (c and 255)) / 10
        }
        if (count < 16) continue
        samples.sort(0, count)
        levels += samples[count * 9 / 10]
    }
    if (levels.size < cells) return false
    levels.sort()
    val dark = levels[levels.size / 10]
    val bright = levels[levels.size * 9 / 10]
    return bright > 40 && dark < bright * .7f
}

private fun lerp(a: Corner, b: Corner, t: Float) = Corner(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
