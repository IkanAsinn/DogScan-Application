package com.dogscan.app.tools

import com.dogscan.app.scan.imaging.saveJpeg
import com.dogscan.app.viewer.PageDocument
import com.dogscan.app.viewer.PageSize
import com.dogscan.app.viewer.renderPage
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive

private const val SLIDE_NS = "http://schemas.openxmlformats.org/presentationml/2006/main"
private const val NAMESPACES = "xmlns:a=\"$DRAWING_NS\" xmlns:r=\"$OFFICE_RELATIONS\" xmlns:p=\"$SLIDE_NS\""

/** The slide sizes that PowerPoint takes, in EMU. */
private const val SMALLEST = 914_400L
private const val LARGEST = 51_206_400L

/** Width in pixels for a page drawn at [dpi] with its longest side at most [longest] pixels. */
fun pixelWidth(size: PageSize, dpi: Int, longest: Int): Int {
    val width = size.width.toLong() * dpi / 72
    val limit = longest.toLong() * size.width / maxOf(size.width, size.height)
    return minOf(width, limit).toInt().coerceAtLeast(1)
}

/** The size of all slides, in the proportions of the first page. */
internal fun slideSize(page: PageSize): Pair<Long, Long> {
    var width = page.width.toDouble() * EMU
    var height = page.height.toDouble() * EMU
    val scale = minOf(1.0, LARGEST / maxOf(width, height)) * maxOf(1.0, SMALLEST / minOf(width, height))
    width *= scale
    height *= scale
    return width.toLong().coerceIn(SMALLEST, LARGEST) to height.toLong().coerceIn(SMALLEST, LARGEST)
}

/** Writes a presentation with one slide per page, each holding the page as a picture. [folder] holds temporary files. */
suspend fun writePptx(pages: PageDocument, folder: File, out: File, progress: Progress) {
    val parts = File(folder, "pptx").apply {
        deleteRecursively()
        mkdirs()
    }
    val count = pages.sizes.size
    val (width, height) = slideSize(pages.sizes.first())
    OpenXmlPackage(out).use { zip ->
        for (index in 0 until count) {
            coroutineContext.ensureActive()
            progress.at(index, count)
            val size = pages.sizes[index]
            val bitmap = pages.renderPage(index, pixelWidth(size, 200, 2400))
            val picture = File(parts, "page.jpg")
            bitmap.saveJpeg(picture, 90)
            bitmap.recycle()
            val number = index + 1
            zip.file("ppt/media/image$number.jpg", picture)
            val scale = minOf(width.toDouble() / size.width, height.toDouble() / size.height)
            val wide = (size.width * scale).toLong()
            val tall = (size.height * scale).toLong()
            zip.xml("ppt/slides/slide$number.xml", slide((width - wide) / 2, (height - tall) / 2, wide, tall, number))
            zip.xml(
                "ppt/slides/_rels/slide$number.xml.rels",
                relationships(
                    listOf("slideLayout" to "../slideLayouts/slideLayout1.xml", "image" to "../media/image$number.jpg"),
                ),
            )
        }
        progress.at(count, count)
        val main = "presentationml"
        zip.xml(
            "[Content_Types].xml",
            contentTypes(
                listOf(
                    "ppt/presentation.xml" to "$main.presentation.main",
                    "ppt/slideMasters/slideMaster1.xml" to "$main.slideMaster",
                    "ppt/slideLayouts/slideLayout1.xml" to "$main.slideLayout",
                    "ppt/theme/theme1.xml" to "theme",
                ) + (1..count).map { "ppt/slides/slide$it.xml" to "$main.slide" },
            ),
        )
        zip.xml("_rels/.rels", relationships(listOf("officeDocument" to "ppt/presentation.xml")))
        // rId1 is the master, the slides follow from rId2.
        val slides = (1..count).joinToString("") { "<p:sldId id=\"${255 + it}\" r:id=\"rId${it + 1}\"/>" }
        zip.xml(
            "ppt/presentation.xml",
            "<p:presentation $NAMESPACES><p:sldMasterIdLst><p:sldMasterId id=\"2147483648\" r:id=\"rId1\"/></p:sldMasterIdLst>" +
                "<p:sldIdLst>$slides</p:sldIdLst><p:sldSz cx=\"$width\" cy=\"$height\"/>" +
                "<p:notesSz cx=\"6858000\" cy=\"9144000\"/></p:presentation>",
        )
        zip.xml(
            "ppt/_rels/presentation.xml.rels",
            relationships(
                listOf("slideMaster" to "slideMasters/slideMaster1.xml") +
                    (1..count).map { "slide" to "slides/slide$it.xml" } + ("theme" to "theme/theme1.xml"),
            ),
        )
        zip.xml(
            "ppt/slideMasters/slideMaster1.xml",
            "<p:sldMaster $NAMESPACES><p:cSld><p:spTree>$TREE</p:spTree></p:cSld>" +
                "<p:clrMap bg1=\"lt1\" tx1=\"dk1\" bg2=\"lt2\" tx2=\"dk2\" accent1=\"accent1\" accent2=\"accent2\" " +
                "accent3=\"accent3\" accent4=\"accent4\" accent5=\"accent5\" accent6=\"accent6\" hlink=\"hlink\" " +
                "folHlink=\"folHlink\"/><p:sldLayoutIdLst><p:sldLayoutId id=\"2147483649\" r:id=\"rId1\"/></p:sldLayoutIdLst>" +
                "</p:sldMaster>",
        )
        zip.xml(
            "ppt/slideMasters/_rels/slideMaster1.xml.rels",
            relationships(listOf("slideLayout" to "../slideLayouts/slideLayout1.xml", "theme" to "../theme/theme1.xml")),
        )
        zip.xml(
            "ppt/slideLayouts/slideLayout1.xml",
            "<p:sldLayout $NAMESPACES type=\"blank\"><p:cSld name=\"Blank\"><p:spTree>$TREE</p:spTree></p:cSld>" +
                "<p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sldLayout>",
        )
        zip.xml(
            "ppt/slideLayouts/_rels/slideLayout1.xml.rels",
            relationships(listOf("slideMaster" to "../slideMasters/slideMaster1.xml")),
        )
        zip.xml("ppt/theme/theme1.xml", theme())
    }
    parts.deleteRecursively()
}

