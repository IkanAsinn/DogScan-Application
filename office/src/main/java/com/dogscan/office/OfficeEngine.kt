package com.dogscan.office

import android.graphics.Bitmap
import android.graphics.Rect
import java.io.File

/** Opens Office files with LibreOffice, on the phone. All sizes in twips: 1440 per inch, 1 px on a PC screen is 15. */
interface OfficeEngine {
    /** Lays the document out as pages. Used to show Word and PowerPoint files, and to print or share Excel files. */
    suspend fun convertToPdf(source: File, target: File, password: String? = null)

    /** The document as one HTML file, for the reading view. */
    suspend fun convertToHtml(source: File, target: File, password: String? = null)

    suspend fun openSheets(source: File, password: String? = null): SheetDocument
}

interface SheetDocument {
    val sheets: List<Sheet>

    /** Draws [area] of a sheet, given in twips, into a new bitmap of the given size. Without row and column headers. */
    suspend fun render(sheet: Int, area: Rect, width: Int, height: Int): Bitmap

    /** The cell at a position in twips, with its formula or value as typed. */
    suspend fun cellAt(sheet: Int, x: Int, y: Int): Cell

    suspend fun close()
}

/**
 * [columns] and [rows] hold the right and bottom edges in twips, so column n runs from columns[n - 1] to columns[n].
 * Hidden ones have no width. Only the used part of the sheet is covered.
 */
class Sheet(val name: String, val columns: IntArray, val rows: IntArray) {
    val width get() = columns.lastOrNull() ?: 0
    val height get() = rows.lastOrNull() ?: 0
}

/** [address] such as "D8", [content] such as "=SUM(D3:D7)". */
data class Cell(val address: String, val column: Int, val row: Int, val content: String)

class OfficeException(val reason: Reason, message: String, cause: Throwable? = null) : Exception(message, cause) {
    enum class Reason { PASSWORD_NEEDED, WRONG_PASSWORD, DAMAGED, CRASHED }
}
