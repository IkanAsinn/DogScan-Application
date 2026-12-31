package com.dogscan.app.tools

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.dogscan.app.R
import com.dogscan.app.data.decodeImage
import com.dogscan.app.data.open
import com.dogscan.app.scan.screens.LocalImageDispatcher
import com.dogscan.app.scan.session.newId
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogIcon
import com.dogscan.app.ui.ToolAction
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A picture placed on a page: its center and width are parts of the page, its height follows from the picture. */
data class SignMark(val id: String, val path: String, val page: Int, val x: Float, val y: Float, val width: Float)

/** Where the mark is on a page of this size; [aspect] is width by height of its picture. For the preview and the PDF. */
fun signPlace(mark: SignMark, aspect: Float, pageWidth: Float, pageHeight: Float) = Placed(
    mark.x * pageWidth, mark.y * pageHeight, mark.width * pageWidth, mark.width * pageWidth / aspect,
).inside(pageWidth, pageHeight)

fun writeSignatures(source: File, marks: List<SignMark>, out: File, progress: Progress) {
    val aspects = marks.map { it.path }.distinct().associateWith { path ->
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        bounds.outWidth.toFloat() / bounds.outHeight
    }
    stampPdf(source, out, progress, 1f, { checkNotNull(BitmapFactory.decodeFile(it)) }) { page, width, height ->
        marks.filter { it.page == page }.map { PageStamp(it.path, signPlace(it, aspects.getValue(it.path), width, height)) }
    }
}

private val marksSaver = listSaver<List<SignMark>, Any>(
    save = { marks -> marks.flatMap { listOf(it.id, it.path, it.page, it.x, it.y, it.width) } },
    restore = { values ->
        values.chunked(6).map {
            SignMark(it[0] as String, it[1] as String, it[2] as Int, it[3] as Float, it[4] as Float, it[5] as Float)
        }
    },
)

