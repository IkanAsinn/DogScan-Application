package com.dogscan.app.scan.imaging

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.graphics.Matrix
import com.dogscan.app.data.uprightTurn
import java.io.File
import java.io.InputStream
import kotlin.math.sqrt

const val MAX_PHOTO_PIXELS = 13_000_000L

fun sizeOf(file: File): Pair<Int, Int> {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    return bounds.outWidth.coerceAtLeast(0) to bounds.outHeight.coerceAtLeast(0)
}

/** Decodes with the longest side near [maxSide] but not below half of it. */
fun decodeSampled(file: File, maxSide: Int): Bitmap? {
    val (width, height) = sizeOf(file)
    var sample = 1
    while (maxOf(width, height) / sample > maxSide) sample *= 2
    return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
}

/** The upper part of a very tall picture, which as a whole would be a thin line. */
fun decodeTop(file: File, maxSide: Int): Bitmap? {
    val (width, height) = sizeOf(file)
    if (height <= 3 * width) return decodeSampled(file, maxSide)
    @Suppress("DEPRECATION") // The replacement needs Android 12.
    val decoder = BitmapRegionDecoder.newInstance(file.path, false) ?: return null
    try {
        var sample = 1
        while (2 * width / sample > maxSide) sample *= 2
        return decoder.decodeRegion(Rect(0, 0, width, 2 * width), BitmapFactory.Options().apply { inSampleSize = sample })
    } finally {
        decoder.recycle()
    }
}

fun Bitmap.turned(degrees: Int, mirrored: Boolean = false): Bitmap {
    if (degrees % 360 == 0 && !mirrored) return this
    val matrix = Matrix().apply {
        if (mirrored) postScale(-1f, 1f)
        postRotate(degrees.toFloat())
    }
    return Bitmap.createBitmap(this, 0, 0, width, height, matrix, true)
}

fun Bitmap.saveJpeg(out: File, quality: Int = 94) {
    out.outputStream().use { check(compress(Bitmap.CompressFormat.JPEG, quality, it)) { "Cannot write ${out.name}" } }
}

/**
 * Stores any picture as an upright JPEG of at most [MAX_PHOTO_PIXELS], so that corners always refer
 * to the same pixels as what is shown. [open] is called up to four times.
 */
fun importPhoto(open: () -> InputStream, out: File) {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open().use { BitmapFactory.decodeStream(it, null, bounds) }
    val (degrees, mirrored) = uprightTurn(open())
    val picture = decodeWithin(MAX_PHOTO_PIXELS, bounds, open)
    val upright = picture.turned(degrees, mirrored)
    if (upright !== picture) picture.recycle()
    upright.saveJpeg(out)
    upright.recycle()
}

/**
 * Sampling only halves, which would leave a photo just over the limit with a quarter of its pixels. Such a photo is
 * decoded larger and scaled down to [limit], as long as there is memory for it.
 */
private fun decodeWithin(limit: Long, bounds: BitmapFactory.Options, open: () -> InputStream): Bitmap {
    val pixels = bounds.outWidth.toLong() * bounds.outHeight
    var sample = 1
    while (pixels / (sample.toLong() * sample) > limit) sample *= 2
    fun decode(options: BitmapFactory.Options) = open().use { BitmapFactory.decodeStream(it, null, options) }
    if (sample > 1 && pixels / (sample.toLong() * sample) < limit * 3 / 4) {
        val larger = sample / 2
        val side = maxOf(bounds.outWidth, bounds.outHeight)
        try {
            decode(BitmapFactory.Options().apply {
                inSampleSize = larger
                inDensity = side
                inTargetDensity = (side * sqrt(limit.toDouble() * larger * larger / pixels)).toInt()
            })?.let { return it }
        } catch (_: OutOfMemoryError) {
            // The smaller one below still makes a usable page.
        }
    }
    return checkNotNull(decode(BitmapFactory.Options().apply { inSampleSize = sample })) { "Not a picture" }
}
