package com.dogscan.app.viewer

import android.graphics.RectF
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class OutlineEntry(val title: String, val page: Int, val depth: Int)

/** The text of a page and where each character is, four numbers per character in page units. */
class PageText(val text: String, private val boxes: FloatArray) {
    /** One list per match, with one rectangle per line the match touches. */
    fun find(query: String): List<List<RectF>> {
        if (query.isBlank()) return emptyList()
        return generateSequence(text.indexOf(query, ignoreCase = true).takeIf { it >= 0 }) { from ->
            text.indexOf(query, from + query.length, ignoreCase = true).takeIf { it >= 0 }
        }.map { rects(it, it + query.length) }.filter { it.isNotEmpty() }.toList()
    }

    private fun rects(start: Int, end: Int): List<RectF> {
        val lines = mutableListOf<RectF>()
        for (index in start until end) {
            val at = index * 4
            if (boxes[at].isNaN()) continue
            val box = RectF(boxes[at], boxes[at + 1], boxes[at + 2], boxes[at + 3])
            val line = lines.lastOrNull()
            if (line != null && box.centerY() in line.top..line.bottom) line.union(box) else lines += box
        }
        return lines
    }
}

/** Text and bookmarks of a PDF through PdfBox. PdfBox documents are not thread safe, hence the lock. */
class PdfText(private val file: File) {
    private val lock = Mutex()
    private var document: PDDocument? = null
    private var closed = false

    private suspend fun <T> use(block: (PDDocument) -> T): T = withContext(Dispatchers.IO) {
        lock.withLock {
            check(!closed) { "Document is closed" }
            val open = document ?: PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly()).also { document = it }
            block(open)
        }
    }

    suspend fun page(index: Int): PageText = use { document ->
        val stripper = PositionStripper()
        stripper.startPage = index + 1
        stripper.endPage = index + 1
        stripper.getText(document)
        stripper.result()
    }

    /** The plain text for the search on the home screen, at most about [limit] characters. */
    suspend fun text(limit: Int = 200_000): String {
        val all = StringBuilder()
        var index = 0
        val pages = use { it.numberOfPages }
        while (index < pages && all.length < limit) {
            all.append(page(index).text).append('\n')
            index++
        }
        return all.toString().trim()
    }

    suspend fun outline(): List<OutlineEntry> = use { document ->
        val root = document.documentCatalog.documentOutline ?: return@use emptyList()
        val entries = mutableListOf<OutlineEntry>()
        fun walk(node: PDOutlineNode, depth: Int) {
            for (item in node.children()) {
                // A damaged file may link its bookmarks in a circle.
                if (entries.size >= 2000 || depth > 8) return
                val page = runCatching { item.findDestinationPage(document)?.let(document.pages::indexOf) }.getOrNull()
                if (page != null && page >= 0) entries += OutlineEntry(item.title.orEmpty(), page, depth)
                walk(item, depth + 1)
            }
        }
        walk(root, 0)
        entries
    }

    suspend fun close() = withContext(Dispatchers.IO) {
        lock.withLock {
            closed = true
            document?.close()
            document = null
        }
    }

    private class PositionStripper : PDFTextStripper() {
        private val text = StringBuilder()
        private var boxes = FloatArray(1024)

        init {
            sortByPosition = true
        }

        private fun add(character: Char, left: Float, top: Float, right: Float, bottom: Float) {
            val at = text.length * 4
            if (at + 4 > boxes.size) boxes = boxes.copyOf(boxes.size * 2)
            boxes[at] = left
            boxes[at + 1] = top
            boxes[at + 2] = right
            boxes[at + 3] = bottom
            text.append(character)
        }

        private fun gap() {
            if (text.isNotEmpty() && text.last() != ' ') add(' ', Float.NaN, Float.NaN, Float.NaN, Float.NaN)
        }

        override fun writeString(string: String, positions: MutableList<TextPosition>) {
            for (position in positions) {
                val characters = position.unicode ?: continue
                val width = position.widthDirAdj / characters.length.coerceAtLeast(1)
                val height = position.fontSizeInPt.takeIf { it > 1f } ?: position.heightDir
                characters.forEachIndexed { index, character ->
                    val left = position.xDirAdj + index * width
                    add(character, left, position.yDirAdj - height * .8f, left + width, position.yDirAdj + height * .22f)
                }
            }
        }

        override fun writeWordSeparator() = gap()
        override fun writeLineSeparator() = gap()

        fun result() = PageText(text.toString().trimEnd(), boxes)
    }
}
