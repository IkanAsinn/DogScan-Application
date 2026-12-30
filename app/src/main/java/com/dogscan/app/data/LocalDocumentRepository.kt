package com.dogscan.app.data

import android.content.Context
import android.net.Uri
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow

class LocalDocumentRepository(context: Context, scope: CoroutineScope) : DocumentRepository {
    override val recent = MutableStateFlow(emptyList<DocItem>())
    override suspend fun open(uri: Uri, scanned: Boolean): DocItem = TODO()
    override fun find(id: String): DocItem? = TODO()
    override suspend fun localFile(item: DocItem): File = TODO()
    override suspend fun thumbnail(item: DocItem): File? = TODO()
    override suspend fun indexText(item: DocItem, text: String) = TODO()
    override suspend fun search(query: String): List<DocItem> = TODO()
    override suspend fun forget(item: DocItem) = TODO()
}
