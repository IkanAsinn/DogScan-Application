package com.dogscan.app.tools

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dogscan.app.R
import com.dogscan.app.scan.export.ImageType
import com.dogscan.app.scan.imaging.decodeSampled
import com.dogscan.app.scan.imaging.saveJpeg
import com.dogscan.app.scan.imaging.sizeOf
import com.dogscan.app.scan.imaging.turned
import com.dogscan.app.scan.screens.LocalImageDispatcher
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.FilterButton
import com.dogscan.app.ui.SegmentedChoice
import com.dogscan.app.ui.ToolAction
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.withContext

const val PRINT_DPI = 300
private const val MAX_ZOOM = 8f

private fun dots(mm: Float) = (mm / 25.4f * PRINT_DPI).roundToInt()

/** [label] is the name people ask for at the counter, so it is not translated. */
enum class PhotoSize(val label: String, val widthMm: Float, val heightMm: Float) {
    CM_2X3("2×3 cm", 20f, 30f), CM_3X4("3×4 cm", 30f, 40f), CM_4X6("4×6 cm", 40f, 60f),
    PASSPORT("35×45 mm passport", 35f, 45f), INCH_2X2("2×2 inch", 50.8f, 50.8f);

    val ratio get() = widthMm / heightMm
    val width get() = dots(widthMm)
    val height get() = dots(heightMm)
    val fileName get() = label.replace('×', 'x').substringBefore(" passport")
}

enum class Paper(val label: String, val widthMm: Float, val heightMm: Float) { R4("4R", 102f, 152f), A4("A4", 210f, 297f) }

/** Where the frame sits on the turned photo: its middle in 0 to 1, how far it is zoomed in, and the straightening in degrees. */
data class Crop(val x: Float = .5f, val y: Float = .5f, val zoom: Float = 1f, val turns: Int = 0, val straighten: Float = 0f)

/** The frame in pixels of the turned photo. */
data class Cut(val x: Float, val y: Float, val width: Float, val height: Float)

/** The frame of [crop] on a turned photo, kept inside it so no empty corner can show. [ratio] is width by height. */
fun cut(imageWidth: Int, imageHeight: Int, ratio: Float, crop: Crop): Cut {
    val angle = abs(crop.straighten) * PI.toFloat() / 180
    val cos = cos(angle)
    val sin = sin(angle)
    val width = minOf(imageWidth / (cos + sin / ratio), imageHeight / (sin + cos / ratio)) / crop.zoom.coerceIn(1f, MAX_ZOOM)
    val height = width / ratio
    // The tilted frame needs this much room around its middle.
    val halfAcross = (width * cos + height * sin) / 2
    val halfDown = (width * sin + height * cos) / 2
    return Cut(
        (crop.x * imageWidth).coerceIn(halfAcross, maxOf(halfAcross, imageWidth - halfAcross)),
        (crop.y * imageHeight).coerceIn(halfDown, maxOf(halfDown, imageHeight - halfDown)),
        width, height,
    )
}

/** [crop] after the finger moved the photo by [dx], [dy] and pinched it by [zoom], in a frame [viewWidth] wide. */
fun moved(crop: Crop, imageWidth: Int, imageHeight: Int, ratio: Float, viewWidth: Float, dx: Float, dy: Float, zoom: Float): Crop {
    val zoomed = crop.copy(zoom = (crop.zoom * zoom).coerceIn(1f, MAX_ZOOM))
    val now = cut(imageWidth, imageHeight, ratio, zoomed)
    val angle = -crop.straighten * PI.toFloat() / 180
    val scale = now.width / viewWidth
    val x = now.x - (dx * cos(angle) - dy * sin(angle)) * scale
    val y = now.y - (dx * sin(angle) + dy * cos(angle)) * scale
    // Stored inside the limits, or a drag past the edge would have to be dragged back first.
    val kept = cut(imageWidth, imageHeight, ratio, zoomed.copy(x = x / imageWidth, y = y / imageHeight))
    return zoomed.copy(x = kept.x / imageWidth, y = kept.y / imageHeight)
}

