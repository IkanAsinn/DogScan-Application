package com.dogscan.office

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer

/**
 * The right or bottom edges of columns or rows. LibreOffice packs equal neighbours together: [sizes] "1280:3 900:1023"
 * means that columns 0 to 3 are 1280 wide and those up to 1023 are 900. [hidden] and [filtered] "0:4 1:6 0:1023" hide
 * 5 and 6. Stops at [end], the end of the used part.
 */
internal fun edges(sizes: String, hidden: String, filtered: String, end: Long): IntArray {
    val hides = listOf(Spans(hidden), Spans(filtered))
    var result = IntArray(64)
    var edge = 0L
    var index = 0
    for (span in spans(sizes)) {
        while (index <= span.last && edge < end) {
            if (hides.none { it.at(index) == 1 }) edge += span.value
            if (index == result.size) result = result.copyOf(index * 2)
            result[index++] = edge.toInt()
        }
    }
    return result.copyOf(index)
}

/** [value] holds up to and including index [last]. */
private class Span(val value: Int, val last: Int)

private fun spans(text: String) = text.trim().split(' ').filter { ':' in it }.map { part ->
    val (value, last) = part.split(':').map(String::toInt)
    Span(value, last)
}

/** Looks values up in rising order only, so that a sheet with many spans stays fast. */
private class Spans(text: String) {
    private val spans = spans(text)
    private var current = 0

    fun at(index: Int): Int {
        while (current < spans.size && spans[current].last < index) current++
        return spans.getOrNull(current)?.value ?: 0
    }
}

internal fun writeSheets(sheets: List<Sheet>, file: File) = DataOutputStream(file.outputStream().buffered()).use { out ->
    fun write(edges: IntArray) {
        val bytes = ByteBuffer.allocate(edges.size * 4)
        bytes.asIntBuffer().put(edges)
        out.writeInt(edges.size)
        out.write(bytes.array())
    }
    out.writeInt(sheets.size)
    for (sheet in sheets) {
        out.writeUTF(sheet.name)
        write(sheet.columns)
        write(sheet.rows)
    }
}

internal fun readSheets(file: File): List<Sheet> = DataInputStream(file.inputStream().buffered()).use { input ->
    fun read(): IntArray {
        val edges = IntArray(input.readInt())
        val bytes = ByteArray(edges.size * 4).also(input::readFully)
        ByteBuffer.wrap(bytes).asIntBuffer().get(edges)
        return edges
    }
    List(input.readInt()) { Sheet(input.readUTF(), read(), read()) }
}
