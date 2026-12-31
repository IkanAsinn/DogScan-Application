package com.dogscan.app.tools

import com.dogscan.app.scan.export.TextReader
import com.dogscan.app.viewer.PageDocument
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

private const val WORD_NS = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
private const val PICTURE_NS = "http://schemas.openxmlformats.org/drawingml/2006/picture"

/** Twentieths of a point, the unit of Word's page measures. Word takes pages up to 22 inches. */
private fun twips(points: Float) = (points * 20).roundToInt().coerceIn(0, 31680)

/**
 * Writes the text of [pdf] as an editable Word document, page for page, with the pictures on the pages when [figures].
 * [folder] holds temporary files.
 */
suspend fun writeDocx(
    pdf: File, pages: PageDocument, reader: TextReader, folder: File, figures: Boolean, out: File, progress: Progress,
) {
    val parts = File(folder, "docx").apply {
        deleteRecursively()
        mkdirs()
    }
    val body = File(parts, "body.xml")
    val media = mutableListOf<File>()
    body.bufferedWriter().use { writer ->
        var section: Section? = null
        readPages(pdf, pages, reader, parts, figures, progress) { page ->
            val current = section
            // A new section, which starts a new page too, only where the paper changes.
            val same = current != null && abs(current.width - page.width) < 1 && abs(current.height - page.height) < 1
            if (current != null && !same) writer.write("<w:p><w:pPr>${current.properties()}</w:pPr></w:p>")
            val now = if (same && current != null) current else Section(page.width, page.height)
            section = now
            now.add(page)
            var breakBefore = same
            for (block in page.blocks) {
                when (block) {
                    is Paragraph -> writer.write(paragraphXml(block, breakBefore))
                    is Figure -> {
                        media += block.file
                        writer.write(figureXml(block, media.size, page, breakBefore))
                    }
                }
                breakBefore = false
            }
            if (breakBefore) writer.write("<w:p><w:pPr><w:pageBreakBefore/></w:pPr></w:p>")
        }
        writer.write((section ?: Section(595f, 842f)).properties())
    }
    OpenXmlPackage(out).use { zip ->
        zip.xml(
            "[Content_Types].xml",
            contentTypes(
                listOf("word/document.xml" to "wordprocessingml.document.main", "word/styles.xml" to "wordprocessingml.styles"),
            ),
        )
        zip.xml("_rels/.rels", relationships(listOf("officeDocument" to "word/document.xml")))
        // rId1 is the styles, the pictures follow from rId2.
        val images = media.mapIndexed { index, file -> "image" to mediaName(index + 1, file) }
        zip.xml("word/_rels/document.xml.rels", relationships(listOf("styles" to "styles.xml") + images))
        zip.xml("word/styles.xml", styles())
        media.forEachIndexed { index, file -> zip.file("word/${mediaName(index + 1, file)}", file) }
        val document = File(parts, "document.xml")
        document.outputStream().use { output ->
            output.write(
                ("$XML_HEADER<w:document xmlns:w=\"$WORD_NS\" xmlns:r=\"$OFFICE_RELATIONS\" xmlns:a=\"$DRAWING_NS\" " +
                    "xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\" " +
                    "xmlns:pic=\"$PICTURE_NS\"><w:body>").toByteArray(),
            )
            body.inputStream().use { it.copyTo(output) }
            output.write("</w:body></w:document>".toByteArray())
        }
        zip.file("word/document.xml", document)
    }
    parts.deleteRecursively()
}

private fun mediaName(number: Int, file: File) = "media/image$number.${file.extension}"

/** The paper of a run of pages, with margins taken from where their text is. */
private class Section(val width: Float, val height: Float) {
    private var left = 90f
    private var top = 72f

    fun add(page: PageContent) {
        val text = page.extent ?: return
        left = minOf(left, text.left)
        top = minOf(top, text.top)
    }