/** Draws the [frame] of [photo] into [width] by [height]; the preview and the result both come from here. */
fun drawCrop(canvas: Canvas, photo: Bitmap, frame: Cut, straighten: Float, width: Float, height: Float) {
    val matrix = Matrix().apply {
        postTranslate(-frame.x, -frame.y)
        postRotate(straighten)
        postScale(width / frame.width, height / frame.height)
        postTranslate(width / 2, height / 2)
    }
    canvas.save()
    canvas.clipRect(0f, 0f, width, height)
    canvas.drawBitmap(photo, matrix, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    canvas.restore()
}

/**
 * The photo at the size [size]: at least 300 dpi, more when [photo] has the pixels for it, up to 600.
 * [photo] is an upright file.
 */
fun cropPhoto(photo: File, size: PhotoSize, crop: Crop): Bitmap {
    val (storedWidth, storedHeight) = sizeOf(photo)
    val sideways = crop.turns % 2 != 0
    val whole = cut(if (sideways) storedHeight else storedWidth, if (sideways) storedWidth else storedHeight, size.ratio, crop)
    // Halving while decoding keeps memory low and smooths better than one big step down.
    var sample = 1
    while (whole.width / (sample * 2) >= size.width * 2) sample *= 2
    val decoded = checkNotNull(BitmapFactory.decodeFile(photo.path, BitmapFactory.Options().apply { inSampleSize = sample }))
    val turned = decoded.turned(crop.turns * 90)
    if (turned !== decoded) decoded.recycle()
    val frame = cut(turned.width, turned.height, size.ratio, crop)
    val width = frame.width.roundToInt().coerceIn(size.width, size.width * 2)
    val height = if (width == size.width) size.height else (width / size.ratio).roundToInt()
    val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    out.eraseColor(AndroidColor.WHITE)
    drawCrop(Canvas(out), turned, frame, crop.straighten, width.toFloat(), height.toFloat())
    turned.recycle()
    return out
}

/** Copies of one photo on a sheet of paper, in pixels at 300 dpi. */
data class SheetLayout(val width: Int, val height: Int, val widthMm: Float, val heightMm: Float, val cells: List<Rect>)

private const val SHEET_MARGIN_MM = 5f

/** Room between copies for the cut lines. */
private const val SHEET_GAP_MM = 1f

/** As many copies as fit, the paper upright or on its side. */
fun sheetLayout(paper: Paper, size: PhotoSize): SheetLayout {
    fun layout(widthMm: Float, heightMm: Float): SheetLayout {
        val width = dots(widthMm)
        val height = dots(heightMm)
        val gap = dots(SHEET_GAP_MM)
        fun count(room: Int, side: Int) = (room - 2 * dots(SHEET_MARGIN_MM) + gap) / (side + gap)
        val columns = count(width, size.width)
        val rows = count(height, size.height)
        val left = (width - columns * size.width - (columns - 1) * gap) / 2
        val top = (height - rows * size.height - (rows - 1) * gap) / 2
        val cells = List(columns * rows) {
            val x = left + it % columns * (size.width + gap)
            val y = top + it / columns * (size.height + gap)
            Rect(x, y, x + size.width, y + size.height)
        }
        return SheetLayout(width, height, widthMm, heightMm, cells)
    }
    val upright = layout(paper.widthMm, paper.heightMm)
    val sideways = layout(paper.heightMm, paper.widthMm)
    return if (sideways.cells.size > upright.cells.size) sideways else upright
}

fun drawSheet(photo: Bitmap, layout: SheetLayout): Bitmap {
    val sheet = Bitmap.createBitmap(layout.width, layout.height, Bitmap.Config.ARGB_8888)
    sheet.eraseColor(AndroidColor.WHITE)
    val canvas = Canvas(sheet)
    val line = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = 0xFF8C95A1.toInt()
    }
    val smooth = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    layout.cells.forEach { cell ->
        canvas.drawBitmap(photo, null, cell, smooth)
        // Just outside the photo, so cutting on the line leaves none of it on the print.
        canvas.drawRect(cell.left - 1f, cell.top - 1f, cell.right + 1f, cell.bottom + 1f, line)
    }
    return sheet
}

/** Writes the print size into the header of a JPEG made by Android, which leaves it out. */
fun setJpegDpi(jpeg: File, dpi: Int) = RandomAccessFile(jpeg, "rw").use { file ->
    val head = ByteArray(11)
    if (file.length() < 18) return@use
    file.readFully(head)
    // Start of image, then the JFIF segment.
    if (head[2] != 0xFF.toByte() || head[3] != 0xE0.toByte() || String(head, 6, 4) != "JFIF") return@use
    file.seek(13)
    file.write(1)
    file.writeShort(dpi)
    file.writeShort(dpi)
}

