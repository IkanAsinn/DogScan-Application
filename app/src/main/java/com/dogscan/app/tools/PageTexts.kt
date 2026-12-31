package com.dogscan.app.tools

import android.graphics.Bitmap
import android.graphics.PointF
import android.graphics.RectF
import com.dogscan.app.scan.export.TextLine
import com.dogscan.app.scan.export.TextReader
import com.dogscan.app.scan.imaging.saveJpeg
import com.dogscan.app.viewer.PageDocument
import com.dogscan.app.viewer.renderPage
import com.tom_roush.pdfbox.contentstream.PDFStreamEngine
import com.tom_roush.pdfbox.contentstream.operator.DrawObject
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.contentstream.operator.state.Concatenate
import com.tom_roush.pdfbox.contentstream.operator.state.Restore
import com.tom_roush.pdfbox.contentstream.operator.state.Save
import com.tom_roush.pdfbox.contentstream.operator.state.SetGraphicsStateParameters
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlinx.coroutines.ensureActive

/** A piece of text in one weight. */
data class Run(val text: String, val bold: Boolean = false)

/** One line of a page, measured in points from the top left of the page as it is shown. */
data class Line(val runs: List<Run>, val left: Float, val top: Float, val right: Float, val bottom: Float, val size: Float) {
    val text get() = runs.joinToString("") { it.text }
}

enum class Align { LEFT, CENTER, RIGHT }

sealed interface Block {
    val top: Float
}

/** [level] is 0 for body text, 1 or 2 for a heading. */
data class Paragraph(val runs: List<Run>, val size: Float, val level: Int, val align: Align, override val top: Float) : Block {
    val text get() = runs.joinToString("") { it.text }
}

/** A picture on a page, kept in [file], at [box] in points. */
class Figure(val box: RectF, val file: File) : Block {
    override val top get() = box.top
}

/** [extent] surrounds all the text, null on a page without any. */
class PageContent(val width: Float, val height: Float, val blocks: List<Block>, val extent: RectF?) {
    val text get() = blocks.filterIsInstance<Paragraph>().joinToString("\n\n") { it.text }
}

/**
 * Reads the pages of [pdf] one by one: from the text layer where there is one, otherwise by recognizing a rendering of
 * the page. With [figures] the pictures on the pages are written into [folder] too.
 */
suspend fun readPages(
    pdf: File, pages: PageDocument, reader: TextReader, folder: File, figures: Boolean, progress: Progress,
    onPage: (PageContent) -> Unit,
) {
    folder.mkdirs()
    PDDocument.load(pdf, MemoryUsageSetting.setupTempFileOnly()).use { document ->
        val count = document.numberOfPages
        for (index in 0 until count) {
            coroutineContext.ensureActive()
            progress.at(index, count)
            val page = document.getPage(index)
            val turned = page.rotation % 180 != 0
            val width = if (turned) page.cropBox.height else page.cropBox.width
            val height = if (turned) page.cropBox.width else page.cropBox.height
            var lines = LineStripper().lines(document, index)
            // A scan may still have a stamp or a page number as real text, which must not hide what is in the picture.
            val sparse = lines.isEmpty() || lines.sumOf { it.text.length } < SPARSE && hasPicture(page)
            val seen = if (sparse) recognize(pages, index, width, reader, folder) else emptyList()
            val recognized = seen.sumOf { it.text.length } > lines.sumOf { it.text.length }
            if (recognized) lines = seen
            val paragraphs = paragraphs(lines, width, recognized)
            val pictures = if (figures) figuresOf(page, index, width, height, lines, folder) else emptyList()
            val blocks = paragraphs.toMutableList<Block>()
            for (figure in pictures.sortedBy { it.top }) {
                val at = blocks.indexOfFirst { it is Paragraph && it.top > figure.top }
                blocks.add(if (at < 0) blocks.size else at, figure)
            }
            val extent = if (lines.isEmpty()) null else RectF(
                lines.minOf { it.left }, lines.minOf { it.top }, lines.maxOf { it.right }, lines.maxOf { it.bottom },
            )
            onPage(PageContent(width, height, blocks, extent))
        }
        progress.at(count, count)
    }
}

/** Fewer characters than this on a page are not taken for all of its text. */
private const val SPARSE = 40

private fun hasPicture(page: PDPage) = page.resources?.let { all -> all.xObjectNames.any { all.isImageXObject(it) } } == true

private suspend fun recognize(pages: PageDocument, index: Int, width: Float, reader: TextReader, folder: File): List<Line> {
    val size = pages.sizes[index]
    val pixels = minOf(size.width * 200 / 72, 3000 * size.width / maxOf(size.width, size.height)).coerceAtLeast(1)
    val file = File(folder, "read.jpg")
    val bitmap = pages.renderPage(index, pixels)
    bitmap.saveJpeg(file)
    bitmap.recycle()
    return try {
        linesOf(reader.read(file), width / pixels)
    } finally {
        file.delete()
    }
}

