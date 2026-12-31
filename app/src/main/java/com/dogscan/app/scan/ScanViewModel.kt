package com.dogscan.app.scan

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dogscan.app.R
import com.dogscan.app.data.DocItem
import com.dogscan.app.data.DocumentRepository
import com.dogscan.app.data.Settings
import com.dogscan.app.scan.camera.AutoCapture
import com.dogscan.app.scan.camera.Flash
import com.dogscan.app.scan.export.ExportOptions
import com.dogscan.app.scan.export.Exporter
import com.dogscan.app.scan.export.safeName
import com.dogscan.app.scan.imaging.Imaging
import com.dogscan.app.scan.imaging.PageRenderer
import com.dogscan.app.scan.imaging.importPhoto
import com.dogscan.app.scan.session.Half
import com.dogscan.app.scan.session.Page
import com.dogscan.app.scan.session.ScanMode
import com.dogscan.app.scan.session.ScanSession
import com.dogscan.app.scan.session.SessionStore
import com.dogscan.app.scan.session.Shot
import com.dogscan.app.scan.session.newId
import com.dogscan.scan.Look
import java.io.File
import java.io.InputStream
import java.time.LocalDate
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

private const val THUMBNAIL_SIDE = 240

/** All heavy picture work of the app goes through this one thread, one job after another. */
private val scanWorker = Dispatchers.IO.limitedParallelism(1)

/** Where the flow goes next; the screens carry it out. */
sealed interface Step {
    data class Crop(val pageId: String, val shot: Int = 0, val fresh: Boolean = false) : Step
    data object Pages : Step
    data class Share(val intent: Intent) : Step
    data class Finish(val saved: DocItem?) : Step
}

/** [usable] is off when not even the first photo could be taken in. */
data class TwoShots(
    val off: File, val on: File, val merged: File? = null, val failed: Boolean = false, val usable: Boolean = true,
)

