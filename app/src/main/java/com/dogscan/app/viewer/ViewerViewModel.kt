package com.dogscan.app.viewer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF
import android.util.LruCache
import androidx.annotation.StringRes
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dogscan.app.R
import com.dogscan.app.container
import com.dogscan.app.data.DocItem
import com.dogscan.app.data.DocKind
import com.dogscan.app.data.DocumentRepository
import com.dogscan.app.data.THUMBNAIL_WIDTH
import com.dogscan.app.data.contentHash
import com.dogscan.app.data.createAtomically
import com.dogscan.app.data.extensionOf
import com.dogscan.office.OfficeEngine
import com.dogscan.office.OfficeException
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_TEXT_BYTES = 1 shl 20

/** What the viewer needs from the outside. */
class ViewerDeps(
    val documents: DocumentRepository,
    val office: OfficeEngine,
    val cacheDir: File,
    /** Outlives the screen, for closing documents. */
    val appScope: CoroutineScope,
    val openPdf: suspend (File) -> PageDocument = PdfPageDocument::open,
    val io: CoroutineDispatcher = Dispatchers.IO,
) {
    companion object {
        fun of(context: Context): ViewerDeps {
            PDFBoxResourceLoader.init(context.applicationContext)
            return with(context.container) { ViewerDeps(documents, office, context.applicationContext.cacheDir, scope) }
        }
    }
}

sealed interface Content {
    data object Loading : Content
    data class Password(val wrong: Boolean) : Content
    data class Failed(@param:StringRes val message: Int, val canRetry: Boolean = false) : Content
    class Pages(val document: PageDocument, val layout: PageLayout, val pdf: File?) : Content {
        val viewport = Viewport(layout.width.toFloat(), layout.height.toFloat())
    }
    class Sheets(val state: SheetState) : Content
    /** [rows] are the lines of the file, very long ones cut into pieces. */
    class PlainText(val rows: TextRows, val truncated: Boolean) : Content
}

/** A match: in pages [rects] are on page [page]; in a text file [page] is the row. */
class Hit(val page: Int, val rects: List<RectF>)

data class Search(val query: String = "", val hits: List<Hit> = emptyList(), val current: Int = 0, val running: Boolean = false) {
    val hit get() = hits.getOrNull(current)
}

class ViewerViewModel(documentId: String, private val deps: ViewerDeps) : ViewModel() {
    val item: DocItem? = deps.documents.find(documentId)

    var content by mutableStateOf<Content>(Content.Loading)
        private set
    var outline by mutableStateOf(emptyList<OutlineEntry>())
        private set

    var reading by mutableStateOf(false)
        private set
    var html by mutableStateOf<String?>(null)
        private set
    var htmlFailed by mutableStateOf(false)
        private set

    var notes by mutableStateOf<List<String>?>(null)
        private set
    var slide by mutableIntStateOf(0)
    var playing by mutableStateOf(false)

    var searchOpen by mutableStateOf(false)
        private set
    var search by mutableStateOf(Search())
        private set

    private var password: String? = null
    private var pdfText: PdfText? = null
    private val pageTexts = mutableMapOf<Int, PageText>()
    private var searchJob: Job? = null
    private val protectedDir = File(deps.cacheDir, "protected")

    val currentPage by derivedStateOf {
        val pages = content as? Content.Pages
        val view = pages?.viewport
        if (view == null || !view.ready) 0 else pages.layout.pageAt((view.y + view.height / 2) / view.zoom)
    }

    val tiles = TileCache(viewModelScope, ::renderTile)

    private val slides = object : LruCache<Pair<Int, Int>, ImageBitmap>(32 shl 20) {
        override fun sizeOf(key: Pair<Int, Int>, value: ImageBitmap) = value.width * value.height * 4
    }

    init {
        load()
    }