/** One page of exactly the paper's size with the sheet on all of it, so printing at 100 % gives true sizes. */
fun writeSheetPdf(sheetJpeg: File, layout: SheetLayout, out: File) {
    val points = 72 / 25.4f
    PDDocument().use { document ->
        val page = PDPage(PDRectangle(layout.widthMm * points, layout.heightMm * points))
        document.addPage(page)
        val image = sheetJpeg.inputStream().use { JPEGFactory.createFromStream(document, it) }
        PDPageContentStream(document, page).use { it.drawImage(image, 0f, 0f, page.mediaBox.width, page.mediaBox.height) }
        document.save(out)
    }
}

/** The photo on its own, or a sheet of it when [paper] is given, as a JPG or else a PDF. */
fun makeIdPhoto(photo: File, size: PhotoSize, crop: Crop, paper: Paper?, pdf: Boolean, folder: File): File {
    val one = cropPhoto(photo, size, crop)
    if (paper == null) {
        val out = freeFile(folder, "ID photo ${size.fileName}", "jpg")
        one.saveJpeg(out, 95)
        setJpegDpi(out, (one.width * 25.4f / size.widthMm).roundToInt())
        one.recycle()
        return out
    }
    val layout = sheetLayout(paper, size)
    val sheet = drawSheet(one, layout)
    one.recycle()
    val name = "ID photo ${size.fileName} sheet ${paper.label}"
    val jpeg = if (pdf) File(folder.apply { mkdirs() }, "sheet.tmp") else freeFile(folder, name, "jpg")
    sheet.saveJpeg(jpeg, 95)
    sheet.recycle()
    if (!pdf) {
        setJpegDpi(jpeg, PRINT_DPI)
        return jpeg
    }
    return freeFile(folder, name, "pdf").also {
        writeSheetPdf(jpeg, layout, it)
        jpeg.delete()
    }
}

@Composable
fun IdPhotoScreen(work: ToolWork, onBack: () -> Unit) {
    var picture by rememberSaveable { mutableStateOf<Picture?>(null) }
    var crop by rememberSaveable(stateSaver = CropSaver) { mutableStateOf(Crop()) }
    val source = rememberPictureSource(work, several = false) {
        picture = it.first()
        crop = Crop()
    }
    val present = picture?.takeIf { it.file.exists() }
    if (present == null) {
        PictureStart(
            stringResource(R.string.tool_id_photo), R.drawable.ic_id_photo, stringResource(R.string.id_photo_start), source, onBack,
        )
    } else {
        IdPhotoEditor(work, present, crop, { crop = it }, source, onBack)
    }
}

private val CropSaver = listSaver<Crop, Float>(
    save = { listOf(it.x, it.y, it.zoom, it.turns.toFloat(), it.straighten) },
    restore = { Crop(it[0], it[1], it[2], it[3].toInt(), it[4]) },
)

