package com.dogscan.app.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.os.ParcelFileDescriptor
import androidx.core.graphics.createBitmap
import com.dogscan.app.scan.imaging.turned
import java.io.File
import java.io.InputStream

const val THUMBNAIL_WIDTH = 384

/** Draws the first page of a PDF, or returns null. A separate type because tests have no PDF renderer. */
fun interface PdfCover {
    fun render(pdf: File, width: Int): Bitmap?
}

val SystemPdfCover = PdfCover { pdf, width ->
    ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
        PdfRenderer(descriptor).use { renderer ->
            renderer.openPage(0).use { page ->
                val height = (width.toLong() * page.height / page.width).toInt().coerceIn(1, width * 3)
                createBitmap(width, height).also {
                    it.eraseColor(Color.WHITE)
                    page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                }
            }
        }
    }
}

/** How a photo has to be turned to stand upright: degrees clockwise, after mirroring it or not. */
fun uprightTurn(photo: InputStream): Pair<Int, Boolean> {
    val orientation = runCatching {
        photo.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    return when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> 0 to true
        ExifInterface.ORIENTATION_ROTATE_180 -> 180 to false
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> 180 to true
        ExifInterface.ORIENTATION_TRANSPOSE -> 90 to true
        ExifInterface.ORIENTATION_ROTATE_90 -> 90 to false
        ExifInterface.ORIENTATION_TRANSVERSE -> 270 to true
        ExifInterface.ORIENTATION_ROTATE_270 -> 270 to false
        else -> 0 to false
    }
}

/** Decodes an image upright and no larger than about [maxSide] pixels, to keep memory low. */
fun decodeImage(file: File, maxSide: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
    val picture = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
    val (degrees, mirrored) = uprightTurn(file.inputStream())
    return picture.turned(degrees, mirrored)
}
