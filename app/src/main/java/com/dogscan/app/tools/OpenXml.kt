package com.dogscan.app.tools

import java.io.Closeable
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal const val XML_HEADER = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
internal const val PACKAGE_NS = "http://schemas.openxmlformats.org/package/2006"
internal const val OFFICE_RELATIONS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
internal const val DRAWING_NS = "http://schemas.openxmlformats.org/drawingml/2006/main"

/** English Metric Units in a point, the unit of drawings. */
internal const val EMU = 12700

/** A Word or PowerPoint file being written: a ZIP of XML parts and pictures. */
internal class OpenXmlPackage(file: File) : Closeable {
    private val zip = ZipOutputStream(file.outputStream().buffered())

    fun xml(path: String, content: String) {
        zip.putNextEntry(ZipEntry(path))
        zip.write((XML_HEADER + content).toByteArray())
    }

    fun file(path: String, source: File) {
        zip.putNextEntry(ZipEntry(path))
        source.inputStream().use { it.copyTo(zip) }
    }

    override fun close() = zip.close()
}

/** [links] are pairs of a relationship type and a target; their ids are rId1, rId2 and so on. */
internal fun relationships(links: List<Pair<String, String>>) = links.withIndex().joinToString(
    "", "<Relationships xmlns=\"$PACKAGE_NS/relationships\">", "</Relationships>",
) { (index, link) -> "<Relationship Id=\"rId${index + 1}\" Type=\"$OFFICE_RELATIONS/${link.first}\" Target=\"${link.second}\"/>" }

/** [overrides] are pairs of a part and its type below application/vnd.openxmlformats-officedocument. */
internal fun contentTypes(overrides: List<Pair<String, String>>) = buildString {
    append("<Types xmlns=\"$PACKAGE_NS/content-types\">")
    append("<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>")
    append("<Default Extension=\"xml\" ContentType=\"application/xml\"/>")
    append("<Default Extension=\"jpg\" ContentType=\"image/jpeg\"/><Default Extension=\"png\" ContentType=\"image/png\"/>")
    for ((part, type) in overrides) {
        append("<Override PartName=\"/$part\" ContentType=\"application/vnd.openxmlformats-officedocument.$type+xml\"/>")
    }
    append("</Types>")
}

/** For element text and attribute values. Leaves out the characters that XML cannot hold. */
internal fun escapeXml(text: String): String = buildString(text.length + 16) {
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
