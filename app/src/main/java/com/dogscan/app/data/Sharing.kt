package com.dogscan.app.data

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val SHARE_KEPT_MS = 24 * 60 * 60 * 1000L

/** A folder of its own for each share: the other app may still be reading the one before. Old ones are removed. */
fun newShareFolder(context: Context): File {
    val root = File(context.cacheDir, "shared")
    root.listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > SHARE_KEPT_MS) it.deleteRecursively() }
    return File(root, UUID.randomUUID().toString()).apply { mkdirs() }
}

/** Hands a copy of the document to another app. A copy, because not every source URI may be passed on. */
suspend fun shareDocument(context: Context, documents: DocumentRepository, item: DocItem) {
    val shared = withContext(Dispatchers.IO) {
        val source = documents.localFile(item)
        val target = File(newShareFolder(context), item.name.replace('/', '_'))
        source.copyTo(target)
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", shared)
    val send = Intent(Intent.ACTION_SEND).setType(mimeTypeOf(item.name)).putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(item.name, uri)
    context.startActivity(Intent.createChooser(send, null))
}
