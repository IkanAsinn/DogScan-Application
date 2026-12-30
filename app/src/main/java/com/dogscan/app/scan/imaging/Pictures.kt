package com.dogscan.app.scan.imaging

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.File
import java.io.InputStream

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
 * to the same pixels as what is shown. [open] is called up to three times.
 */
fun importPhoto(open: () -> InputStream, out: File) {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open().use { BitmapFactory.decodeStream(it, null, bounds) }
    val orientation = runCatching {
        open().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    var sample = 1
    while (bounds.outWidth.toLong() * bounds.outHeight / (sample.toLong() * sample) > MAX_PHOTO_PIXELS) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val picture = checkNotNull(open().use { BitmapFactory.decodeStream(it, null, options) }) { "Not a picture" }
    val (degrees, mirrored) = when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> 0 to true
        ExifInterface.ORIENTATION_ROTATE_180 -> 180 to false
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> 180 to true
        ExifInterface.ORIENTATION_TRANSPOSE -> 90 to true
        ExifInterface.ORIENTATION_ROTATE_90 -> 90 to false
        ExifInterface.ORIENTATION_TRANSVERSE -> 270 to true
        ExifInterface.ORIENTATION_ROTATE_270 -> 270 to false
        else -> 0 to false
    }
    val upright = picture.turned(degrees, mirrored)
    if (upright !== picture) picture.recycle()
    upright.saveJpeg(out)
    upright.recycle()
}
