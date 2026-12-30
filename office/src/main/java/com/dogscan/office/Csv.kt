package com.dogscan.office

import java.io.BufferedReader
import java.io.File
import java.io.Reader
import java.io.Writer
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private const val MAX_ROWS = 1_048_576
private const val MAX_COLUMNS = 16_384

/**
 * The encoding of a text, from its first [size] bytes. Files from Windows are often not UTF-8: Notepad and Excel also
 * write UTF-16 and the old Western European code page. [complete] is false when the file goes on after [size].
 */
fun charsetOf(bytes: ByteArray, size: Int, complete: Boolean): Charset {
    fun startsWith(vararg mark: Int) = size >= mark.size && mark.indices.all { bytes[it] == mark[it].toByte() }
    if (startsWith(0xFF, 0xFE)) return Charsets.UTF_16LE
    if (startsWith(0xFE, 0xFF)) return Charsets.UTF_16BE
    val result = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes, 0, size), CharBuffer.allocate(size), complete)
    return if (result.isError) Charset.forName("windows-1252") else Charsets.UTF_8
}

/**
 * Turns a CSV or TSV file into a workbook. LibreOffice would ask how to read it, in a dialog that a phone does not have.
 * Dates and long numbers such as account numbers stay as they are written.
 */
internal fun csvToXlsx(source: File, target: File): File {
    val charset = source.inputStream().use { input ->
        val start = ByteArray(1 shl 20)
        var size = 0
        while (size < start.size) size += input.read(start, size, start.size - size).takeIf { it > 0 } ?: break
        charsetOf(start, size, complete = source.length() <= size)
    }
    fun open() = source.bufferedReader(charset).apply {
        mark(1)
        if (read() != 0xFEFF) reset()
    }

    val named = open().use { it.readLine() }?.removeSurrounding("\"")?.takeIf { it.length == 5 && it.startsWith("sep=", ignoreCase = true) }
    val separator = named?.last() ?: if (source.extension.equals("tsv", ignoreCase = true)) '\t' else open().use(::separatorOf)
    fun rows(onRow: (List<String>) -> Unit) = open().use { reader ->
        // Excel's own way to name the separator is not part of the table.
        if (named != null) reader.readLine()
        readCsv(reader, separator, onRow)
    }

    val widths = ArrayList<Int>()
    rows { row ->
        row.forEachIndexed { index, text ->
            if (index == widths.size) widths += 8
            widths[index] = maxOf(widths[index], text.length.coerceAtMost(50))
        }
    }
    val name = source.nameWithoutExtension.replace(Regex("[\\[\\]:*?/\\\\']"), " ").trim().take(31).ifEmpty { "Sheet1" }
    ZipOutputStream(target.outputStream().buffered()).use { zip ->
        fun part(path: String, write: (Writer) -> Unit) {
            zip.putNextEntry(ZipEntry(path))
            zip.writer().apply(write).flush()
        }
        for ((path, text) in frame(name)) part(path) { it.write(XML + text) }
        part("xl/worksheets/sheet1.xml") { out ->
            out.write("$XML<worksheet xmlns=\"$MAIN\">")
            if (widths.isNotEmpty()) out.write("<cols>")
            widths.forEachIndexed { index, width ->
                out.write("<col min=\"${index + 1}\" max=\"${index + 1}\" width=\"${width + 2}\" customWidth=\"1\"/>")
            }
            if (widths.isNotEmpty()) out.write("</cols>")
            out.write("<sheetData>")
            rows { row ->
                out.write("<row>")
                for (text in row) when {
                    text.isEmpty() -> out.write("<c/>")
                    NUMBER.matches(text) -> out.write("<c><v>$text</v></c>")
                    else -> out.write("<c t=\"inlineStr\"><is><t xml:space=\"preserve\">${escape(text)}</t></is></c>")
                }
                out.write("</row>")
            }
            out.write("</sheetData></worksheet>")
        }
    }
    return target
}

/** The separator that splits the first lines most evenly. A semicolon wins from a comma, which may be a decimal sign. */
internal fun separatorOf(reader: Reader): Char {
    val counts = List(4) { ArrayList<Int>() }
    val candidates = "\t;|,"
    var quoted = false
    var line = IntArray(4)
    var used = 0
    while (counts[0].size < 20 && used++ < 1 shl 16) {
        val char = reader.read()
        if (char == '"'.code) quoted = !quoted
        if (char < 0 || char == '\n'.code && !quoted) {
            if (line.any { it > 0 }) line.forEachIndexed { index, count -> counts[index] += count }
            line = IntArray(4)
            if (char < 0) break
        }
        val index = if (quoted) -1 else candidates.indexOf(char.toChar())
        if (index >= 0) line[index]++
    }
    val even = counts.indexOfFirst { it.isNotEmpty() && it[0] > 0 && it.all { count -> count == it[0] } }
    if (even >= 0) return candidates[even]
    return candidates[counts.indices.maxBy { counts[it].sum() }].takeIf { counts.any { it.sum() > 0 } } ?: ','
}

