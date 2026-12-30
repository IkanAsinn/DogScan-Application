package com.dogscan.app.viewer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.core.graphics.createBitmap
import com.dogscan.app.data.decodeImage
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Page size in points (1/72 inch), or in pixels for a picture. */
data class PageSize(val width: Int, val height: Int)

/** Something that is shown as pages. An interface because tests have no PDF renderer. */
interface PageDocument {
    val sizes: List<PageSize>

    /** Draws [area] of a page, given in page units, into a new bitmap of the given size. */
    suspend fun render(page: Int, area: RectF, width: Int, height: Int): Bitmap

    suspend fun close()
}

/** A whole page, [width] pixels wide. */
suspend fun PageDocument.renderPage(page: Int, width: Int): Bitmap {
    val size = sizes[page]
    val height = (width.toLong() * size.height / size.width).toInt().coerceAtLeast(1)
    return render(page, RectF(0f, 0f, size.width.toFloat(), size.height.toFloat()), width, height)
}

/** PdfRenderer allows only one open page at a time, so every use goes through one lock. */
class PdfPageDocument private constructor(private val renderer: PdfRenderer, override val sizes: List<PageSize>) : PageDocument {
    private val lock = Mutex()
    private var closed = false

    override suspend fun render(page: Int, area: RectF, width: Int, height: Int): Bitmap = withContext(Dispatchers.IO) {
        lock.withLock {
            check(!closed) { "Document is closed" }
            val bitmap = createBitmap(width, height)
            bitmap.eraseColor(Color.WHITE)
            val matrix = Matrix().apply {
                postTranslate(-area.left, -area.top)
                postScale(width / area.width(), height / area.height())
            }
            renderer.openPage(page).use { it.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
            bitmap
        }
    }

    override suspend fun close() = withContext(Dispatchers.IO) {
        lock.withLock {
            if (!closed) renderer.close()
            closed = true
        }
    }

    companion object {
        /** Throws SecurityException for a password protected file. */
        suspend fun open(file: File): PageDocument = withContext(Dispatchers.IO) {
            val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = try {
                PdfRenderer(descriptor)
            } catch (e: Exception) {
                descriptor.close()
                throw e
            }
            val sizes = List(renderer.pageCount) { index ->
                renderer.openPage(index).use { PageSize(it.width.coerceAtLeast(1), it.height.coerceAtLeast(1)) }
            }
            PdfPageDocument(renderer, sizes)
        }
    }
}

/** A picture shown like a one page document, so it zooms the same way. */
class ImagePageDocument(private val image: Bitmap) : PageDocument {
    override val sizes = listOf(PageSize(image.width, image.height))
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    override suspend fun render(page: Int, area: RectF, width: Int, height: Int): Bitmap = withContext(Dispatchers.Default) {
        createBitmap(width, height).also {
            val matrix = Matrix().apply {
                postTranslate(-area.left, -area.top)
                postScale(width / area.width(), height / area.height())
            }
            Canvas(it).drawBitmap(image, matrix, paint)
        }
    }

    override suspend fun close() = Unit

    companion object {
        suspend fun open(file: File): PageDocument = withContext(Dispatchers.IO) {
            ImagePageDocument(checkNotNull(decodeImage(file, 4096)) { "Not a picture" })
        }
    }
}
