package com.dogscan.app.tools

import android.content.Intent
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dogscan.app.R
import com.dogscan.app.data.DocItem
import com.dogscan.app.data.DocumentRepository
import com.dogscan.app.data.mimeTypeOf
import com.dogscan.app.scan.export.Exporter
import com.dogscan.app.scan.export.TextReader
import com.dogscan.app.scan.export.safeName
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One tool at work: the files it was given, its job and its result. [folder] belongs to it alone. */
class ToolViewModel(
    val tool: Tool,
    private val documentId: String?,
    private val documents: DocumentRepository,
    private val inputs: Inputs,
    private val exporter: Exporter,
    override val folder: File,
    override val reader: TextReader,
    /** Outlives the screen, for closing files. */
    private val appScope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel(), ToolWork {
    var sources by mutableStateOf(emptyList<ToolSource>())
        private set

    /** The file being opened needs a password; true when the last one was wrong. */
    var askPassword by mutableStateOf<Boolean?>(null)
        private set
    var opening by mutableStateOf(false)
        private set
    override var busy by mutableStateOf(false)
        private set
    var progress by mutableStateOf<Pair<Int, Int>?>(null)
        private set
    var result by mutableStateOf<ToolResult?>(null)
        private set
    var name by mutableStateOf("")
    var message by mutableStateOf<Int?>(null)

    /** An intent to start, for sharing. */
    var share by mutableStateOf<Intent?>(null)

    /** Set when the result is saved. Holds the document to show, or null for pictures. */
    var saved by mutableStateOf<Saved?>(null)

    class Saved(val item: DocItem?)

    private val waiting = ArrayDeque<GivenFile>()

    init {
        folder.mkdirs()
        val item = documentId?.let(documents::find)
        if (item != null) {
            open { listOf(inputs.copy(item)) }
        }
    }

    fun add(uris: List<Uri>) = open { uris.map { inputs.copy(it) } }

    private fun open(copy: suspend () -> List<GivenFile>) {
        opening = true
        viewModelScope.launch {
            attempt(R.string.cannot_open) { waiting += copy() }
            openNext(null)
        }
    }

    fun password(text: String) {
        askPassword = null
        opening = true
        viewModelScope.launch { openNext(text) }
    }

    /** Leaves out the file whose password is not known. */
    fun skipLocked() {
        askPassword = null
        waiting.removeFirstOrNull()
        opening = true
        viewModelScope.launch { openNext(null) }
    }

    private suspend fun openNext(password: String?) {
        var secret = password
        while (waiting.isNotEmpty()) {
            try {
                sources = sources + inputs.open(waiting.first(), secret)
            } catch (e: PasswordNeeded) {
                askPassword = e.wrong
                opening = false
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: ToolException) {
                message = e.text
            } catch (e: Exception) {
                message = R.string.cannot_open
            } catch (e: OutOfMemoryError) {
                message = R.string.scan_no_memory
            }
            waiting.removeFirst()
            secret = null
        }
        opening = false
    }

    fun move(from: Int, to: Int) {
        if (from in sources.indices && to in sources.indices) {
            sources = sources.toMutableList().apply { add(to, removeAt(from)) }
        }
    }

    fun remove(source: ToolSource) {
        sources = sources - source
        appScope.launch { runCatching { source.pages.close() } }
    }

    override fun say(@StringRes text: Int) {
        message = text
    }

    override fun run(job: suspend (Progress) -> ToolResult?) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            val made = attempt(R.string.tool_failed) {
                withContext(io) { job { done, total -> progress = done to total } }
            }
            if (made != null) {
                name = when (made) {
                    is ToolResult.Document -> made.file.nameWithoutExtension
                    is ToolResult.Pictures -> sources.firstOrNull()?.name ?: made.files.first().nameWithoutExtension
                }
                result = made
            }
            finish()
        }
    }

    private fun finish() {
        busy = false
        progress = null
    }

    fun dropResult() {
        result = null
    }

    private val chosenName get() = safeName(name, "DogScan")

    /** The chosen name with the number the tool gave the picture, for example that of the page. */
    private fun pictureName(made: ToolResult.Pictures, file: File) =
        if (made.files.size == 1) "$chosenName.${made.type.extension}"
        else "$chosenName ${file.nameWithoutExtension.takeLastWhile { it.isDigit() }}.${made.type.extension}"

    /** Copies the result to [target], or adds pictures to the gallery. */
    fun save(target: Uri?) = finishing {
        when (val made = result) {
            is ToolResult.Document -> {
                withContext(io) { exporter.copyTo(made.file, checkNotNull(target)) }
                // The file is saved at this point, a failure here only leaves it out of the Recent list.
                saved = Saved(runCatching { documents.open(target!!) }.getOrNull())
            }
            is ToolResult.Pictures -> {
                withContext(io) { exporter.saveToGallery(made.type, made.files.asSequence()) { _, file -> pictureName(made, file) } }
                saved = Saved(null)
            }
            null -> Unit
        }
    }

    fun shareResult() = finishing {
        val made = result ?: return@finishing
        share = withContext(io) {
            val folder = exporter.shareFolder()
            when (made) {
                is ToolResult.Document -> {
                    val copy = made.file.copyTo(File(folder, "$chosenName.${made.file.extension}"))
                    exporter.shareIntent(listOf(copy), mimeTypeOf(copy.name))
                }
                is ToolResult.Pictures -> exporter.shareIntent(
                    made.files.map { file -> file.copyTo(File(folder, pictureName(made, file))) },
                    made.type.mime,
                )
            }
        }
    }

    private fun finishing(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            attempt(R.string.tool_failed) { block() }
            finish()
        }
    }

    private suspend fun <T> attempt(@StringRes text: Int, block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: ToolException) {
        message = e.text
        null
    } catch (e: FileNotFoundException) {
        message = R.string.error_missing
        null
    } catch (e: Exception) {
        message = text
        null
    } catch (e: OutOfMemoryError) {
        message = R.string.scan_no_memory
        null
    }

    override fun onCleared() {
        val open = sources
        appScope.launch {
            open.forEach { runCatching { it.pages.close() } }
            withContext(io) { folder.deleteRecursively() }
        }
    }
}