class ScanViewModel(
    private val state: SavedStateHandle,
    private val store: SessionStore,
    private val imaging: Imaging,
    private val exporter: Exporter,
    private val documents: DocumentRepository,
    private val settings: Settings,
    private val worker: CoroutineDispatcher = scanWorker,
) : ViewModel() {
    /** For the live outline; it blocks, so only call it from a background thread. */
    val liveImaging get() = imaging

    private val restored: String? = state["session"]
    private val current = MutableStateFlow(
        restored?.let { store.load(it) ?: ScanSession(it) } ?: ScanSession(newId()),
    )
    val session = current.asStateFlow()

    /** A scan left over from earlier, to continue or discard. */
    var unfinished by mutableStateOf(if (restored == null) store.unfinished() else null)
        private set

    private var renderer = renderer()
    val autoCapture = AutoCapture()

    var step by mutableStateOf<Step?>(null)
        private set
    var message by mutableStateOf<Int?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    /** Pages done and pages in all, during an export. */
    var progress by mutableStateOf<Pair<Int, Int>?>(null)
        private set
    var twoShots by mutableStateOf<TwoShots?>(null)
        private set

    var mode by saved("mode", ScanMode.SINGLE.name)
    var autoOn by saved("auto", settings.autoCapture)
    var flashName by saved("flash", Flash.OFF.name)

    /** Opens the gallery first; turned off once that is done. */
    var startWithImport by saved("import", false)

    /** The front of an ID card waiting for its back. */
    var frontPhoto by saved<String?>("front", null)
        private set

    private var optionsJson by saved<String?>("export", null)
    var options: ExportOptions
        get() = optionsJson?.let { Json.decodeFromString(ExportOptions.serializer(), it) }
            ?: ExportOptions(name = "Scan ${LocalDate.now()}")
        set(value) {
            optionsJson = Json.encodeToString(ExportOptions.serializer(), value)
        }

    private var removed: Pair<Int, Page>? = null

    /** Photos on their way into the scan. */
    private val imports = mutableSetOf<Job>()

    /** True when leaving would lose something, also when it is not a page yet. */
    val hasWork get() = current.value.pages.isNotEmpty() || imports.isNotEmpty() || frontPhoto != null

    init {
        state["session"] = current.value.id
    }

    private fun renderer() = PageRenderer(imaging, store.folder(current.value.id))

    fun stepDone() {
        step = null
    }

    fun messageShown() {
        message = null
    }

    fun continueUnfinished() {
        current.value = unfinished ?: return
        state["session"] = current.value.id
        renderer = renderer()
        unfinished = null
        step = Step.Pages
    }

    fun discardUnfinished() {
        unfinished?.let { store.delete(it.id) }
        unfinished = null
    }

    fun discard() {
        // A photo that arrives later must not bring the scan back.
        imports.toList().forEach { it.cancel() }
        frontPhoto = null
        store.delete(current.value.id)
        current.value = ScanSession(current.value.id)
    }

    /** Leaves the scan on the phone, to be continued later. */
    fun keepForLater() = viewModelScope.launch {
        busy = true
        imports.toList().joinAll()
        // Only pages are kept, so the front of a card without its back becomes one.
        frontPhoto?.let { front -> change { it.add(Page(newId(), listOf(Shot(front)), look = colorOr())) } }
        frontPhoto = null
        busy = false
        step = Step.Finish(null)
    }

    private fun change(edit: (ScanSession) -> ScanSession) {
        current.value = edit(current.value)
        store.save(current.value)
    }

    fun page(id: String) = current.value.pages.find { it.id == id }

    fun photo(shot: Shot) = renderer.photo(shot)

    /** A new file in the scan's folder for the camera to write to. */
    fun captureFile() = File(store.folder(current.value.id), "capture_${newId()}.jpg")

    /** Runs a heavy job, and reports failure instead of crashing. */
    private suspend fun <T> work(job: () -> T): T? = try {
        withContext(worker) { job() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        report(R.string.scan_failed)
    } catch (e: OutOfMemoryError) {
        report(R.string.scan_no_memory)
    }

    private fun report(@StringRes text: Int): Nothing? {
        message = text
        return null
    }

    private fun import(open: () -> InputStream): String {
        val photo = File(store.folder(current.value.id), "p_${newId()}.jpg")
        importPhoto(open, photo)
        return photo.name
    }

    private fun takeIn(block: suspend CoroutineScope.() -> Unit): Job {
        val job = viewModelScope.launch(start = CoroutineStart.LAZY, block = block)
        imports += job
        job.invokeOnCompletion { imports -= job }
        job.start()
        return job
    }

    fun captured(raw: File, taken: ScanMode) = takeIn {
        // Batch and book keep the camera free; their pictures are taken in behind it.
        val waits = taken == ScanMode.SINGLE || taken == ScanMode.ID_CARD
        if (waits) busy = true
        val photo = work { import { raw.inputStream() }.also { raw.delete() } }
        if (waits) busy = false
        if (photo == null) return@takeIn
        when (taken) {
            ScanMode.SINGLE -> add(listOf(newPage(photo, taken)), crop = true)
            ScanMode.BATCH, ScanMode.SLIDES, ScanMode.WHITEBOARD -> add(listOf(newPage(photo, taken)))
            ScanMode.BOOK -> add(bookPages(photo))
            ScanMode.ID_CARD -> {
                val front = frontPhoto
                if (front == null) frontPhoto = photo
                else {
                    frontPhoto = null
                    add(listOf(idCardPage(front, photo)), crop = true)
                }
            }
        }
    }

    fun import(sources: List<() -> InputStream>, taken: ScanMode) = takeIn {
        busy = true
        val photos = sources.mapNotNull { open -> work { import(open) } }
        busy = false
        val pages = when (taken) {
            ScanMode.BOOK -> photos.flatMap(::bookPages)
            ScanMode.ID_CARD -> {
                val all = listOfNotNull(frontPhoto) + photos
                frontPhoto = all.lastOrNull().takeIf { all.size % 2 == 1 }
                all.chunked(2).filter { it.size == 2 }.map { idCardPage(it[0], it[1]) }
            }
            else -> photos.map { newPage(it, taken) }
        }
        if (pages.isEmpty()) return@takeIn
        add(pages)
        step = if (pages.size == 1) Step.Crop(pages.first().id, fresh = true) else Step.Pages
    }

    private fun bookPages(photo: String) = Half.entries.map { Page(newId(), listOf(Shot(photo)), half = it, look = settings.look) }

    private fun newPage(photo: String, taken: ScanMode) = when (taken) {
        ScanMode.SLIDES -> Page(newId(), listOf(Shot(photo, flat = true)), look = colorOr())
        ScanMode.WHITEBOARD -> Page(newId(), listOf(Shot(photo, flat = true)), look = settings.look)
        else -> Page(newId(), listOf(Shot(photo)), look = settings.look)
    }

    /** Cards and slides keep their colors, unless the user wants no filter at all. */
    private fun colorOr() = if (settings.look == Look.NONE) Look.NONE else Look.COLOR

    private fun idCardPage(front: String, back: String) = Page(newId(), listOf(Shot(front), Shot(back)), look = colorOr())

    /** Adds pages and processes them in the background. */
    private fun add(pages: List<Page>, crop: Boolean = false) {
        change { it.add(*pages.toTypedArray()) }
        if (crop) step = Step.Crop(pages.first().id, fresh = true)
        viewModelScope.launch { pages.forEach { preview(it.id) } }
    }

    /** Looks for the paper in the shots that have no corners yet and remembers them. */
    suspend fun prepare(pageId: String): Page? {
        val page = page(pageId) ?: return null
        if (page.shots.all { it.corners != null }) return page
        val located = work { page.shots.map(renderer::locate) } ?: return null
        located.forEach { shot -> keepShot(shot, onlyNew = true) }
        return page(pageId)
    }

    suspend fun preview(pageId: String): File? {
        val page = prepare(pageId) ?: return null
        return work { renderer.render(page) }
    }

    suspend fun plain(page: Page): File? = work { renderer.plain(page) }

    /** The page with another look, small, to choose from. */
    suspend fun thumbnail(page: Page, look: Look): File? = work { renderer.render(page.copy(look = look), THUMBNAIL_SIDE) }

    /** Book halves share their photo, so corners are the same for both. */
    private fun keepShot(shot: Shot, onlyNew: Boolean) = change { session ->
        session.copy(pages = session.pages.map { page ->
            page.copy(shots = page.shots.map { if (it.photo == shot.photo && (!onlyNew || it.corners == null)) shot else it })
        })
    }

    fun setShot(shot: Shot) = keepShot(shot, onlyNew = false)

    fun findAgain(pageId: String, index: Int) = viewModelScope.launch {
        val shot = page(pageId)?.shots?.getOrNull(index) ?: return@launch
        work { renderer.locate(shot.copy(corners = null)) }?.let(::setShot)
    }

    fun rotate(pageId: String) {
        val photos = page(pageId)?.shots?.map { it.photo } ?: return
        change { session ->
            session.copy(pages = session.pages.map {
                if (it.shots.map(Shot::photo) == photos) it.copy(rotation = (it.rotation + 90) % 360) else it
            })
        }
    }

    fun setLook(pageId: String, look: Look, strength: Float, keepInk: Boolean, allPages: Boolean = false) = change { session ->
        session.copy(pages = session.pages.map {
            if (allPages || it.id == pageId) it.copy(look = look, strength = strength, keepInk = keepInk) else it
        })
    }

    fun move(from: Int, to: Int) = change { it.move(from, to) }

    fun delete(pageId: String) {
        val index = current.value.pages.indexOfFirst { it.id == pageId }
        if (index < 0) return
        removed = index to current.value.pages[index]
        change { it.remove(pageId) }
    }

    fun undoDelete() {
        val (index, page) = removed ?: return
        removed = null
        change { it.insert(index, page) }
    }

    fun takeTwoShots(off: File, on: File) = viewModelScope.launch {
        twoShots = TwoShots(off, on)
        busy = true
        val photos = work {
            val folder = store.folder(current.value.id)
            val first = File(folder, import { off.inputStream() })
            val second = File(folder, import { on.inputStream() })
            off.delete()
            on.delete()
            first to second
        }
        if (photos == null) {
            twoShots = TwoShots(off, on, failed = true, usable = false)
        } else {
            val (first, second) = photos
            val merged = File(store.folder(current.value.id), "p_${newId()}.jpg")
            val joined = work { imaging.merge(first, second, merged) } == true
            twoShots = TwoShots(first, second, merged.takeIf { joined }, failed = !joined)
        }
        busy = false
    }

    /** Takes the merged picture, or the first photo when merging failed. */
    fun useTwoShots() {
        val shots = twoShots ?: return
        twoShots = null
        add(listOf(newPage((shots.merged ?: shots.off).name, ScanMode.SINGLE)), crop = true)
    }

    fun dropTwoShots() {
        twoShots = null
    }

    private fun rendered(pages: List<Page>) = pages.asSequence().mapIndexed { index, page ->
        progress = index + 1 to pages.size
        renderer.render(page, Int.MAX_VALUE)
    }

    /** Saves to the place the user chose ([target]), or to the gallery for images. */
    fun save(target: Uri?) = export { options, pages ->
        if (options.format == ExportOptions.Format.IMAGES) {
            exporter.saveToGallery(options, rendered(pages), pages.size)
            Saved(null, "")
        } else {
            val (file, text) = exporter.document(options, rendered(pages), pages.size, exporter.saveFolder())
            exporter.copyTo(file, checkNotNull(target))
            file.delete()
            Saved(target.takeIf { options.format == ExportOptions.Format.PDF }, text)
        }
    }

    fun share() = export { options, pages ->
        val intent = if (options.format == ExportOptions.Format.IMAGES) {
            exporter.shareIntent(exporter.shareImages(options, rendered(pages), pages.size, exporter.shareFolder()), options.imageType.mime)
        } else {
            exporter.shareIntent(listOf(exporter.document(options, rendered(pages), pages.size, exporter.shareFolder()).first), options.format.mime)
        }
        Saved(null, "", intent)
    }

    private class Saved(val pdf: Uri?, val text: String, val share: Intent? = null)

    private fun export(job: (ExportOptions, List<Page>) -> Saved) = viewModelScope.launch {
        if (busy) return@launch
        busy = true
        imports.toList().joinAll()
        val chosen = options.let { it.copy(name = safeName(it.name, "Scan ${LocalDate.now()}")) }
        current.value.pages.forEach { prepare(it.id) }
        val pages = current.value.pages
        val saved = work { job(chosen, pages) }
        progress = null
        if (saved != null) {
            if (saved.share != null) {
                step = Step.Share(saved.share)
            } else {
                val item = saved.pdf?.let { addToRecent(it, saved.text) }
                discard()
                message = R.string.scan_saved
                step = Step.Finish(item)
            }
        }
        busy = false
    }

    // The file is already saved at this point, so a failure here only leaves it out of the Recent list.
    private suspend fun addToRecent(uri: Uri, text: String): DocItem? = runCatching {
        documents.open(uri, scanned = true).also { item ->
            if (text.isNotBlank()) runCatching { documents.indexText(item, text) }
        }
    }.getOrNull()

    private fun <T> saved(key: String, initial: T) = object {
        private val box = mutableStateOf(if (state.contains(key)) state.get<T>(key) as T else initial)
        operator fun getValue(owner: Any?, property: kotlin.reflect.KProperty<*>): T = box.value
        operator fun setValue(owner: Any?, property: kotlin.reflect.KProperty<*>, value: T) {
            box.value = value
            state[key] = value
        }
    }

    companion object {
        fun sessions(context: Context) = SessionStore(File(context.filesDir, "scans"))
    }
}