/** Recognized boxes in pixels as lines in points, from top to bottom; boxes side by side make one line. */
internal fun linesOf(found: List<TextLine>, scale: Float): List<Line> {
    val rows = mutableListOf<MutableList<TextLine>>()
    for (line in found.filter { it.text.isNotBlank() }.sortedBy { (it.top + it.bottom) / 2 }) {
        val row = rows.lastOrNull()
        val middle = (line.top + line.bottom) / 2
        val beside = row != null && middle < row.maxOf { it.bottom } && middle > row.minOf { it.top }
        if (row != null && beside) row += line else rows += mutableListOf(line)
    }
    return rows.map { row ->
        row.sortBy { it.left }
        val tall = row.maxOf { it.bottom - it.top } * scale
        Line(
            listOf(Run(row.joinToString(" ") { it.text })), row.minOf { it.left } * scale, row.minOf { it.top } * scale,
            row.maxOf { it.right } * scale, row.maxOf { it.bottom } * scale, halfPoints(tall * .85f),
        )
    }
}

private fun halfPoints(size: Float) = Math.round(size * 2).coerceAtLeast(2) / 2f

private val LIST_START = Regex("^([•▪●◦‣·*-]|\\(?(\\d{1,3}|[a-zA-Z])[.)])\\s.*")

/** Groups the lines of one page, [pageWidth] points wide, by their gaps, indents, sizes and centering. */
internal fun paragraphs(lines: List<Line>, pageWidth: Float, recognized: Boolean = false): List<Paragraph> {
    if (lines.isEmpty()) return emptyList()
    // The size most characters have.
    val sizes = lines.sortedBy { it.size }
    var half = sizes.sumOf { it.text.length } / 2
    val body = sizes.first { half -= it.text.length; half <= 0 }.size
    // Recognized heights vary with the letters in a line.
    val larger = if (recognized) 1.35f else 1.18f
    val sized = if (!recognized) lines else lines.map { if (abs(it.size - body) < body * .2f) it.copy(size = body) else it }

    val blockLeft = sized.minOf { it.left }
    val blockRight = sized.maxOf { it.right }
    val gaps = sized.zipWithNext { a, b -> b.top - a.bottom }.filter { it >= 0 }.sorted()
    val usualGap = if (gaps.isEmpty()) 0f else gaps[gaps.size / 2]

    fun level(line: Line) = when {
        line.size < body * larger || line.text.length > 140 -> 0
        line.size >= body * 1.5f -> 1
        else -> 2
    }

    fun align(line: Line): Align {
        val wide = line.right - line.left
        return when {
            abs((line.left + line.right) / 2 - pageWidth / 2) < pageWidth * .025f &&
                line.left > pageWidth * .14f && wide < pageWidth * .72f -> Align.CENTER
            blockRight - line.right < pageWidth * .01f && line.left > pageWidth * .5f -> Align.RIGHT
            else -> Align.LEFT
        }
    }

    val groups = mutableListOf<MutableList<Line>>()
    for (line in sized) {
        val group = groups.lastOrNull()
        val last = group?.last()
        val starts = last == null || run {
            val gap = line.top - last.bottom
            val heading = level(line)
            gap > maxOf(minOf(usualGap, line.size) * 1.4f, line.size * .45f) ||
                line.top < last.top - line.size ||
                heading != level(last) ||
                abs(line.size - last.size) > line.size * .15f ||
                align(line) != align(last) ||
                heading == 0 && (
                    align(line) != Align.LEFT ||
                        line.left - group.minOf { it.left } > line.size * 1.2f ||
                        blockRight - last.right > maxOf(line.size * 4, (blockRight - blockLeft) * .15f) ||
                        LIST_START.matches(line.text)
                    )
        }
        if (starts) groups += mutableListOf(line) else group?.add(line)
    }
    return groups.map { group ->
        Paragraph(join(group), group.maxOf { it.size }, level(group.first()), align(group.first()), group.first().top)
    }
}

/** The lines of a paragraph as one text; a word cut by a hyphen at a line end is put together again. */
private fun join(lines: List<Line>): List<Run> {
    val runs = mutableListOf<Run>()
    fun add(run: Run) {
        val last = runs.lastOrNull()
        if (last != null && last.bold == run.bold) runs[runs.lastIndex] = last.copy(text = last.text + run.text) else runs += run
    }
    for (line in lines) {
        val before = runs.lastOrNull()?.text
        if (before != null) {
            val cut = before.length > 1 && before.last() == '-' && before[before.length - 2].isLetter() &&
                line.text.firstOrNull()?.isLowerCase() == true
            if (cut) runs[runs.lastIndex] = runs.last().copy(text = before.dropLast(1))
            else add(Run(" ", runs.last().bold))
        }
        line.runs.forEach(::add)
    }
    return runs
}

private class LineStripper : PDFTextStripper() {
    private val lines = mutableListOf<Line>()
    private val runs = mutableListOf<Run>()
    private val box = RectF()
    private var size = 0f
    private var space = false