@Composable
internal fun IdPhotoEditor(
    work: ToolWork, picture: Picture, crop: Crop, onCrop: (Crop) -> Unit, source: PictureSource, onBack: () -> Unit,
) {
    var size by rememberSaveable { mutableStateOf(PhotoSize.CM_3X4) }
    var sheet by rememberSaveable { mutableStateOf(false) }
    var paper by rememberSaveable { mutableStateOf(Paper.R4) }
    var pdf by rememberSaveable { mutableStateOf(false) }

    ToolScaffold(
        stringResource(R.string.tool_id_photo), stringResource(R.string.id_photo_hint), onBack,
        stringResource(if (sheet) R.string.id_photo_make_sheet else R.string.id_photo_make),
        onAction = {
            val chosen = Triple(size, crop, if (sheet) paper else null)
            val asPdf = sheet && pdf
            work.run {
                val folder = File(work.folder, "id").apply { deleteRecursively() }
                val file = makeIdPhoto(picture.file, chosen.first, chosen.second, chosen.third, asPdf, folder)
                if (asPdf) ToolResult.Document(file) else ToolResult.Pictures(listOf(file), ImageType.JPG)
            }
        },
        actionEnabled = !source.busy,
        tools = {
            ToolAction(R.drawable.ic_image, stringResource(R.string.picture_gallery), source.gallery)
            ToolAction(R.drawable.ic_camera, stringResource(R.string.picture_camera), source.camera)
            ToolAction(R.drawable.ic_rotate, stringResource(R.string.scan_rotate), {
                onCrop(Crop(turns = (crop.turns + 1) % 4, straighten = crop.straighten))
            })
        },
    ) { modifier ->
        Column(modifier) {
            CropFrame(picture.file, size.ratio, crop, onCrop, Modifier.weight(1f).fillMaxWidth().padding(16.dp))
            Column(
                Modifier.fillMaxWidth().background(Color.White).padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ChipRow { PhotoSize.entries.forEach { FilterButton(it.label, size == it, { size = it }) } }
                Straighten(crop.straighten) { onCrop(crop.copy(straighten = it)) }
                SegmentedChoice(
                    listOf(stringResource(R.string.id_photo_one), stringResource(R.string.id_photo_sheet)), if (sheet) 1 else 0,
                    { sheet = it == 1 }, Modifier.padding(horizontal = 16.dp),
                )
                if (sheet) {
                    val count = sheetLayout(paper, size).cells.size
                    ChipRow {
                        Paper.entries.forEach { FilterButton(it.label, paper == it, { paper = it }) }
                        Box(Modifier.size(1.dp, 24.dp).background(DogColors.Line))
                        FilterButton("JPG", !pdf, { pdf = false })
                        FilterButton("PDF", pdf, { pdf = true })
                        Text(pluralStringResource(R.plurals.id_photo_copies, count, count), color = DogColors.Muted)
                    }
                }
            }
        }
    }
}

@Composable
private fun Straighten(degrees: Float, onChange: (Float) -> Unit) = Row(
    Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(44.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    val label = stringResource(R.string.id_photo_straighten)
    Text(label, style = MaterialTheme.typography.labelMedium)
    Slider(
        degrees, { onChange(if (abs(it) < .5f) 0f else it) }, Modifier.weight(1f).semantics { contentDescription = label },
        valueRange = -15f..15f,
        colors = SliderDefaults.colors(
            thumbColor = DogColors.Ink, activeTrackColor = DogColors.Segment, inactiveTrackColor = DogColors.Segment,
        ),
    )
    Text("${degrees.roundToInt()}°", Modifier.padding(end = 2.dp), style = MaterialTheme.typography.labelMedium)
}

/** The photo moving behind a fixed frame of the right shape, with a guide for the head. */
@Composable
private fun CropFrame(file: File, ratio: Float, crop: Crop, onCrop: (Crop) -> Unit, modifier: Modifier) {
    val dispatcher = LocalImageDispatcher.current
    val photo by produceState<Bitmap?>(null, file, crop.turns) {
        value = withContext(dispatcher) { decodeSampled(file, 1600)?.turned(crop.turns * 90) }
    }
    val description = stringResource(R.string.id_photo_frame)
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val width = minOf(maxWidth, maxHeight * ratio)
        val shown = photo
        if (shown == null) {
            CircularProgressIndicator(color = DogColors.Ink)
        } else {
            val latest by rememberUpdatedState(crop)
            val change by rememberUpdatedState(onCrop)
            ComposeCanvas(
                Modifier.size(width, width / ratio).clipToBounds().semantics { contentDescription = description }
                    .pointerInput(shown, ratio) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            change(moved(latest, shown.width, shown.height, ratio, size.width.toFloat(), pan.x, pan.y, zoom))
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(onDoubleTap = { change(Crop(turns = latest.turns)) })
                    },
            ) {
                drawIntoCanvas {
                    drawCrop(
                        it.nativeCanvas, shown, cut(shown.width, shown.height, ratio, crop), crop.straighten,
                        size.width, size.height,
                    )
                }
                drawGuide()
            }
        }
    }
}

/** An oval for the head and a line for the eyes: a help for placing, not part of the photo. */
private fun DrawScope.drawGuide() {
    val topLeft = Offset(size.width * .2f, size.height * .1f)
    val oval = Size(size.width * .6f, size.height * .66f)
    val eyes = size.height * .41f
    val dashes = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()))
    listOf(Color(0x99000000) to 3.dp.toPx(), Color.White to 1.5.dp.toPx()).forEach { (color, thickness) ->
        drawOval(color, topLeft, oval, style = Stroke(thickness, pathEffect = dashes))
        drawLine(color, Offset(size.width * .12f, eyes), Offset(size.width * .88f, eyes), thickness, pathEffect = dashes)
    }
}