    fun properties(): String {
        val side = twips(left.coerceIn(18f, width / 4))
        val end = twips(top.coerceIn(18f, height / 6))
        val landscape = if (width > height) " w:orient=\"landscape\"" else ""
        return "<w:sectPr><w:pgSz w:w=\"${twips(width)}\" w:h=\"${twips(height)}\"$landscape/>" +
            "<w:pgMar w:top=\"$end\" w:right=\"$side\" w:bottom=\"$end\" " +
            "w:left=\"$side\" w:header=\"0\" w:footer=\"0\" w:gutter=\"0\"/>" +
            "</w:sectPr>"
    }
}

private fun paragraphXml(paragraph: Paragraph, breakBefore: Boolean) = buildString {
    append("<w:p><w:pPr>")
    if (paragraph.level > 0) append("<w:pStyle w:val=\"Heading${paragraph.level}\"/>")
    if (breakBefore) append("<w:pageBreakBefore/>")
    when (paragraph.align) {
        Align.CENTER -> append("<w:jc w:val=\"center\"/>")
        Align.RIGHT -> append("<w:jc w:val=\"right\"/>")
        Align.LEFT -> Unit
    }
    append("</w:pPr>")
    val size = (paragraph.size * 2).roundToInt().coerceIn(10, 300)
    for (run in paragraph.runs) {
        append("<w:r><w:rPr>")
        if (run.bold) append("<w:b/><w:bCs/>")
        append("<w:sz w:val=\"$size\"/><w:szCs w:val=\"$size\"/></w:rPr>")
        append("<w:t xml:space=\"preserve\">${escapeXml(run.text)}</w:t></w:r>")
    }
    append("</w:p>")
}

private fun figureXml(figure: Figure, number: Int, page: PageContent, breakBefore: Boolean): String {
    val box = figure.box
    val scale = minOf(1f, page.width * .85f / box.width(), page.height * .85f / box.height())
    val width = (box.width() * scale * EMU).toLong().coerceAtLeast(1)
    val height = (box.height() * scale * EMU).toLong().coerceAtLeast(1)
    val align = if (abs(box.centerX() - page.width / 2) < page.width * .05f) "<w:jc w:val=\"center\"/>" else ""
    val breaks = if (breakBefore) "<w:pageBreakBefore/>" else ""
    return "<w:p><w:pPr>$breaks$align</w:pPr><w:r><w:drawing><wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\">" +
        "<wp:extent cx=\"$width\" cy=\"$height\"/><wp:docPr id=\"$number\" name=\"Picture $number\"/>" +
        "<a:graphic><a:graphicData uri=\"$PICTURE_NS\"><pic:pic><pic:nvPicPr>" +
        "<pic:cNvPr id=\"$number\" name=\"${figure.file.name}\"/><pic:cNvPicPr/></pic:nvPicPr>" +
        "<pic:blipFill><a:blip r:embed=\"rId${number + 1}\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>" +
        "<pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"$width\" cy=\"$height\"/></a:xfrm>" +
        "<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr></pic:pic></a:graphicData></a:graphic>" +
        "</wp:inline></w:drawing></w:r></w:p>"
}

private fun styles(): String {
    fun heading(level: Int) = "<w:style w:type=\"paragraph\" w:styleId=\"Heading$level\"><w:name w:val=\"heading $level\"/>" +
        "<w:basedOn w:val=\"Normal\"/><w:next w:val=\"Normal\"/><w:qFormat/>" +
        "<w:pPr><w:keepNext/><w:spacing w:before=\"160\" w:after=\"120\"/>" +
        "<w:outlineLvl w:val=\"${level - 1}\"/></w:pPr></w:style>"
    return "<w:styles xmlns:w=\"$WORD_NS\"><w:docDefaults><w:rPrDefault><w:rPr>" +
        "<w:rFonts w:ascii=\"Calibri\" w:hAnsi=\"Calibri\" w:eastAsia=\"Calibri\" w:cs=\"Calibri\"/><w:sz w:val=\"22\"/>" +
        "</w:rPr></w:rPrDefault><w:pPrDefault><w:pPr><w:spacing w:after=\"120\" w:line=\"240\" w:lineRule=\"auto\"/></w:pPr>" +
        "</w:pPrDefault></w:docDefaults>" +
        "<w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:name w:val=\"Normal\"/><w:qFormat/></w:style>" +
        heading(1) + heading(2) + "</w:styles>"
}
