package com.dogscan.app.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.core.graphics.createBitmap
import java.io.File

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

/** Decodes an image no larger than about [maxSide] pixels, to keep memory low. */
fun decodeImage(file: File, maxSide: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
    return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
}
