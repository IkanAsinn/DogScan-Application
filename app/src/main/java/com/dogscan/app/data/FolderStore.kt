package com.dogscan.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A folder the user added. [uri] is the tree URI with a persisted read permission. */
@Serializable
data class Folder(val uri: String, val name: String)

data class FolderEntry(val uri: Uri, val documentId: String, val name: String, val isFolder: Boolean, val kind: DocKind, val sizeBytes: Long)

class FolderStore(private val context: Context) {
    private val file = File(context.filesDir, "folders.json")
    private val list = MutableStateFlow(
        runCatching { Json.decodeFromString<List<Folder>>(file.readText()) }.getOrDefault(emptyList()),
    )
    val folders = list.asStateFlow()

    fun add(tree: Uri) {
        context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val name = runCatching {
            context.contentResolver.query(root, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull() ?: tree.lastPathSegment.orEmpty().substringAfterLast(':')
        save(list.value.filterNot { it.uri == tree.toString() } + Folder(tree.toString(), name))
    }

    fun remove(folder: Folder) {
        // The permission stays: recent documents from this folder still need it.
        save(list.value - folder)
    }

    private fun save(folders: List<Folder>) {
        file.writeAtomically(Json.encodeToString(folders))
        list.value = folders
    }

    /** Subfolders and supported files of one folder, or null when it can no longer be read. */
    suspend fun children(tree: Uri, documentId: String): List<FolderEntry>? = withContext(Dispatchers.IO) {
        runCatching {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, documentId)
            val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE)
            context.contentResolver.query(children, columns, null, null, null)!!.use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        val name = cursor.getString(1) ?: continue
                        val mime = cursor.getString(2)
                        val isFolder = mime == Document.MIME_TYPE_DIR
                        val kind = if (isFolder) DocKind.OTHER else kindOf(name, mime)
                        if (name.startsWith('.') || !isFolder && kind == DocKind.OTHER) continue
                        add(FolderEntry(DocumentsContract.buildDocumentUriUsingTree(tree, id), id, name, isFolder, kind, cursor.getLong(3)))
                    }
                }.sortedWith(compareByDescending<FolderEntry> { it.isFolder }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            }
        }.getOrNull()
    }
}
