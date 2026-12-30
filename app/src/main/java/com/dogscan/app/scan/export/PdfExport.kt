package com.dogscan.app.scan.export

import com.dogscan.app.scan.imaging.sizeOf
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import com.tom_roush.pdfbox.util.Matrix
import java.io.File

enum class PageSize { A4, PICTURE }

/**
 * Writes one PDF page per picture, one picture at a time and through temporary files.
 * The text of [reader] is laid invisibly over the picture so that it can be searched and copied.
 * Returns all recognized text.
 */
fun writePdf(pictures: Sequence<File>, size: PageSize, out: File, reader: TextReader? = null): String {
    val allText = StringBuilder()
    PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { document ->
        for (picture in pictures) {
            val (width, height) = sizeOf(picture)
            val box = if (size == PageSize.A4) {
                if (width > height) PDRectangle(PDRectangle.A4.height, PDRectangle.A4.width) else PDRectangle.A4
            } else {
                // The longer side gets the length of A4's longer side.
                val scale = PDRectangle.A4.height / maxOf(width, height)
                PDRectangle(width * scale, height * scale)
            }
            val page = PDPage(box)
            document.addPage(page)
            val scale = minOf(box.width / width, box.height / height)
            val x = (box.width - width * scale) / 2
            val y = (box.height - height * scale) / 2
            val image = picture.inputStream().use { JPEGFactory.createFromStream(document, it) }
            PDPageContentStream(document, page).use { content ->
                content.drawImage(image, x, y, width * scale, height * scale)
                reader?.read(picture)?.forEach { line ->
                    allText.appendLine(line.text)
                    content.invisibleText(line, x, y + height * scale, scale)
                }
            }
        }
        document.save(out)
    }
    return allText.toString()
}

private fun PDPageContentStream.invisibleText(line: TextLine, left: Float, top: Float, scale: Float) {
    val font = PDType1Font.HELVETICA
    val text = line.text.filter { font.canWrite(it) }
    if (text.isBlank()) return
    val size = (line.bottom - line.top) * scale
    val natural = font.getStringWidth(text) / 1000 * size
    if (size <= 0 || natural <= 0) return
    beginText()
    setRenderingMode(RenderingMode.NEITHER)
    setFont(font, size)
    // Stretched to the width of the line in the picture; the baseline sits a little above the bottom of the box.
    setTextMatrix(Matrix((line.right - line.left) * scale / natural, 0f, 0f, 1f, left + line.left * scale, top - line.bottom * scale + size * .2f))
    showText(text)
    endText()
}

private fun PDFont.canWrite(char: Char) = runCatching { encode(char.toString()) }.isSuccess
