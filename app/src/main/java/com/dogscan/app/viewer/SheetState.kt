package com.dogscan.app.viewer

import android.graphics.Bitmap
import android.graphics.Rect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import com.dogscan.office.Cell
import com.dogscan.office.Sheet
import com.dogscan.office.SheetDocument

/** A tapped cell. [column] and [row] count from zero, [content] comes from the engine. */
data class Selection(val column: Int, val row: Int, val address: String, val content: String)

/** How many columns and rows stay in place while the rest scrolls. */
data class Frozen(val columns: Int = 0, val rows: Int = 0)

/** "A" for the first column, then "B" up to "Z", "AA" and so on. */
fun columnName(index: Int): String =
    if (index < 26) ('A' + index).toString() else columnName(index / 26 - 1) + ('A' + index % 26)

/** The column or row that covers [position] in twips, or null past the last one. Hidden ones are never hit. */
fun IntArray.indexAt(position: Int): Int? {
    val found = binarySearch(position)
    var index = if (found >= 0) found + 1 else -found - 1
    while (index < size && this[index] <= position) index++
    return index.takeIf { position >= 0 && it < size }
}

/** Left or top edge of column or row [index]. */
fun IntArray.start(index: Int) = if (index <= 0) 0 else this[index - 1]

/** What the spreadsheet viewer remembers about the open file. */
class SheetState(val document: SheetDocument) {
    var index by mutableIntStateOf(0)
    private val viewports = mutableMapOf<Int, Viewport>()
    private val selections = mutableStateMapOf<Int, Selection>()
    private val frozen = mutableStateMapOf<Int, Frozen>()

    val sheet: Sheet get() = document.sheets[index]
    val viewport: Viewport
        get() = viewports.getOrPut(index) { Viewport(sheet.width.toFloat(), sheet.height.toFloat(), centered = false) }
    val selection get() = selections[index]
    val freeze get() = frozen[index] ?: Frozen()

    suspend fun render(tile: Tile): Bitmap {
        val area = Rect().also { tile.area.round(it) }
        return document.render(tile.key.block, area, tile.width, tile.height)
    }

    /** Selects the cell at a position in twips. */
    suspend fun select(x: Int, y: Int) {
        val at = index
        val column = document.sheets[at].columns.indexAt(x) ?: return
        val row = document.sheets[at].rows.indexAt(y) ?: return
        val cell: Cell? = runCatching { document.cellAt(at, x, y) }.getOrNull()
        selections[at] = Selection(column, row, cell?.address ?: "${columnName(column)}${row + 1}", cell?.content.orEmpty())
    }

    /**
     * Pins the rows above and the columns left of the selected cell, or releases them.
     * False when there is nothing to pin or the pinned part would fill the screen.
     */
    fun toggleFreeze(): Boolean {
        if (freeze != Frozen()) {
            frozen.remove(index)
            return true
        }
        val selected = selection ?: return false
        val view = viewport
        val pinned = Frozen(selected.column, selected.row)
        val fits = sheet.columns.start(pinned.columns) * view.zoom < view.width * .8f &&
            sheet.rows.start(pinned.rows) * view.zoom < view.height * .8f
        if (pinned == Frozen() || !fits) return false
        frozen[index] = pinned
        view.scrollTo(0f, 0f)
        return true
    }

    fun fitWidth() {
        val view = viewport
        view.zoomTo(view.width / sheet.width, 0f, 0f)
        view.scrollTo(0f, view.y)
        view.settle()
    }
}
