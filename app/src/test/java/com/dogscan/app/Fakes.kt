package com.dogscan.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import androidx.core.graphics.createBitmap
import com.dogscan.app.data.DocItem
import com.dogscan.app.data.DocKind
import com.dogscan.app.data.DocumentRepository
import com.dogscan.app.viewer.PageDocument
import com.dogscan.app.viewer.PageSize
import com.dogscan.office.Cell
import com.dogscan.office.OfficeEngine
import com.dogscan.office.OfficeException
import com.dogscan.office.Sheet
import com.dogscan.office.SheetDocument
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.MutableStateFlow

private const val DAY = 24 * 60 * 60 * 1000L

fun item(name: String, kind: DocKind, daysAgo: Int = 0, scanned: Boolean = false) =
    DocItem(name, name, "file:///fake/$name", kind, 24_000, System.currentTimeMillis() - daysAgo * DAY, scanned)

val sampleItems = listOf(
    item("Training proposal.docx", DocKind.WORD),
    item("Budget 2027.xlsx", DocKind.EXCEL),
    item("Quarterly review.pptx", DocKind.POWERPOINT, daysAgo = 1),
    item("Lease agreement.pdf", DocKind.PDF, scanned = true),
)

class FakeRepository(private val file: File, items: List<DocItem> = sampleItems) : DocumentRepository {
    override val recent = MutableStateFlow(items)
    val indexed = mutableMapOf<String, String>()
    var missing = false

    override suspend fun open(uri: Uri, scanned: Boolean) = recent.value.first()
    override fun find(id: String) = recent.value.firstOrNull { it.id == id }
    override suspend fun localFile(item: DocItem) = if (missing) throw java.io.FileNotFoundException() else file
    override suspend fun thumbnail(item: DocItem): File? = null
    override suspend fun indexText(item: DocItem, text: String) {
        indexed[item.id] = text
    }
    override suspend fun search(query: String) = recent.value.filter { it.name.contains(query, true) }
    override suspend fun forget(item: DocItem) {
        recent.value = recent.value - item
    }
}

class FakeOffice(private val sheets: SheetDocument = FakeSheets()) : OfficeEngine {
    var conversions = 0
    var password: String? = null

    private fun check(given: String?) {
        val needed = password ?: return
        if (given == null) throw OfficeException(OfficeException.Reason.PASSWORD_NEEDED, "password")
        if (given != needed) throw OfficeException(OfficeException.Reason.WRONG_PASSWORD, "wrong")
    }

    override suspend fun convertToPdf(source: File, target: File, password: String?) {
        check(password)
        conversions++
        target.writeText("converted")
    }

    override suspend fun convertToHtml(source: File, target: File, password: String?) {
        check(password)
        target.writeText("<html><head></head><body><p>Reading</p></body></html>")
    }

    override suspend fun openSheets(source: File, password: String?): SheetDocument {
        check(password)
        return sheets
    }
}

private fun paint(size: Float, color: Int = Color.BLACK, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    textSize = size
    this.color = color
    typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
}

/** Pages drawn like the sample documents of the design, without a PDF renderer. */
class FakePages(private val slides: Boolean = false, count: Int = if (slides) 3 else 2) : PageDocument {
    override val sizes = List(count) { if (slides) PageSize(960, 540) else PageSize(595, 842) }

    override suspend fun render(page: Int, area: RectF, width: Int, height: Int): Bitmap = createBitmap(width, height).also {
        val canvas = Canvas(it)
        canvas.drawColor(Color.WHITE)
        canvas.scale(width / area.width(), height / area.height())
        canvas.translate(-area.left, -area.top)
        if (slides) slide(canvas, page) else text(canvas, page)
    }

    private fun slide(canvas: Canvas, page: Int) {
        if (page == 0) {
            canvas.drawColor(0xFF7A2E08.toInt())
            canvas.drawText("Quarterly Review", 70f, 200f, paint(80f, Color.WHITE, true))
        } else {
            canvas.drawText(if (page == 1) "Records scanned so far" else "Next steps", 70f, 110f, paint(52f, bold = true))
            canvas.drawText("Scanning grows every month.", 70f, 210f, paint(32f))
            listOf(90f, 150f, 250f).forEachIndexed { index, tall ->
                canvas.drawRect(540f + index * 120, 450 - tall, 640f + index * 120, 450f, paint(1f, 0xFFC2500F.toInt()))
            }
        }
    }

    private fun text(canvas: Canvas, page: Int) {
        canvas.drawText("TRAINING PROPOSAL", 170f, 90f, paint(24f, bold = true))
        canvas.drawText("${page + 1}. Background", 62f, 150f, paint(18f, 0xFF1F4E8C.toInt(), true))
        repeat(18) { line -> canvas.drawText("Most of our records are still kept on paper. Finding one takes time.", 62f, 185f + line * 24, paint(14f)) }
        canvas.drawText("${page + 1}", 294f, 800f, paint(13f))
    }