/** The empty group every slide starts with. */
private const val TREE = "<p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>"

private fun slide(x: Long, y: Long, width: Long, height: Long, number: Int) =
    "<p:sld $NAMESPACES><p:cSld><p:spTree>$TREE<p:pic><p:nvPicPr>" +
        "<p:cNvPr id=\"2\" name=\"Page $number\" descr=\"Page $number\"/>" +
        "<p:cNvPicPr><a:picLocks noChangeAspect=\"1\"/></p:cNvPicPr><p:nvPr/></p:nvPicPr>" +
        "<p:blipFill><a:blip r:embed=\"rId2\"/><a:stretch><a:fillRect/></a:stretch></p:blipFill>" +
        "<p:spPr><a:xfrm><a:off x=\"$x\" y=\"$y\"/><a:ext cx=\"$width\" cy=\"$height\"/></a:xfrm>" +
        "<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></p:spPr></p:pic></p:spTree></p:cSld>" +
        "<p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sld>"

/** PowerPoint does not open a file without a complete theme. */
private fun theme(): String {
    val colors = listOf(
        "dk1" to "000000", "lt1" to "FFFFFF", "dk2" to "1F2937", "lt2" to "F3F4F6", "accent1" to "2563EB",
        "accent2" to "EA580C", "accent3" to "16A34A", "accent4" to "CA8A04", "accent5" to "9333EA", "accent6" to "0891B2",
        "hlink" to "1D4ED8", "folHlink" to "7E22CE",
    ).joinToString("") { (name, value) -> "<a:$name><a:srgbClr val=\"$value\"/></a:$name>" }
    val font = "<a:latin typeface=\"Calibri\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/>"
    val fill = "<a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill>"
    val line = "<a:ln w=\"9525\">$fill</a:ln>"
    val effect = "<a:effectStyle><a:effectLst/></a:effectStyle>"
    return "<a:theme xmlns:a=\"$DRAWING_NS\" name=\"DogScan\">" +
        "<a:themeElements><a:clrScheme name=\"DogScan\">$colors</a:clrScheme>" +
        "<a:fontScheme name=\"DogScan\"><a:majorFont>$font</a:majorFont><a:minorFont>$font</a:minorFont></a:fontScheme>" +
        "<a:fmtScheme name=\"DogScan\"><a:fillStyleLst>${fill.repeat(3)}</a:fillStyleLst>" +
        "<a:lnStyleLst>${line.repeat(3)}</a:lnStyleLst><a:effectStyleLst>${effect.repeat(3)}</a:effectStyleLst>" +
        "<a:bgFillStyleLst>${fill.repeat(3)}</a:bgFillStyleLst></a:fmtScheme></a:themeElements></a:theme>"
}
