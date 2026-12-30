package com.dogscan.app.data

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

private const val MAX_INDEX_CHARS = 200_000

/**
 * The Recent list, kept as one JSON file. Files the app cannot keep access to are copied into its own folder.
 */
class LocalDocumentRepository(
    private val context: Context,
    // Part of the app's wiring; all work here runs in the caller's coroutine.
    @Suppress("UNUSED_PARAMETER") scope: CoroutineScope,
    private val pdfCover: PdfCover = SystemPdfCover,
) : DocumentRepository {
    private val json = Json { ignoreUnknownKeys = true }
    private val listFile = File(context.filesDir, "library.json")
    private val documentsDir = File(context.filesDir, "documents")
    private val importsDir = File(documentsDir, "imports")
    private val thumbnailDir = File(context.filesDir, "thumbnails")
    private val indexDir = File(context.filesDir, "index")
    private val localDir = File(context.cacheDir, "local")
    private val lock = Mutex()
    private val copying = ConcurrentHashMap<String, Mutex>()

    private val items = MutableStateFlow(load())
    override val recent: StateFlow<List<DocItem>> = items.asStateFlow()

    private fun load(): List<DocItem> = runCatching { json.decodeFromString<List<DocItem>>(listFile.readText()) }
        .getOrDefault(emptyList()).sortedByDescending { it.openedAt }

    override fun find(id: String) = items.value.firstOrNull { it.id == id }

    override suspend fun open(uri: Uri, scanned: Boolean): DocItem = io {
        lock.withLock {
            val known = items.value.firstOrNull { it.uri == uri.toString() }
            val id = known?.id ?: hashOf(uri.toString()).take(20)
            val old = known ?: find(id)
            val own = ownFile(uri)
            val item = if (own != null) {
                if (!own.isFile) throw FileNotFoundException(own.path)
                item(id, old?.name ?: own.name, Uri.fromFile(own), null, own.length(), scanned || old?.scanned == true)
            } else {
                external(id, uri, scanned || old?.scanned == true)
            }
            if (old != null && old.sizeBytes != item.sizeBytes) forgetDerived(id)
            save(listOf(item) + items.value.filterNot { it.id == id })
            item
        }
    }

    private fun item(id: String, name: String, uri: Uri, mime: String?, size: Long, scanned: Boolean) =
        DocItem(id, name, uri.toString(), kindOf(name, mime), size, System.currentTimeMillis(), scanned)

    private fun external(id: String, uri: Uri, scanned: Boolean): DocItem {
        val resolver = context.contentResolver
        val meta = metadata(uri)
        val mime = if (uri.scheme == ContentResolver.SCHEME_CONTENT) resolver.getType(uri) else null
        var name = (meta.name ?: uri.lastPathSegment ?: "document").substringAfterLast('/')
        if (kindOf(name) == DocKind.OTHER) extensionForMime(mime)?.let { name = "$name.$it" }
        if (canKeep(uri)) {
            // Fails now, not later in the viewer, when the file cannot be read.
            resolver.openInputStream(uri)!!.close()
            return item(id, name, uri, mime, meta.size, scanned)
        }
        val copy = File(importsDir, "$id/${safe(name)}")
        copyTo(uri, copy)
        return item(id, name, Uri.fromFile(copy), mime, copy.length(), scanned)
    }

    /** True when the system lets the app read this URI again after a restart. */
    private fun canKeep(uri: Uri): Boolean {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return false
        val resolver = context.contentResolver
        val taken = runCatching { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        if (taken.isSuccess) return true
        // A file inside a folder the user added is covered by the permission for that folder.
        if (!DocumentsContract.isDocumentUri(context, uri) || "tree" !in uri.pathSegments) return false
        val tree = DocumentsContract.getTreeDocumentId(uri)
        return resolver.persistedUriPermissions.any {
            it.uri.authority == uri.authority && "tree" in it.uri.pathSegments && DocumentsContract.getTreeDocumentId(it.uri) == tree
        }
    }

    /** The file behind a URI that already points into the app's documents folder, such as a finished scan. */
    private fun ownFile(uri: Uri): File? {
        val path = when {
            uri.scheme == ContentResolver.SCHEME_FILE -> uri.path?.let(::File)
            uri.authority == "${context.packageName}.files" && uri.pathSegments.firstOrNull() == "documents" ->
                File(documentsDir, uri.pathSegments.drop(1).joinToString("/"))
            else -> null
        } ?: return null
        return path.takeIf { it.canonicalPath.startsWith(documentsDir.canonicalPath + File.separator) }
    }

    private class Metadata(val name: String?, val size: Long, val modified: Long)

    private fun metadata(uri: Uri): Metadata {
        if (uri.scheme == ContentResolver.SCHEME_FILE) {
            val file = File(uri.path.orEmpty())
            return Metadata(file.name, file.length(), file.lastModified())
        }
        return runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                fun column(name: String) = cursor.getColumnIndex(name).takeIf { it >= 0 && !cursor.isNull(it) }
                Metadata(
                    column(OpenableColumns.DISPLAY_NAME)?.let(cursor::getString),
                    column(OpenableColumns.SIZE)?.let(cursor::getLong) ?: 0,
                    column(DocumentsContract.Document.COLUMN_LAST_MODIFIED)?.let(cursor::getLong) ?: 0,
                )
            }
        }.getOrNull() ?: Metadata(null, 0, 0)
    }

    private fun copyTo(uri: Uri, target: File) {
        target.createAtomically { part ->
            val input = context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString())
            input.use { part.outputStream().use { output -> it.copyTo(output) } }
        }
    }

    private fun safe(name: String) = name.replace('/', '_').takeLast(120).ifBlank { "document" }

    override suspend fun localFile(item: DocItem): File = io {
        val uri = Uri.parse(item.uri)
        if (uri.scheme == ContentResolver.SCHEME_FILE) {
            return@io File(uri.path!!).also { if (!it.isFile) throw FileNotFoundException(it.path) }
        }
        val meta = metadata(uri)
        val dir = File(localDir, item.id)
        val target = File(dir, "${meta.size}-${meta.modified}/${safe(item.name)}")
        // The library and the viewer may ask for the same file at once.
        copying.getOrPut(item.id) { Mutex() }.withLock {
            // Without a modification time a changed file cannot be told apart, so it is copied again.
            if (meta.modified == 0L || !target.isFile) {
                // Replaces the old copy in one step, so whoever still reads that one is not disturbed.
                copyTo(uri, target)
                dir.listFiles()?.forEach { if (it != target.parentFile) it.deleteRecursively() }
            }
        }
        target
    }

    private fun thumbnailFile(id: String) = File(thumbnailDir, "$id.png")

    override suspend fun thumbnail(item: DocItem): File? = io {
        val file = thumbnailFile(item.id)
        if (file.isFile) return@io file
        if (item.kind != DocKind.PDF && item.kind != DocKind.IMAGE) return@io null
        runCatching {
            val source = localFile(item)
            val picture = if (item.kind == DocKind.PDF) pdfCover.render(source, THUMBNAIL_WIDTH)
            else decodeImage(source, THUMBNAIL_WIDTH * 2)
            picture?.let { write(file, it) }
        }.getOrNull()
    }

    override suspend fun saveThumbnail(item: DocItem, picture: Bitmap) {
        io { write(thumbnailFile(item.id), picture) }
    }

    private fun write(file: File, picture: Bitmap) = file.createAtomically { part ->
        part.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    override suspend fun indexText(item: DocItem, text: String) {
        io { File(indexDir, "${item.id}.txt").writeAtomically(text.take(MAX_INDEX_CHARS)) }
    }

    override suspend fun search(query: String): List<DocItem> = io {
        val words = query.trim()
        if (words.isEmpty()) return@io items.value
        val (named, others) = items.value.partition { it.name.contains(words, ignoreCase = true) }
        named + others.filter { item ->
            val index = File(indexDir, "${item.id}.txt")
            index.isFile && index.readText().contains(words, ignoreCase = true)
        }
    }

    override suspend fun forget(item: DocItem) = io {
        lock.withLock {
            save(items.value.filterNot { it.id == item.id })
            // Only the copy the app made itself. Scans and the user's own files stay.
            File(importsDir, item.id).deleteRecursively()
            forgetDerived(item.id)
            releasePermission(Uri.parse(item.uri))
        }
    }

    private fun releasePermission(uri: Uri) {
        try {
            context.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: SecurityException) {
            // There was no permission of its own to give back, as for files inside a folder.
        }
    }

    private fun forgetDerived(id: String) {
        thumbnailFile(id).delete()
        File(indexDir, "$id.txt").delete()
        File(localDir, id).deleteRecursively()
    }

    private fun save(list: List<DocItem>) {
        listFile.writeAtomically(json.encodeToString(list))
        items.value = list
    }

    private suspend fun <T> io(block: suspend CoroutineScope.() -> T): T =
        withContext(Dispatchers.IO, block)
}