    override suspend fun close() = Unit
}

class FakeSheets : SheetDocument {
    private val data = listOf(
        listOf("Budget 2027"), listOf("Item", "Planned", "Spent", "Left"),
        listOf("Stationery", "1,200,000", "450,000", "750,000"), listOf("Catering", "3,600,000", "1,250,000", "2,350,000"),
        listOf("Transport", "2,400,000", "900,000", "1,500,000"), listOf("Printing", "1,800,000", "600,000", "1,200,000"),
        listOf("Training", "5,000,000", "2,000,000", "3,000,000"), listOf("Total", "14,000,000", "5,200,000", "8,800,000"),
    )
    private val columns = intArrayOf(1600, 2900, 4100, 5300)
    private val rows = IntArray(40) { (it + 1) * 360 }
    override val sheets = listOf(Sheet("Summary", columns, rows), Sheet("Details", columns, rows), Sheet("Chart", columns, rows))

    override suspend fun render(sheet: Int, area: Rect, width: Int, height: Int): Bitmap = createBitmap(width, height).also {
        val canvas = Canvas(it)
        canvas.drawColor(Color.WHITE)
        canvas.scale(width.toFloat() / area.width(), height.toFloat() / area.height())
        canvas.translate(-area.left.toFloat(), -area.top.toFloat())
        val line = paint(1f, 0xFFE3E7EA.toInt()).apply { strokeWidth = 15f }
        canvas.drawRect(0f, 360f, 5300f, 720f, paint(1f, 0xFF1B6B41.toInt()))
        rows.forEach { y -> canvas.drawLine(0f, y.toFloat(), 5300f, y.toFloat(), line) }
        columns.forEach { x -> canvas.drawLine(x.toFloat(), 0f, x.toFloat(), 14400f, line) }
        data.forEachIndexed { row, cells ->
            cells.forEachIndexed { column, value ->
                val text = paint(if (row == 0) 225f else 195f, if (row == 1) Color.WHITE else Color.BLACK, row < 2 || row == 7)
                if (column == 0) canvas.drawText(value, 90f, row * 360 + 260f, text)
                else canvas.drawText(value, columns[column] - 90f - text.measureText(value), row * 360 + 260f, text)
            }
        }
    }

    override suspend fun cellAt(sheet: Int, x: Int, y: Int): Cell {
        val column = columns.indexOfFirst { x < it }
        val row = rows.indexOfFirst { y < it }
        val address = "${'A' + column}${row + 1}"
        return Cell(address, column, row, if (address == "D8") "=SUM(D3:D7)" else data.getOrNull(row)?.getOrNull(column).orEmpty())
    }

    override suspend fun close() = Unit
}

/** A .pptx with only the parts the notes reader looks at. Slide 2 comes second although its file is slide3. */
fun writeSamplePptx(file: File) {
    fun relations(vararg entries: Triple<String, String, String>) = entries.joinToString("", "<Relationships>", "</Relationships>") {
        """<Relationship Id="${it.first}" Type="http://x/${it.second}" Target="${it.third}"/>"""
    }
    fun notes(vararg lines: String) = """<p:notes><p:sp><p:ph type="sldNum"/><a:p><a:t>7</a:t></a:p></p:sp>
        <p:sp><p:ph type="body"/>${lines.joinToString("") { "<a:p><a:r><a:t>$it</a:t></a:r></a:p>" }}</p:sp></p:notes>"""
    val parts = mapOf(
        "ppt/presentation.xml" to """<p:presentation><p:sldIdLst><p:sldId r:id="a"/><p:sldId r:id="b"/><p:sldId r:id="h"/>
            <p:sldId r:id="c"/></p:sldIdLst></p:presentation>""",
        "ppt/_rels/presentation.xml.rels" to relations(
            Triple("a", "slide", "slides/slide1.xml"), Triple("b", "slide", "slides/slide3.xml"),
            Triple("h", "slide", "slides/slide4.xml"), Triple("c", "slide", "/ppt/slides/slide2.xml"),
        ),
        "ppt/slides/slide1.xml" to "<p:sld/>",
        "ppt/slides/slide2.xml" to "<p:sld/>",
        "ppt/slides/slide3.xml" to "<p:sld/>",
        "ppt/slides/slide4.xml" to """<p:sld show="0"/>""",
        "ppt/slides/_rels/slide3.xml.rels" to relations(Triple("n", "notesSlide", "../notesSlides/notesSlide1.xml")),
        "ppt/notesSlides/notesSlide1.xml" to notes("Explain the scanning steps first.", "Then show a page."),
    )
    ZipOutputStream(file.outputStream()).use { zip ->
        parts.forEach { (name, text) ->
            zip.putNextEntry(ZipEntry(name))
            zip.write(text.toByteArray())
        }
    }
}
