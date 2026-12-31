package com.dogscan.app.tools

import android.content.Context
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.dogscan.app.R
import java.io.File
import java.io.FileOutputStream
import kotlin.concurrent.thread

/** Hands the PDF to Android as it is; the print system picks out the pages the user asked for. */
internal class PdfPrintAdapter(private val pdf: File, private val name: String, private val pages: Int) : PrintDocumentAdapter() {
    override fun onLayout(
        oldAttributes: PrintAttributes?, newAttributes: PrintAttributes?, signal: CancellationSignal?,
        callback: LayoutResultCallback, extras: Bundle?,
    ) {
        if (signal?.isCanceled == true) return callback.onLayoutCancelled()
        val info = PrintDocumentInfo.Builder("$name.pdf").setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .setPageCount(pages).build()
        callback.onLayoutFinished(info, oldAttributes != newAttributes)
    }

    override fun onWrite(
        ranges: Array<out PageRange>?, destination: ParcelFileDescriptor, signal: CancellationSignal?,
        callback: WriteResultCallback,
    ) {
        val main = Handler(Looper.getMainLooper())
        thread {
            val written = runCatching {
                pdf.inputStream().use { input -> FileOutputStream(destination.fileDescriptor).use { input.copyTo(it) } }
            }
            main.post {
                when {
                    signal?.isCanceled == true -> callback.onWriteCancelled()
                    written.isFailure -> callback.onWriteFailed(null)
                    else -> callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                }
            }
        }
    }
}

/** [context] must be the activity. */
private fun print(context: Context, source: ToolSource, work: ToolWork) {
    runCatching {
        val manager = context.getSystemService(PrintManager::class.java)
        manager.print(source.name, PdfPrintAdapter(source.pdf, source.name, source.pages.sizes.size), null)
    }.onFailure { work.say(R.string.convert_print_failed) }
}

@Composable
fun PrintScreen(source: ToolSource, work: ToolWork, onBack: () -> Unit) {
    val context = LocalContext.current
    var opened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!opened) {
            opened = true
            print(context, source, work)
        }
    }
    val count = source.pages.sizes.size
    ToolScaffold(
        stringResource(R.string.tool_print), source.name, onBack, stringResource(R.string.tool_print),
        onAction = { print(context, source, work) },
    ) { modifier ->
        Column(modifier) {
            FirstPages(source, Modifier.weight(1f), limit = 1)
            Panel(pluralStringResource(R.plurals.scan_page_count, count, count))
        }
    }
}
