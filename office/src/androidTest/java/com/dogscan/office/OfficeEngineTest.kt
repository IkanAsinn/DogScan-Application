package com.dogscan.office

import android.app.ActivityManager
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Runs the real LibreOffice on a device. Results stay in the test app's external "out" folder, to look at. */
@RunWith(AndroidJUnit4::class)
class OfficeEngineTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val out = File(context.getExternalFilesDir(null), "out").apply { mkdirs() }
    private val engine = LibreOfficeEngine(context)

    private fun <T> timed(name: String, block: suspend () -> T): T = runBlocking {
        val start = SystemClock.elapsedRealtime()
        block().also { Log.i("OfficeTest", "$name ${SystemClock.elapsedRealtime() - start} ms") }
    }

    private fun sample(name: String) = File(context.cacheDir, name).also { file ->
        InstrumentationRegistry.getInstrumentation().context.assets.open(name).use { input -> file.outputStream().use { input.copyTo(it) } }
    }

    private fun pages(pdf: File) =
        PdfRenderer(ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY)).use { it.pageCount }

    @Test
    fun wordBecomesPdfAndHtml() {
        val pdf = File(out, "document.pdf")
        timed("docx to pdf") { engine.convertToPdf(sample("sample.docx"), pdf) }
        assertEquals(2, pages(pdf))
        val html = File(out, "document.html")
        timed("docx to html") { engine.convertToHtml(sample("sample.docx"), html) }
        assertTrue("Morning" in html.readText())
        assertTrue("Pictures must be inside the file", "data:image/" in html.readText())
    }

    @Test
    fun slidesBecomePdf() {
        val pdf = File(out, "slides.pdf")
        timed("pptx to pdf") { engine.convertToPdf(sample("sample.pptx"), pdf) }
        assertTrue(pages(pdf) > 0)
    }

    @Test
    fun lockedFileNeedsItsPassword() {
        val pdf = File(out, "locked.pdf").apply { delete() }
        fun reason(password: String?) = assertThrows(OfficeException::class.java) {
            runBlocking { engine.convertToPdf(sample("locked.docx"), pdf, password) }
        }.reason
        assertEquals(OfficeException.Reason.PASSWORD_NEEDED, reason(null))
        assertEquals(OfficeException.Reason.WRONG_PASSWORD, reason("wrong"))
        timed("locked docx") { engine.convertToPdf(sample("locked.docx"), pdf, "secret") }
        assertEquals(2, pages(pdf))
    }

    @Test
    fun damagedFileIsReported() {
        val broken = File(context.cacheDir, "broken.docx").apply { writeBytes(byteArrayOf(80, 75, 3, 4, 1, 2, 3)) }
        val error = assertThrows(OfficeException::class.java) { runBlocking { engine.convertToPdf(broken, File(out, "broken.pdf")) } }
        assertEquals(OfficeException.Reason.DAMAGED, error.reason)
    }

    @Test
    fun aWorkbookComesBackAfterAnotherFileAndAfterACrash() {
        val book = timed("open xlsx") { engine.openSheets(sample("sample.xlsx")) }
        suspend fun cell() = book.cellAt(0, book.sheets[0].columns[1] - 60, book.sheets[0].rows[3] - 60).content

        timed("docx in between") { engine.convertToPdf(sample("sample.docx"), File(out, "between.pdf")) }
        assertEquals("4800000", timed("after another file") { cell() })

        val manager = context.getSystemService(ActivityManager::class.java)
        val office = manager.runningAppProcesses.single { it.processName.endsWith(":office") }
        Process.killProcess(office.pid)
        assertEquals("4800000", timed("after a crash") { cell() })
        assertEquals(90, runBlocking { book.render(0, Rect(0, 0, 9000, 9000), 90, 90) }.width)
        runBlocking { book.close() }
    }

    @Test
    fun sheetsShowCellsAndTiles() {
        val book = timed("open xlsx") { engine.openSheets(sample("sample.xlsx")) }
        assertTrue(book.sheets.isNotEmpty())
        book.sheets.forEach { Log.i("OfficeTest", "${it.name} ${it.columns.take(8)} ${it.rows.take(12)} ${it.width} x ${it.height}") }
        val sheet = book.sheets[0]
        val tile = timed("render") { book.render(0, Rect(0, 0, 9000, 9000), 900, 900) }
        File(out, "tile.png").outputStream().use { tile.compress(Bitmap.CompressFormat.PNG, 90, it) }
        for (row in 0..5) {
            val y = (sheet.rows.getOrElse(row - 1) { 0 } + sheet.rows[row]) / 2
            val cell = timed("cell") { book.cellAt(0, sheet.columns[1] - 60, y) }
            Log.i("OfficeTest", cell.toString())
            // The title in row 1 is merged over the whole table.
            assertEquals(if (row == 0) "A1" else "B${row + 1}", cell.address)
        }
        val again = runBlocking { repeat(2) { book.cellAt(0, sheet.columns[1] - 60, sheet.rows[3] - 60) }; book.cellAt(0, sheet.columns[1] - 60, sheet.rows[3] - 60) }
        assertEquals("B4" to "4800000", again.address to again.content)
        timed("close") { book.close() }
    }
}
