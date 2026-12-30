package com.dogscan.app.data

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Hands a copy of the document to another app. A copy, because not every source URI may be passed on. */
suspend fun shareDocument(context: Context, documents: DocumentRepository, item: DocItem) {
    val shared = withContext(Dispatchers.IO) {
        val source = documents.localFile(item)
        val target = File(context.cacheDir, "shared/${item.name.replace('/', '_')}")
        source.copyTo(target, overwrite = true)
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", shared)
    val send = Intent(Intent.ACTION_SEND).setType(mimeTypeOf(item.name)).putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(item.name, uri)
    context.startActivity(Intent.createChooser(send, null))
}