@Composable
fun SignScreen(source: ToolSource, work: ToolWork, onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember { SignatureStore(File(context.filesDir, "signatures")) }
    var saved by remember { mutableStateOf(store.list()) }
    var page by rememberSaveable { mutableIntStateOf(0) }
    var marks by rememberSaveable(stateSaver = marksSaver) { mutableStateOf(listOf<SignMark>()) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var sheet by rememberSaveable { mutableStateOf(false) }
    var drawing by rememberSaveable { mutableStateOf(false) }
    var reading by remember { mutableStateOf(false) }

    // Files of placed marks are gone when the app was closed in the meantime.
    val placed = marks.filter { File(it.path).exists() }
    val dispatcher = LocalImageDispatcher.current
    val paths = (saved.map { it.path } + placed.map { it.path }).distinct()
    val pictures by produceState(emptyMap<String, ImageBitmap>(), paths) {
        value = withContext(dispatcher) {
            paths.mapNotNull { path ->
                (value[path] ?: BitmapFactory.decodeFile(path)?.asImageBitmap())?.let { path to it }
            }.toMap()
        }
    }

    fun place(file: File, width: Float, y: Float) {
        // A new mark does not cover one that is there already.
        var free = y
        while (free > .2f && placed.any { it.page == page && abs(it.y - free) < .08f }) free -= .1f
        val mark = SignMark(newId(), file.path, page, .5f, free, width)
        marks = placed + mark
        selected = mark.id
        sheet = false
    }

    // A placed signature is a copy, so deleting the saved one does not take it from the page.
    fun use(signature: File) {
        val copy = File(work.folder.apply { mkdirs() }, "mark-${signature.name}")
        signature.copyTo(copy, overwrite = true)
        place(copy, .35f, .75f)
    }

    fun keep(signature: Bitmap?) {
        if (signature == null) {
            work.say(R.string.marks_no_ink)
            return
        }
        val file = store.add(signature)
        saved = store.list()
        use(file)
    }

    val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        sheet = false
        reading = true
        scope.launch {
            val signature = withContext(Dispatchers.IO) {
                val copy = File(work.folder.apply { mkdirs() }, "photo-${newId()}")
                try {
                    checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                        copy.outputStream().use { input.copyTo(it) }
                    }
                    decodeImage(copy, 1200)?.let(::signatureFromPhoto)
                } catch (e: Exception) {
                    null
                } catch (e: OutOfMemoryError) {
                    null
                } finally {
                    copy.delete()
                }
            }
            reading = false
            keep(signature)
        }
    }

    val outName = stringResource(R.string.marks_signed_name, source.name)
    ToolScaffold(
        stringResource(R.string.tool_sign), source.name, onBack, stringResource(R.string.marks_done),
        onAction = {
            val chosen = placed
            work.run { progress ->
                val out = File(work.folder.apply { mkdirs() }, "$outName.pdf")
                writeSignatures(source.pdf, chosen, out, progress)
                ToolResult.Document(out)
            }
        },
        actionEnabled = placed.isNotEmpty(),
        tools = {
            ToolAction(R.drawable.ic_sign, stringResource(R.string.marks_signature), { sheet = true })
            ToolAction(R.drawable.ic_calendar, stringResource(R.string.marks_date), {
                val date = textBitmap(DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date()), DogColors.OnPaper.toArgb())
                val file = File(work.folder.apply { mkdirs() }, "date-${newId()}.png")
                file.outputStream().use { date.compress(Bitmap.CompressFormat.PNG, 100, it) }
                place(file, .22f, .85f)
            })
        },
    ) { modifier ->
        Box(modifier, contentAlignment = Alignment.Center) {
            PagePreview(source.pages, page, { page = it; selected = null }, Modifier.fillMaxSize()) { origin, scale, _, _ ->
                val pageWidth = source.pages.sizes[page].width.toFloat()
                val pageHeight = source.pages.sizes[page].height.toFloat()
                placed.filter { it.page == page }.forEach { mark ->
                    val picture = pictures[mark.path] ?: return@forEach
                    val aspect = picture.width.toFloat() / picture.height
                    fun change(edit: (SignMark, Placed) -> SignMark) {
                        marks = marks.map { if (it.id == mark.id) edit(it, signPlace(it, aspect, pageWidth, pageHeight)) else it }
                    }
                    key(mark.id) {
                        MarkOnPage(
                            picture, signPlace(mark, aspect, pageWidth, pageHeight), origin, scale, mark.id == selected,
                            onSelect = { selected = mark.id },
                            onMove = { dx, dy ->
                                change { it, now ->
                                    val moved = now.copy(x = now.x + dx, y = now.y + dy).inside(pageWidth, pageHeight)
                                    it.copy(x = moved.x / pageWidth, y = moved.y / pageHeight)
                                }
                            },
                            // The top left corner stays where it is.
                            onResize = { dx, dy ->
                                change { it, now ->
                                    val left = now.x - now.width / 2
                                    val top = now.y - now.height / 2
                                    val largest = minOf(pageWidth - left, (pageHeight - top) * aspect)
                                    val wanted = now.width + (dx + dy * aspect) / 2
                                    val width = wanted.coerceIn(minOf(pageWidth * .08f, largest), largest)
                                    it.copy(
                                        x = (left + width / 2) / pageWidth, y = (top + width / aspect / 2) / pageHeight,
                                        width = width / pageWidth,
                                    )
                                }
                            },
                            onRemove = { marks = marks.filter { it.id != mark.id } },
                        )
                    }
                }
            }
            if (reading) CircularProgressIndicator(color = DogColors.Ink)
        }
    }

    if (sheet) SignatureSheet(
        saved, { pictures[it.path] }, ::use, { it.delete(); saved = store.list() },
        onDraw = { sheet = false; drawing = true },
        onPhoto = { pick.open(context, PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        onDismiss = { sheet = false },
    )
    if (drawing) SignaturePad(
        onDone = { strokes, base ->
            drawing = false
            keep(signatureFromStrokes(strokes, base))
        },
        onDismiss = { drawing = false },
    )
}

/** A placed picture. It can be dragged; when [selected] it has a corner to remove it and one to resize it. */
@Composable
private fun MarkOnPage(
    picture: ImageBitmap, place: Placed, origin: IntOffset, scale: Float, selected: Boolean,
    onSelect: () -> Unit, onMove: (Float, Float) -> Unit, onResize: (Float, Float) -> Unit, onRemove: () -> Unit,
) = with(LocalDensity.current) {
    val move by rememberUpdatedState(onMove)
    val resize by rememberUpdatedState(onResize)
    val select by rememberUpdatedState(onSelect)
    val width = place.width * scale
    val height = place.height * scale
    // The frame is never too small to take hold of.
    val frameWidth = maxOf(width, 48.dp.toPx())
    val frameHeight = maxOf(height, 40.dp.toPx())
    val left = origin.x + place.x * scale - frameWidth / 2
    val top = origin.y + place.y * scale - frameHeight / 2
    val name = stringResource(R.string.marks_placed)
    Box(
        Modifier.offset { IntOffset(left.roundToInt(), top.roundToInt()) }.size(frameWidth.toDp(), frameHeight.toDp())
            .then(if (selected) Modifier.border(1.dp, DogColors.OnPaper) else Modifier)
            .systemGestureExclusion()
            .pointerInput(Unit) { detectTapGestures { select() } }
            .pointerInput(scale) {
                detectDragGestures(onDragStart = { select() }) { change, amount ->
                    change.consume()
                    move(amount.x / scale, amount.y / scale)
                }
            }
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) { Image(picture, null, Modifier.size(width.toDp(), height.toDp()), contentScale = ContentScale.FillBounds) }
    if (selected) {
        // The handles sit a little outside the corners, so that most of the mark stays free for dragging.
        val half = 22.dp.toPx()
        val out = 8.dp.toPx()
        val remove = stringResource(R.string.marks_remove)
        Handle(
            R.drawable.ic_close, remove,
            Modifier.offset { IntOffset((left - half - out).roundToInt(), (top - half - out).roundToInt()) }
                .clickable(role = Role.Button, onClick = onRemove),
        )
        Handle(
            R.drawable.ic_fit, stringResource(R.string.marks_resize),
            Modifier
                .offset {
                    IntOffset((left + frameWidth - half + out).roundToInt(), (top + frameHeight - half + out).roundToInt())
                }
                .systemGestureExclusion()
                .pointerInput(scale) {
                    detectDragGestures { change, amount ->
                        change.consume()
                        resize(amount.x / scale, amount.y / scale)
                    }
                },
        )
    }
}

@Composable
private fun Handle(icon: Int, label: String, modifier: Modifier) = Box(
    modifier.size(44.dp).semantics { contentDescription = label }, contentAlignment = Alignment.Center,
) {
    Box(Modifier.size(24.dp).background(Color.White, CircleShape).border(1.dp, DogColors.OnPaper, CircleShape), Alignment.Center) {
        DogIcon(icon, size = 14.dp, tint = DogColors.OnPaper)
    }
}
