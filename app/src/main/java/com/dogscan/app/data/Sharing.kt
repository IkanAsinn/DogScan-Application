package com.dogscan.app.data

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.core.content.FileProvider
import com.dogscan.app.R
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

/** Starts a picker of the phone. A few phones have none; the user is told then. */
fun <T> ActivityResultLauncher<T>.open(context: Context, input: T) = try {
    launch(input)
} catch (e: ActivityNotFoundException) {
    Toast.makeText(context, R.string.no_picker, Toast.LENGTH_LONG).show()
}
