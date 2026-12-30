package com.dogscan.app.viewer

import android.util.Xml
import java.io.File
import java.util.zip.ZipFile
import org.xmlpull.v1.XmlPullParser

/*
 * The little that is read straight from the ZIP inside .pptx and .xlsx files. Everything else goes through
 * the office engine.
 */

private fun <T> ZipFile.parse(path: String, block: (XmlPullParser) -> T): T? {
    val entry = getEntry(path) ?: return null
    return getInputStream(entry).use { input ->
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(input, null)
        block(parser)
    }
}

private inline fun XmlPullParser.forEachEvent(action: (Int) -> Unit) {
    var event = eventType
    while (event != XmlPullParser.END_DOCUMENT) {
        action(event)
        event = next()
    }
}

private fun XmlPullParser.attribute(name: String): String? = getAttributeValue(null, name)

private class Relation(val type: String, val target: String)

private fun ZipFile.relations(part: String): Map<String, Relation> {
    val folder = part.substringBeforeLast('/')
    val path = "$folder/_rels/${part.substringAfterLast('/')}.rels"
    return parse(path) { parser ->
        buildMap {
            parser.forEachEvent {
                if (it != XmlPullParser.START_TAG || parser.name != "Relationship") return@forEachEvent
                val target = parser.attribute("Target") ?: return@forEachEvent
                put(parser.attribute("Id").orEmpty(), Relation(parser.attribute("Type").orEmpty(), resolve(folder, target)))
            }
        }
    }.orEmpty()
}

private fun resolve(folder: String, target: String): String {
    if (target.startsWith('/')) return target.drop(1)
    val parts = folder.split('/').toMutableList()
    target.split('/').forEach { if (it == "..") parts.removeLastOrNull() else parts.add(it) }
    return parts.joinToString("/")
}

/** Speaker notes of the slides in show order. Hidden slides are left out, as they are in the converted pages. */
fun readPptxNotes(file: File): List<String> = ZipFile(file).use { zip ->
    val presentation = "ppt/presentation.xml"
    val relations = zip.relations(presentation)
    val ids = zip.parse(presentation) { parser ->
        buildList {
            parser.forEachEvent {
                if (it == XmlPullParser.START_TAG && parser.name == "p:sldId") parser.attribute("r:id")?.let(::add)
            }
        }
    }.orEmpty()
    ids.mapNotNull { relations[it]?.target }.filterNot { zip.isHidden(it) }.map { slide ->
        val notes = zip.relations(slide).values.firstOrNull { it.type.endsWith("/notesSlide") }
        notes?.let { zip.notesText(it.target) }.orEmpty()
    }
}

private fun ZipFile.isHidden(slide: String) = parse(slide) { parser ->
    while (parser.next() != XmlPullParser.END_DOCUMENT) {
        if (parser.eventType == XmlPullParser.START_TAG && parser.name == "p:sld") return@parse parser.attribute("show") == "0"
    }
    false
} == true

/** The text of the body placeholder only: the notes page also holds the slide number and the date. */
private fun ZipFile.notesText(path: String): String = parse(path) { parser ->
    val result = StringBuilder()
    val shape = StringBuilder()
    var body = false
    var inText = false
    parser.forEachEvent { event ->
        when (event) {
            XmlPullParser.START_TAG -> when (parser.name) {
                "p:sp" -> {
                    shape.clear()
                    body = false
                }
                "p:ph" -> body = parser.attribute("type") == "body"
                "a:t" -> inText = true
                "a:br" -> shape.append('\n')
            }
            XmlPullParser.TEXT -> if (inText) shape.append(parser.text)
            XmlPullParser.END_TAG -> when (parser.name) {
                "a:t" -> inText = false
                "a:p" -> shape.append('\n')
                "p:sp" -> if (body) result.append(shape)
            }
        }
    }
    result.toString().trim()
}.orEmpty()

/** The words in the cells of an .xlsx file, for the search on the home screen. Empty for other formats. */
fun readXlsxText(file: File, limit: Int = 200_000): String = runCatching {
    ZipFile(file).use { zip ->
        zip.parse("xl/sharedStrings.xml") { parser ->
            val text = StringBuilder()
            var inText = false
            while (parser.next() != XmlPullParser.END_DOCUMENT && text.length < limit) {
                when (parser.eventType) {
                    XmlPullParser.START_TAG -> inText = parser.name == "t"
                    XmlPullParser.TEXT -> if (inText) text.append(parser.text)
                    XmlPullParser.END_TAG -> {
                        if (parser.name == "si") text.append('\n')
                        inText = false
                    }
                }
            }
            text.toString().trim()
        }
    }
}.getOrNull().orEmpty()
