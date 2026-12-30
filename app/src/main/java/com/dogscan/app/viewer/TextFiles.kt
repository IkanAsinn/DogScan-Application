package com.dogscan.app.viewer

import com.dogscan.office.charsetOf

/** Longer lines are cut, because laying out one huge text freezes the screen. */
private const val MAX_ROW = 2000

/** The text in the first [size] bytes. When the file goes on after them, a character cut in half at the end is left out. */
fun decodeText(bytes: ByteArray, size: Int, complete: Boolean): String {
    val text = String(bytes, 0, size, charsetOf(bytes, size, complete)).removePrefix("\uFEFF")
    return if (complete) text else text.trimEnd('\uFFFD')
}

/** The lines of a text, with those over [MAX_ROW] characters cut into several rows. */
class TextRows(text: String) {
    val list: List<String>

    /** Rows whose line goes on in the next one. */
    private val unfinished = mutableSetOf<Int>()

    init {
        val rows = ArrayList<String>()
        for (line in text.lineSequence()) {
            var start = 0
            while (line.length - start > MAX_ROW) {
                val end = cut(line, start)
                unfinished += rows.size
                rows += line.substring(start, end)
                start = end
            }
            rows += line.substring(start)
        }
        list = rows
    }

    /** After a space when there is one, and never inside a character made of two. */
    private fun cut(line: String, start: Int): Int {
        val space = line.lastIndexOf(' ', start + MAX_ROW - 1)
        if (space > start + MAX_ROW / 2) return space + 1
        return if (line[start + MAX_ROW - 1].isHighSurrogate()) start + MAX_ROW - 1 else start + MAX_ROW
    }

    /** The rows in which a match begins, also when it ends in the next row. */
    fun find(query: String): List<Int> = list.indices.filter { index ->
        val row = list[index]
        val text = if (index in unfinished) row + list[index + 1].take(query.length - 1) else row
        text.contains(query, ignoreCase = true)
    }
}