    init {
        sortByPosition = true
    }

    fun lines(document: PDDocument, page: Int): List<Line> {
        startPage = page + 1
        endPage = page + 1
        getText(document)
        finishLine()
        return lines
    }

    override fun writeString(text: String, positions: MutableList<TextPosition>) {
        for (position in positions) {
            val characters = position.unicode ?: continue
            val tall = position.yScale.takeIf { it > 1f } ?: position.fontSizeInPt.takeIf { it > 1f } ?: position.heightDir
            val bold = isBold(position)
            if (characters.isBlank()) {
                space = true
                continue
            }
            if (space && runs.isNotEmpty()) add(" ", runs.last().bold)
            space = false
            add(characters, bold)
            val left = position.xDirAdj
            val piece = RectF(left, position.yDirAdj - tall * .8f, left + position.widthDirAdj, position.yDirAdj + tall * .22f)
            if (box.isEmpty) box.set(piece) else box.union(piece)
            size = maxOf(size, tall)
        }
    }

    private fun isBold(position: TextPosition): Boolean {
        val font = position.font ?: return false
        val name = font.name.orEmpty()
        return listOf("bold", "black", "heavy").any { name.contains(it, ignoreCase = true) } ||
            font.fontDescriptor?.let { it.isForceBold || it.fontWeight >= 600 } == true
    }

    private fun add(text: String, bold: Boolean) {
        val last = runs.lastOrNull()
        if (last == null || last.bold != bold) runs += Run(text, bold) else runs[runs.lastIndex] = last.copy(text = last.text + text)
    }

    override fun writeWordSeparator() {
        space = true
    }

    override fun writeLineSeparator() = finishLine()

    override fun writePageEnd() = finishLine()

    private fun finishLine() {
        if (runs.isNotEmpty()) lines += Line(runs.toList(), box.left, box.top, box.right, box.bottom, halfPoints(size))
        runs.clear()
        box.setEmpty()
        size = 0f
        space = false
    }
}

/** Pictures of a page, without the one that is the scan itself: it covers the page or lies under the text. */
private fun figuresOf(page: PDPage, index: Int, width: Float, height: Float, lines: List<Line>, folder: File): List<Figure> {
    val found = mutableListOf<Figure>()
    val engine = object : PDFStreamEngine() {
        init {
            addOperator(Concatenate())
            addOperator(Save())
            addOperator(Restore())
            addOperator(SetGraphicsStateParameters())
            addOperator(DrawObject())
        }

        override fun processOperator(operator: Operator, operands: MutableList<COSBase>) {
            val name = operands.firstOrNull() as? COSName
            if (operator.name != "Do" || name == null || resources?.isImageXObject(name) != true) {
                super.processOperator(operator, operands)
                return
            }
            if (found.size >= 40) return
            val matrix = graphicsState.currentTransformationMatrix
            val box = boxOf(page, listOf(matrix.transformPoint(0f, 0f), matrix.transformPoint(1f, 1f),
                matrix.transformPoint(0f, 1f), matrix.transformPoint(1f, 0f)))
            if (box.width() < 8 || box.height() < 8 || isScan(box, width, height, lines)) return
            val image = resources.getXObject(name) as? PDImageXObject ?: return
            if (image.isStencil) return
            // A picture in a format that cannot be decoded is left out.
            try {
                var sample = 1
                while (maxOf(image.width, image.height) / sample > 2000) sample *= 2
                val bitmap = image.getImage(null, sample) ?: return
                val clear = bitmap.hasAlpha()
                val file = File(folder, "figure-$index-${found.size}.${if (clear) "png" else "jpg"}")
                file.outputStream().use {
                    bitmap.compress(if (clear) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 90, it)
                }
                bitmap.recycle()
                found += Figure(box, file)
            } catch (e: Exception) {
                return
            } catch (e: OutOfMemoryError) {
                return
            }
        }
    }
    engine.processPage(page)
    return found
}

private fun isScan(box: RectF, width: Float, height: Float, lines: List<Line>): Boolean {
    if (box.width() >= width * .9f && box.height() >= height * .9f) return true
    if (box.width() * box.height() < width * height * .5f) return false
    return lines.isNotEmpty() && lines.count { box.contains((it.left + it.right) / 2, (it.top + it.bottom) / 2) } > lines.size / 2
}

/** The corners of something in PDF space as a box on the page as it is shown. */
private fun boxOf(page: PDPage, corners: List<PointF>): RectF {
    val crop = page.cropBox
    val points = corners.map {
        val x = it.x - crop.lowerLeftX
        val y = it.y - crop.lowerLeftY
        when (Math.floorMod(page.rotation, 360)) {
            90 -> PointF(y, x)
            180 -> PointF(crop.width - x, y)
            270 -> PointF(crop.height - y, crop.width - x)
            else -> PointF(x, crop.height - y)
        }
    }
    return RectF(points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y })
}