    private suspend fun renderTile(tile: Tile): Bitmap = when (val shown = content) {
        is Content.Pages -> shown.document.render(tile.key.block, tile.area, tile.width, tile.height)
        is Content.Sheets -> try {
            shown.state.render(tile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The engine has tried to open the workbook again by now. Offer a retry instead of an empty sheet.
            if (content === shown && (e !is OfficeException || e.reason == OfficeException.Reason.CRASHED)) {
                content = Content.Failed(R.string.error_crashed, canRetry = true)
            }
            throw e
        }
        else -> error("Nothing to draw")
    }

    /** A whole slide at [width] pixels, or null when it cannot be drawn. */
    suspend fun slideImage(page: Int, width: Int): ImageBitmap? {
        val document = (content as? Content.Pages)?.document ?: return null
        slides[page to width]?.let { return it }
        return attempt { document.renderPage(page, width).asImageBitmap() }?.also { slides.put(page to width, it) }
    }

    fun load(withPassword: String? = password) {
        password = withPassword
        content = Content.Loading
        tiles.clear()
        viewModelScope.launch {
            content = try {
                open()
            } catch (e: CancellationException) {
                throw e
            } catch (e: OfficeException) {
                when (e.reason) {
                    OfficeException.Reason.PASSWORD_NEEDED -> Content.Password(false)
                    OfficeException.Reason.WRONG_PASSWORD -> Content.Password(true)
                    OfficeException.Reason.DAMAGED -> Content.Failed(R.string.error_damaged)
                    OfficeException.Reason.CRASHED -> Content.Failed(R.string.error_crashed, canRetry = true)
                }
            } catch (e: FileNotFoundException) {
                Content.Failed(R.string.error_missing)
            } catch (e: Exception) {
                Content.Failed(R.string.error_damaged, canRetry = true)
            }
            (content as? Content.Pages)?.let(::afterPages)
        }
    }

    private suspend fun open(): Content {
        val item = item ?: return Content.Failed(R.string.error_missing)
        val file = try {
            deps.documents.localFile(item)
        } catch (e: SecurityException) {
            return Content.Failed(R.string.error_missing)
        }
        return when (item.kind) {
            DocKind.PDF -> openPdfFile(file)
            DocKind.WORD, DocKind.POWERPOINT -> {
                if (item.kind == DocKind.POWERPOINT && extensionOf(item.name).startsWith("p")) {
                    notes = attempt { withContext(deps.io) { readPptxNotes(file) } }?.takeIf { it.isNotEmpty() }
                }
                pages(converted(file, "pdf") { target -> deps.office.convertToPdf(file, target, password) })
            }
            DocKind.EXCEL -> {
                val sheets = deps.office.openSheets(file, password)
                if (password == null) viewModelScope.launch {
                    val words = withContext(deps.io) {
                        if (extensionOf(item.name) in listOf("csv", "tsv")) readStart(file).first else readXlsxText(file)
                    }
                    if (words.isNotBlank()) attempt { deps.documents.indexText(item, words) }
                }
                Content.Sheets(SheetState(sheets))
            }
            DocKind.TEXT -> {
                val (text, truncated) = withContext(deps.io) { readStart(file) }
                attempt { deps.documents.indexText(item, text) }
                Content.PlainText(withContext(deps.io) { TextRows(text) }, truncated)
            }
            DocKind.IMAGE -> {
                val document = ImagePageDocument.open(file)
                Content.Pages(document, PageLayout(document.sizes), null)
            }
            DocKind.OTHER -> Content.Failed(R.string.error_unsupported)
        }
    }

    private fun readStart(file: File): Pair<String, Boolean> = file.inputStream().use { input ->
        val buffer = ByteArray(MAX_TEXT_BYTES)
        var size = 0
        while (size < buffer.size) {
            val read = input.read(buffer, size, buffer.size - size)
            if (read < 0) break
            size += read
        }
        val truncated = file.length() > size
        decodeText(buffer, size, complete = !truncated) to truncated
    }

    private suspend fun openPdfFile(file: File): Content = try {
        pages(file)
    } catch (e: SecurityException) {
        val secret = password
        if (secret == null) Content.Password(false)
        else try {
            pages(decrypt(file, secret))
        } catch (e: InvalidPasswordException) {
            Content.Password(true)
        }
    }

    private suspend fun pages(pdf: File): Content {
        val document = deps.openPdf(pdf)
        if (document.sizes.isEmpty()) return Content.Failed(R.string.error_damaged)
        return Content.Pages(document, PageLayout(document.sizes), pdf)
    }

    /** An unprotected copy in the private cache, deleted when the viewer closes. */
    private suspend fun decrypt(file: File, secret: String): File = withContext(deps.io) {
        File(protectedDir, "${item!!.id}.pdf").createAtomically { part ->
            PDDocument.load(file, secret).use {
                it.isAllSecurityToBeRemoved = true
                it.save(part)
            }
        }
    }

    /**
     * A converted copy, made once per content of the source file, so opening it again is instant.
     * Copies of protected files are not kept.
     */
    private suspend fun converted(source: File, type: String, convert: suspend (File) -> Unit): File {
        val target = withContext(deps.io) {
            if (password != null) File(protectedDir, "${item!!.id}.$type").apply { delete() }
            else File(deps.cacheDir, "converted/${source.contentHash()}.$type")
        }
        if (target.isFile) return target
        target.parentFile?.mkdirs()
        return target.createAtomically {
            convert(it)
            // An empty result must not be cached.
            check(it.length() > 0) { "Nothing was converted" }
        }
    }

    /** Picture, search words and bookmarks, collected once the pages are up. */
    private fun afterPages(pages: Content.Pages) {
        val pdf = pages.pdf ?: return
        val item = item ?: return
        val text = PdfText(pdf).also { pdfText = it }
        viewModelScope.launch { outline = attempt { text.outline() }.orEmpty() }
        if (password != null) return
        viewModelScope.launch {
            attempt { deps.documents.saveThumbnail(item, pages.document.renderPage(0, THUMBNAIL_WIDTH)) }
            // A scan without text keeps what the scanner recognised.
            attempt { text.text() }?.takeIf { it.isNotBlank() }?.let { attempt { deps.documents.indexText(item, it) } }
        }
    }

    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    fun showReading(on: Boolean) {
        reading = on
        closeSearch()
        if (!on || html != null) return
        htmlFailed = false
        viewModelScope.launch {
            val result = attempt {
                val source = deps.documents.localFile(item!!)
                val file = converted(source, "html") { deps.office.convertToHtml(source, it, password) }
                withContext(deps.io) { readingHtml(file.readText()) }
            }
            html = result
            htmlFailed = result == null
        }
    }

    fun openSearch() {
        searchOpen = true
    }

    fun closeSearch() {
        searchOpen = false
        searchJob?.cancel()
        search = Search()
    }

    fun find(query: String) {
        searchJob?.cancel()
        search = Search(query, running = query.isNotBlank() && !reading)
        // The reading view is searched by the web view itself.
        if (query.isBlank() || reading) return
        searchJob = viewModelScope.launch {
            when (val shown = content) {
                is Content.PlainText -> {
                    val hits = withContext(deps.io) { shown.rows.find(query) }.map { Hit(it, emptyList()) }
                    search = Search(query, hits)
                }
                is Content.Pages -> findInPages(shown, query)
                else -> Unit
            }
        }
    }

    private suspend fun findInPages(pages: Content.Pages, query: String) {
        val text = pdfText ?: return
        val from = currentPage
        var jumped = false
        val hits = mutableListOf<Hit>()
        // Starts at the page on screen, so the first result is close by.
        val order = pages.layout.sizes.indices.let { all -> all.drop(from) + all.take(from) }
        for (page in order) {
            val words = pageTexts[page] ?: attempt { text.page(page) }?.also { pageTexts[page] = it } ?: continue
            viewModelScope.coroutineContext.ensureActive()
            val found = withContext(deps.io) { words.find(query) }.map { Hit(page, it) }
            if (found.isEmpty()) continue
            val selected = search.hit
            hits.addAll(found)
            hits.sortBy { it.page }
            search = search.copy(hits = hits.toList(), current = selected?.let(hits::indexOf) ?: hits.indexOf(found.first()))
            if (!jumped) reveal()
            jumped = true
        }
        search = search.copy(running = false)
    }

    fun step(by: Int) {
        if (search.hits.isEmpty()) return
        search = search.copy(current = Math.floorMod(search.current + by, search.hits.size))
        reveal()
    }

    private fun reveal() {
        val hit = search.hit ?: return
        val pages = content as? Content.Pages ?: return
        slide = hit.page
        hit.rects.firstOrNull()?.let { pages.viewport.reveal(pages.layout.place(hit.page, it)) }
    }

    /** Zooms so that the whole current page is on screen. */
    fun fitPage(padding: Float) {
        val pages = content as? Content.Pages ?: return
        val view = pages.viewport
        val page = currentPage
        val size = pages.layout.sizes[page]
        view.zoomTo(minOf((view.width - 2 * padding) / size.width, (view.height - 2 * padding) / size.height))
        view.scrollTo(view.x, pages.layout.top(page) * view.zoom - (view.height - size.height * view.zoom) / 2)
        view.settle()
    }

    fun goToPage(page: Int) {
        val pages = content as? Content.Pages ?: return
        val view = pages.viewport
        view.scrollTo(view.x, pages.layout.top(page) * view.zoom - 12)
    }

    override fun onCleared() {
        val shown = content
        val text = pdfText
        val id = item?.id
        deps.appScope.launch {
            try {
                (shown as? Content.Pages)?.document?.close()
                (shown as? Content.Sheets)?.state?.document?.close()
                text?.close()
            } catch (e: Exception) {
                // Closing is best effort, the files below go either way.
            }
            if (id != null) listOf("pdf", "html").forEach { File(protectedDir, "$id.$it").delete() }
        }
    }
}
