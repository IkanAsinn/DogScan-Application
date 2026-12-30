package com.dogscan.app.data

/** The file types the app opens, each with the MIME type pickers and share targets expect. */
private val types: Map<String, Pair<DocKind, String>> = buildMap {
    fun add(kind: DocKind, vararg entries: Pair<String, String>) = entries.forEach { put(it.first, kind to it.second) }
    val openXml = "application/vnd.openxmlformats-officedocument"
    val openDocument = "application/vnd.oasis.opendocument"
    add(DocKind.WORD, "docx" to "$openXml.wordprocessingml.document", "doc" to "application/msword",
        "docm" to "application/vnd.ms-word.document.macroEnabled.12", "odt" to "$openDocument.text", "rtf" to "application/rtf")
    add(DocKind.EXCEL, "xlsx" to "$openXml.spreadsheetml.sheet", "xls" to "application/vnd.ms-excel",
        "xlsm" to "application/vnd.ms-excel.sheet.macroEnabled.12", "ods" to "$openDocument.spreadsheet",
        "csv" to "text/csv", "tsv" to "text/tab-separated-values")
    add(DocKind.POWERPOINT, "pptx" to "$openXml.presentationml.presentation", "ppt" to "application/vnd.ms-powerpoint",
        "ppsx" to "$openXml.presentationml.slideshow", "pptm" to "application/vnd.ms-powerpoint.presentation.macroEnabled.12",
        "odp" to "$openDocument.presentation")
    add(DocKind.PDF, "pdf" to "application/pdf")
    add(DocKind.TEXT, "txt" to "text/plain", "md" to "text/markdown", "log" to "text/plain")
    add(DocKind.IMAGE, "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png", "webp" to "image/webp",
        "gif" to "image/gif", "bmp" to "image/bmp", "heic" to "image/heic")
}

private val extraMimes = mapOf("text/rtf" to "rtf", "text/comma-separated-values" to "csv")

fun extensionOf(name: String) = name.substringAfterLast('.', "").lowercase()

fun extensionForMime(mime: String?): String? =
    extraMimes[mime] ?: types.entries.firstOrNull { it.value.second.equals(mime, ignoreCase = true) }?.key

/** The extension decides; the MIME type only when the name does not tell. */
fun kindOf(name: String, mime: String? = null): DocKind =
    types[extensionOf(name)]?.first ?: types[extensionForMime(mime)]?.first
        ?: if (mime?.startsWith("image/") == true) DocKind.IMAGE else DocKind.OTHER

fun mimeTypeOf(name: String): String = types[extensionOf(name)]?.second ?: "application/octet-stream"

val supportedMimeTypes: Array<String> = (types.values.map { it.second } + extraMimes.keys).distinct().toTypedArray()
