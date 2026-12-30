package com.dogscan.app.data

import android.graphics.Bitmap
import android.net.Uri
import java.io.File
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable

enum class DocKind { WORD, EXCEL, POWERPOINT, PDF, TEXT, IMAGE, OTHER }

/** A document in the Recent list. [uri] stays readable: a persisted content URI, or a file in the app's own folder. */
@Serializable
data class DocItem(
    val id: String,
    val name: String,
    val uri: String,
    val kind: DocKind,
    val sizeBytes: Long,
    val openedAt: Long,
    /** Made by this app's scanner. */
    val scanned: Boolean = false,
)

interface DocumentRepository {
    /** Newest first. */
    val recent: StateFlow<List<DocItem>>

    /** Adds a document or moves it to the top. Copies it into the app's folder when its URI cannot be kept. */
    suspend fun open(uri: Uri, scanned: Boolean = false): DocItem

    fun find(id: String): DocItem?

    /** The document as a real file, copied to the cache when needed. */
    suspend fun localFile(item: DocItem): File

    /** A picture of the first page, or null when there is none yet. */
    suspend fun thumbnail(item: DocItem): File?

    /** Keeps a picture made elsewhere, for example of the first page of a converted Office file. */
    suspend fun saveThumbnail(item: DocItem, picture: Bitmap) {}

    /** Keeps [text] so that the search on the home screen also finds words inside the document. */
    suspend fun indexText(item: DocItem, text: String)

    suspend fun search(query: String): List<DocItem>

    /** Takes it out of Recent. The user's own file is never deleted. */
    suspend fun forget(item: DocItem)
}
