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
    fun olderAndOpenDocumentFilesOpen() {
        for (name in listOf("sample.doc", "sample.rtf", "sample.odt", "sample.ppt", "sample.odp")) {
            val pdf = File(out, "$name.pdf")
            timed(name) { engine.convertToPdf(sample(name), pdf) }
            assertEquals(name, if (name.substringAfter('.') in listOf("ppt", "odp")) 1 else 2, pages(pdf))
        }
        for (name in listOf("sample.xls", "sample.ods")) {
            val book = timed(name) { engine.openSheets(sample(name)) }
            val sheet = book.sheets[0]
            assertEquals(name, "4800000", runBlocking { book.cellAt(0, sheet.columns[1] - 60, sheet.rows[3] - 60) }.content)
            runBlocking { book.close() }
        }
    }

    @Test
    fun textTablesOpenAsWorkbooks() {
        fun cells(name: String, text: String, columns: Int = 2): List<String> {
            val file = File(context.cacheDir, name).apply { writeText(text) }
            val book = timed(name) { engine.openSheets(file) }
            val sheet = book.sheets.single()
            assertEquals(name.substringBefore('.'), sheet.name)
            return runBlocking {
                (0 until text.trim().lines().size).flatMap { row ->
                    (0 until columns).map { book.cellAt(0, sheet.columns[it] - 60, sheet.rows[row] - 60).content }
                }.also { book.close() }
            }
        }
        assertEquals(listOf("Item", "Price", "Bread, brown", "1.5", "007", "2026-12-30"),
            cells("Prices.csv", "Item,Price\r\n\"Bread, brown\",1.50\r\n007,2026-12-30\r\n"))
        assertEquals(listOf("a", "1,5", "é", "3"), cells("Euro.csv", "a;1,5\né;3"))
        assertEquals(listOf("a b", "c"), cells("Tabs.tsv", "a b\tc\n"))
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
        suspend fun cell() = book.cellAt(0, book.sheets[0].columns[1] - 60, book.sheets[0].rows[3] - 60).let { it.address to it.content }

        timed("docx in between") { engine.convertToPdf(sample("sample.docx"), File(out, "between.pdf")) }
        assertEquals("B4" to "4800000", timed("after another file") { cell() })

        val manager = context.getSystemService(ActivityManager::class.java)
        val office = manager.runningAppProcesses.single { it.processName.endsWith(":office") }
        Process.killProcess(office.pid)
        assertEquals("B4" to "4800000", timed("after a crash") { cell() })
        assertEquals(90, runBlocking { book.render(0, Rect(0, 0, 9000, 9000), 90, 90) }.width)
        runBlocking { book.close() }
    }

    @Test
    fun everyCellIsHitBeforeAndAfterDrawing() {
        val book = timed("open xlsx") { engine.openSheets(sample("sample.xlsx")) }
        val sheet = book.sheets[0]
        // Excel shows the first three columns 84, 98 and 98 pixels wide, 15 twips each.
        val widths = sheet.columns.take(3).mapIndexed { index, edge -> (edge - (sheet.columns.getOrNull(index - 1) ?: 0)) / 15f }
        widths.zip(listOf(84f, 98f, 98f)).forEach { (shown, excel) -> assertEquals(excel, shown, excel * .03f) }
        fun wrong() = (1..8).flatMap { row -> sheet.columns.indices.take(5).map { it to row } }.mapNotNull { (column, row) ->
            // Close to the far corner, where a rounded click would land in the next cell.
            val address = runBlocking { book.cellAt(0, sheet.columns[column] - 45, sheet.rows[row] - 45) }.address
            "${columnName(column)}${row + 1}".takeIf { it != address }?.let { "$it as $address" }
        }

        assertEquals(emptyList<String>(), wrong())
        runBlocking { book.render(0, Rect(0, 0, 20000, 20000), 200, 200) }
        assertEquals(emptyList<String>(), wrong())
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
