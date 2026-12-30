package com.dogscan.office

import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Runs the real LibreOffice on a device, over every file in the app's external "office" folder or the bundled samples. */
@RunWith(AndroidJUnit4::class)
class OfficeEngineTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val out = File(context.getExternalFilesDir(null), "out").apply { mkdirs() }
    private val engine = LibreOfficeEngine(context)

    private fun <T> timed(name: String, block: suspend () -> T): T = runBlocking {
        val start = SystemClock.elapsedRealtime()
        block().also { Log.i("OfficeTest", "$name ${SystemClock.elapsedRealtime() - start} ms") }
    }

    private fun sample(name: String) = File(context.getExternalFilesDir(null), "office/$name")

    @Test
    fun document() {
        val pdf = File(out, "document.pdf")
        timed("docx to pdf") { engine.convertToPdf(sample("sample.docx"), pdf) }
        PdfRenderer(ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY)).use { Log.i("OfficeTest", "pages ${it.pageCount}") }
        timed("docx to html") { engine.convertToHtml(sample("sample.docx"), File(out, "document.html")) }
        timed("pptx to pdf") { engine.convertToPdf(sample("sample.pptx"), File(out, "slides.pdf")) }
    }

    @Test
    fun sheets() {
        val book = timed("open xlsx") { engine.openSheets(sample("sample.xlsx")) }
        assertTrue(book.sheets.isNotEmpty())
        book.sheets.forEach { Log.i("OfficeTest", "${it.name} ${it.columns.take(8)} ${it.rows.take(12)} ${it.width} x ${it.height}") }
        val tile = timed("render") { book.render(0, Rect(0, 0, 9000, 9000), 900, 900) }
        File(out, "tile.png").outputStream().use { tile.compress(Bitmap.CompressFormat.PNG, 90, it) }
        for (y in listOf(100, 400, 900, 1500)) Log.i("OfficeTest", timed("cell") { book.cellAt(0, 1500, y) }.toString())
        timed("close") { book.close() }
    }
}
