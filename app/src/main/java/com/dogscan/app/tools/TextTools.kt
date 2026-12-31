package com.dogscan.app.tools

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dogscan.app.R
import com.dogscan.app.scan.export.safeName
import com.dogscan.app.scan.screens.LocalImageDispatcher
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.SegmentedChoice
import com.dogscan.app.ui.ToolAction
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/** Separates the pages in the file that keeps the text while the screen is away. */
private const val PAGE_BREAK = '\u000C'

/** All pages as one plain text, without the empty ones. */
internal fun plainText(pages: List<String>) = pages.filter { it.isNotBlank() }.joinToString("\n\n")

private sealed interface Reading {
    data class Running(val done: Int, val total: Int) : Reading
    data class Done(val pages: List<String>) : Reading
    data object Failed : Reading
}

@Composable
fun ExtractTextScreen(source: ToolSource, work: ToolWork, onBack: () -> Unit) {
    val context = LocalContext.current
    val dispatcher = LocalImageDispatcher.current
    var reading by remember(source) { mutableStateOf<Reading>(Reading.Running(0, source.pages.sizes.size)) }
    LaunchedEffect(source) {
        reading = try {
            val pages = withContext(dispatcher) {
                // Kept in a file: it can be far too long for the saved state of the screen.
                val kept = File(work.folder, "text-${source.id.hashCode()}.pages")
                if (kept.exists()) return@withContext kept.readText().split(PAGE_BREAK)
                val pages = mutableListOf<String>()
                val parts = File(work.folder, "text")
                readPages(source.pdf, source.pages, work.reader, parts, false, { done, total ->
                    reading = Reading.Running(done, total)
                }) { pages += it.text.replace(PAGE_BREAK, ' ') }
                work.folder.mkdirs()
                kept.writeText(pages.joinToString(PAGE_BREAK.toString()))
                pages
            }
            Reading.Done(pages)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Reading.Failed
        } catch (e: OutOfMemoryError) {
            Reading.Failed
        }
    }
    val now = reading
    val text = remember(now) { (now as? Reading.Done)?.let { plainText(it.pages) }.orEmpty() }
    val ready = text.isNotEmpty()
    ToolScaffold(
        stringResource(R.string.tool_extract_text), source.name, onBack, stringResource(R.string.tool_save),
        onAction = {
            work.run {
                val out = File(work.folder, "${safeName(source.name, "DogScan")}.txt")
                work.folder.mkdirs()
                out.writeText(text)
                ToolResult.Document(out)
            }
        },
        actionEnabled = ready,
        tools = {
            ToolAction(R.drawable.ic_copy, stringResource(R.string.convert_copy), {
                copy(context, source.name, text, work)
            }, enabled = ready)
            ToolAction(R.drawable.ic_share, stringResource(R.string.share), { share(context, text, work) }, enabled = ready)
        },
    ) { modifier ->
        when (now) {
            is Reading.Running -> Message(
                modifier, stringResource(R.string.convert_reading, minOf(now.done + 1, now.total), now.total),
            ) {
                LinearProgressIndicator(
                    { now.done.toFloat() / now.total.coerceAtLeast(1) }, Modifier.fillMaxWidth(),
                    color = DogColors.Yellow, trackColor = DogColors.Segment,
                )
            }
            Reading.Failed -> Message(modifier, stringResource(R.string.tool_failed))
            is Reading.Done ->
                if (!ready) Message(modifier, stringResource(R.string.convert_no_text))
                else TextSheet(now.pages, modifier)
        }
    }
}

@Composable
private fun TextSheet(pages: List<String>, modifier: Modifier) = SelectionContainer(modifier.padding(horizontal = 12.dp)) {
    LazyColumn(Modifier.fillMaxSize().background(Color.White), contentPadding = PaddingValues(16.dp)) {
        itemsIndexed(pages) { index, page ->
            Column(Modifier.fillMaxWidth().padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.scan_page_number, index + 1), Modifier.semantics { heading() },
                    color = DogColors.Muted, style = MaterialTheme.typography.labelSmall,
                )
                if (page.isBlank()) {
                    Text(
                        stringResource(R.string.convert_no_text_page), color = DogColors.Muted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    Text(page, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@Composable
private fun Message(modifier: Modifier, text: String, below: @Composable () -> Unit = {}) = Column(
    modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
) {
    Text(text, color = DogColors.Muted, textAlign = TextAlign.Center)
    below()
}

private fun copy(context: Context, name: String, text: String, work: ToolWork) {
    // Android passes the clipboard between apps, which fails for very long texts.
    runCatching { context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(name, text)) }
        // Android 13 and newer show their own confirmation.
        .onSuccess { if (Build.VERSION.SDK_INT < 33) work.say(R.string.convert_copied) }
        .onFailure { work.say(R.string.convert_text_too_long) }
}

private fun share(context: Context, text: String, work: ToolWork) {
    runCatching {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        context.startActivity(Intent.createChooser(send, null))
    }.onFailure { work.say(R.string.convert_text_too_long) }
}

@Composable
fun ToWordScreen(source: ToolSource, work: ToolWork, onBack: () -> Unit) {
    var figures by rememberSaveable { mutableStateOf(true) }
    ToolScaffold(
        stringResource(R.string.tool_to_word), source.name, onBack, stringResource(R.string.convert_action),
        onAction = {
            val withFigures = figures
            work.run { progress ->
                val out = File(work.folder, "${safeName(source.name, "DogScan")}.docx")
                work.folder.mkdirs()
                writeDocx(source.pdf, source.pages, work.reader, work.folder, withFigures, out, progress)
                ToolResult.Document(out)
            }
        },
    ) { modifier ->
        Column(modifier) {
            FirstPages(source, Modifier.weight(1f))
            Panel(stringResource(R.string.convert_word_note)) {
                SegmentedChoice(
                    listOf(stringResource(R.string.convert_text_only), stringResource(R.string.convert_text_pictures)),
                    if (figures) 1 else 0, { figures = it == 1 },
                )
            }
        }
    }
}