/** Fields may be quoted, and then hold separators, line ends and doubled quotes. */
internal fun readCsv(reader: BufferedReader, separator: Char, onRow: (List<String>) -> Unit) {
    val field = StringBuilder()
    var row = ArrayList<String>()
    var rows = 0
    var quoted = false
    fun endField() {
        if (row.size < MAX_COLUMNS) row += field.toString()
        field.clear()
    }
    fun endRow() {
        endField()
        onRow(row)
        row = ArrayList(row.size)
        rows++
    }
    var next = reader.read()
    while (next >= 0 && rows < MAX_ROWS) {
        val char = next.toChar()
        next = reader.read()
        when {
            quoted && char == '"' && next == '"'.code -> {
                field.append(char)
                next = reader.read()
            }
            quoted && char == '"' -> quoted = false
            quoted -> field.append(char)
            char == '"' && field.isEmpty() -> quoted = true
            char == separator -> endField()
            char == '\r' && next == '\n'.code -> Unit
            char == '\n' || char == '\r' -> endRow()
            else -> field.append(char)
        }
    }
    if (rows < MAX_ROWS && (field.isNotEmpty() || row.isNotEmpty())) endRow()
}

/** Not "007" or a number with more digits than a workbook can hold. */
private val NUMBER = Regex("-?(0|[1-9][0-9]{0,10})(\\.[0-9]{1,10})?")

private const val XML = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
private const val MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"

/** The parts of a workbook around its one sheet. */
private fun frame(sheet: String): Map<String, String> {
    val packages = "http://schemas.openxmlformats.org/package/2006"
    val relations = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    val types = "application/vnd.openxmlformats-officedocument.spreadsheetml"
    fun link(id: Int, type: String, target: String) = "<Relationship Id=\"rId$id\" Type=\"$relations/$type\" Target=\"$target\"/>"
    return mapOf(
        "[Content_Types].xml" to "<Types xmlns=\"$packages/content-types\">" +
            "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
            "<Override PartName=\"/xl/workbook.xml\" ContentType=\"$types.sheet.main+xml\"/>" +
            "<Override PartName=\"/xl/styles.xml\" ContentType=\"$types.styles+xml\"/>" +
            "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"$types.worksheet+xml\"/></Types>",
        "_rels/.rels" to "<Relationships xmlns=\"$packages/relationships\">${link(1, "officeDocument", "xl/workbook.xml")}</Relationships>",
        "xl/workbook.xml" to "<workbook xmlns=\"$MAIN\" xmlns:r=\"$relations\"><sheets>" +
            "<sheet name=\"${escape(sheet)}\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>",
        "xl/_rels/workbook.xml.rels" to "<Relationships xmlns=\"$packages/relationships\">" +
            "${link(1, "worksheet", "worksheets/sheet1.xml")}${link(2, "styles", "styles.xml")}</Relationships>",
        "xl/styles.xml" to "<styleSheet xmlns=\"$MAIN\"><fonts count=\"1\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts>" +
            "<fills count=\"1\"><fill><patternFill patternType=\"none\"/></fill></fills><borders count=\"1\"><border/></borders>" +
            "<cellStyleXfs count=\"1\"><xf/></cellStyleXfs><cellXfs count=\"1\"><xf/></cellXfs></styleSheet>",
    )
}

/** Also leaves out the characters that XML cannot hold. */
private fun escape(text: String): String = buildString(text.length + 16) {
    text.forEachIndexed { index, char ->
        when {
            char == '&' -> append("&amp;")
            char == '<' -> append("&lt;")
            char == '>' -> append("&gt;")
            char == '"' -> append("&quot;")
            char < ' ' && char !in "\t\n\r" || char == '\uFFFE' || char == '\uFFFF' -> Unit
            char.isHighSurrogate() && text.getOrNull(index + 1)?.isLowSurrogate() != true -> Unit
            char.isLowSurrogate() && text.getOrNull(index - 1)?.isHighSurrogate() != true -> Unit
            else -> append(char)
        }
    }
}
