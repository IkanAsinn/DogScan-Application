package com.dogscan.app.tools

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dogscan.app.R
import com.dogscan.app.data.decodeImage
import com.dogscan.app.data.open
import com.dogscan.app.scan.screens.LocalImageDispatcher
import com.dogscan.app.scan.session.newId
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogShapes
import com.dogscan.app.ui.DogSlider
import com.dogscan.app.ui.FilterButton
import com.dogscan.app.ui.ToolAction
import java.io.File
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The same mark for every page. [picture] replaces the text when it is set. [size] is the longer side of the mark as a
 * part of the shorter side of the page; [x] and [y] place a single mark, as parts of the page.
 */
data class Watermark(
    val text: String, val color: Int, val picture: File? = null, val size: Float = .6f, val opacity: Float = .25f,
    val angle: Float = 45f, val tiled: Boolean = true, val x: Float = .5f, val y: Float = .5f,
)

fun Watermark.bitmap(): Bitmap = picture?.let { checkNotNull(decodeImage(it, 1600)) } ?: textBitmap(text, color)

/** Where the mark goes on a page of this size; [aspect] is width by height of the mark. For the preview and the PDF. */
fun watermarkPlaces(mark: Watermark, aspect: Float, pageWidth: Float, pageHeight: Float): List<Placed> {
    val longer = mark.size * minOf(pageWidth, pageHeight)
    val width = if (aspect >= 1) longer else longer * aspect
    val height = width / aspect
    if (!mark.tiled) {
        return listOf(Placed(mark.x * pageWidth, mark.y * pageHeight, width, height, mark.angle).inside(pageWidth, pageHeight))
    }

    // A grid that is turned with the marks, around the middle of the page, every other row moved by half.
    // Not closer than 40 points, so that a very thin picture does not give thousands of marks.
    val stepX = maxOf(40f, width * 1.3f)
    val stepY = maxOf(40f, height + maxOf(height * .5f, width * .35f))
    val reach = hypot(pageWidth, pageHeight) / 2 + width
    val radians = Math.toRadians(mark.angle.toDouble())
    val cos = cos(radians).toFloat()
    val sin = sin(radians).toFloat()
    val columns = ceil(reach / stepX).toInt()
    val rows = ceil(reach / stepY).toInt()
    return buildList {
        for (row in -rows..rows) for (column in -columns..columns) {
            val x = column * stepX + if (row % 2 == 0) 0f else stepX / 2
            val y = row * stepY
            val placed = Placed(pageWidth / 2 + x * cos + y * sin, pageHeight / 2 - x * sin + y * cos, width, height, mark.angle)
            val seen = placed.x + placed.boundsWidth / 2 > 0 && placed.x - placed.boundsWidth / 2 < pageWidth &&
                placed.y + placed.boundsHeight / 2 > 0 && placed.y - placed.boundsHeight / 2 < pageHeight
            if (seen) add(placed)
        }
    }
}

fun writeWatermark(source: File, mark: Watermark, out: File, progress: Progress) {
    val bitmap = mark.bitmap()
    val aspect = bitmap.width.toFloat() / bitmap.height
    stampPdf(source, out, progress, mark.opacity, { bitmap }) { _, width, height ->
        watermarkPlaces(mark, aspect, width, height).map { PageStamp("mark", it) }
    }
}

private enum class Setting(@param:StringRes val label: Int, val icon: Int) {
    COLOR(R.string.marks_color, R.drawable.ic_palette),
    SIZE(R.string.marks_size, R.drawable.ic_size),
    OPACITY(R.string.marks_opacity, R.drawable.ic_opacity),
    ANGLE(R.string.marks_angle, R.drawable.ic_angle),
    LAYOUT(R.string.marks_layout, R.drawable.ic_tiles),
}

private val markColors = listOf(
    DogColors.OnPaper to R.string.marks_ink, Color(0xFF7A828C) to R.string.marks_gray, Color(0xFFB3261E) to R.string.marks_red,
    Color(0xFF1F5FBF) to R.string.marks_blue, Color(0xFF176B3E) to R.string.marks_green,
    Color(0xFFD9730D) to R.string.marks_orange,
)

@Composable
fun WatermarkScreen(source: ToolSource, work: ToolWork, onBack: () -> Unit) {
    val initial = stringResource(R.string.marks_default_text)
    var page by rememberSaveable { mutableIntStateOf(0) }
    var text by rememberSaveable { mutableStateOf(initial) }
    var color by rememberSaveable { mutableIntStateOf(markColors[1].first.toArgb()) }
    var picture by rememberSaveable { mutableStateOf<String?>(null) }
    var size by rememberSaveable { mutableFloatStateOf(.6f) }
    var opacity by rememberSaveable { mutableFloatStateOf(.25f) }
    var angle by rememberSaveable { mutableFloatStateOf(45f) }
    var tiled by rememberSaveable { mutableStateOf(true) }
    var x by rememberSaveable { mutableFloatStateOf(.5f) }
    var y by rememberSaveable { mutableFloatStateOf(.5f) }
    var setting by rememberSaveable { mutableStateOf(Setting.COLOR) }
    var typing by rememberSaveable { mutableStateOf(false) }

    // The copy is gone when the app was closed in the meantime; the text is used again then.
    val file = picture?.let(::File)?.takeIf { it.exists() }
    val mark = Watermark(text, color, file, size, opacity, angle, tiled, x, y)
    val dispatcher = LocalImageDispatcher.current
    val bitmap by produceState<Bitmap?>(null, text, color, file) {
        value = withContext(dispatcher) { runCatching { mark.bitmap() }.getOrNull() }
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val copy = withContext(Dispatchers.IO) {
                runCatching {
                    val target = File(work.folder.apply { mkdirs() }, "watermark-${newId()}")
                    checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                        target.outputStream().use { input.copyTo(it) }
                    }
                    target.takeIf { decodeImage(it, 64) != null }
                }.getOrNull()
            }
            if (copy == null) work.say(R.string.marks_bad_picture)
            else {
                picture = copy.path
                if (setting == Setting.COLOR) setting = Setting.SIZE
            }
        }
    }

    val outName = stringResource(R.string.marks_watermarked_name, source.name)
    ToolScaffold(
        stringResource(R.string.tool_watermark), source.name, onBack, stringResource(R.string.marks_apply),
        onAction = {
            work.run { progress ->
                val out = File(work.folder.apply { mkdirs() }, "$outName.pdf")
                writeWatermark(source.pdf, mark, out, progress)
                ToolResult.Document(out)
            }
        },
        actionEnabled = file != null || text.isNotBlank(),
        tools = {
            val scroll = rememberScrollState()
            Row(Modifier.fadeEnd { scroll.canScrollForward }.horizontalScroll(scroll)) {
                ToolAction(
                    R.drawable.ic_text_fields, stringResource(R.string.marks_text), { typing = true }, selected = file == null,
                )
                ToolAction(
                    R.drawable.ic_image, stringResource(R.string.marks_picture),
                    { pick.open(context, PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    selected = file != null,
                )
                Setting.entries.forEach {
                    // A picture keeps its own colors.
                    if (it != Setting.COLOR || file == null) {
                        ToolAction(it.icon, stringResource(it.label), { setting = it }, selected = setting == it)
                    }
                }
            }
        },
    ) { modifier ->
        Column(modifier) {
            PagePreview(source.pages, page, { page = it }, Modifier.weight(1f).fillMaxWidth()) { origin, scale, width, height ->
                val pageSize = source.pages.sizes[page]
                val image = bitmap ?: return@PagePreview
                val places = watermarkPlaces(
                    mark, image.width.toFloat() / image.height, pageSize.width.toFloat(), pageSize.height.toFloat(),
                )
                val current by rememberUpdatedState(places.first())
                val description = stringResource(if (tiled) R.string.marks_tiled_mark else R.string.marks_single_mark)
                val drag = if (tiled) Modifier else Modifier.pointerInput(page, scale) {
                    var centerX = 0f
                    var centerY = 0f
                    detectDragGestures(onDragStart = { centerX = current.x; centerY = current.y }) { change, amount ->
                        change.consume()
                        centerX = (centerX + amount.x / scale).coerceIn(0f, pageSize.width.toFloat())
                        centerY = (centerY + amount.y / scale).coerceIn(0f, pageSize.height.toFloat())
                        x = centerX / pageSize.width
                        y = centerY / pageSize.height
                    }
                }
                val shown = image.asImageBitmap()
                with(LocalDensity.current) {
                    Canvas(
                        Modifier.offset { origin }.size(width.toDp(), height.toDp()).clipToBounds().then(drag)
                            .semantics { contentDescription = description },
                    ) {
                        places.forEach { place ->
                            withTransform({
                                translate(place.x * scale, place.y * scale)
                                rotate(-place.angle, Offset.Zero)
                                scale(place.width * scale / shown.width, place.height * scale / shown.height, Offset.Zero)
                                translate(-shown.width / 2f, -shown.height / 2f)
                            }) { drawImage(shown, alpha = opacity) }
                        }
                    }
                }
            }
            HorizontalDivider(color = DogColors.Line)
            Box(
                Modifier.fillMaxWidth().background(DogColors.Surface).height(52.dp).padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                when (if (setting == Setting.COLOR && file != null) Setting.SIZE else setting) {
                    Setting.COLOR -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        markColors.forEach { (swatch, name) ->
                            Swatch(swatch, stringResource(name), color == swatch.toArgb()) { color = swatch.toArgb() }
                        }
                    }
                    Setting.SIZE -> Amount(stringResource(R.string.marks_size), size * 100, 10f..100f, "%") { size = it / 100 }
                    Setting.OPACITY ->
                        Amount(stringResource(R.string.marks_opacity), opacity * 100, 10f..100f, "%") { opacity = it / 100 }
                    Setting.ANGLE -> Amount(stringResource(R.string.marks_angle), angle, -90f..90f, "°") { angle = it }
                    Setting.LAYOUT -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterButton(stringResource(R.string.marks_tiled), tiled, { tiled = true })
                        FilterButton(stringResource(R.string.marks_single), !tiled, { tiled = false })
                    }
                }
            }
        }
    }

    if (typing) TextDialog(text, { typing = false }) {
        text = it
        picture = null
        typing = false
    }
}

/** Fades the right edge of a row on white while [more] of it is out of sight. */
private fun Modifier.fadeEnd(more: () -> Boolean) = drawWithContent {
    drawContent()
    if (more()) {
        val from = size.width - 32.dp.toPx()
        drawRect(
            Brush.horizontalGradient(listOf(DogColors.Surface.copy(alpha = 0f), DogColors.Surface), startX = from, endX = size.width),
            Offset(from, 0f), Size(size.width - from, size.height),
        )
    }
}

/** A slider with its value, for the panel above the bar. */
@Composable
private fun Amount(label: String, value: Float, range: ClosedFloatingPointRange<Float>, unit: String, onChange: (Float) -> Unit) =
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        DogSlider(
            value, { onChange(it.roundToInt().toFloat()) }, Modifier.weight(1f).semantics { contentDescription = label },
            valueRange = range,
        )
        Text("${value.roundToInt()}$unit", style = MaterialTheme.typography.labelLarge)
    }

/** A round color choice. */
@Composable
fun Swatch(color: Color, name: String, selected: Boolean, onClick: () -> Unit) = Box(
    Modifier.size(44.dp).selectable(selected, role = Role.RadioButton, onClick = onClick).semantics { contentDescription = name },
    contentAlignment = Alignment.Center,
) {
    Box(Modifier.size(36.dp).border(2.dp, if (selected) DogColors.Ink else Color.Transparent, CircleShape), Alignment.Center) {
        Box(Modifier.size(26.dp).background(color, CircleShape).border(1.dp, DogColors.Border, CircleShape))
    }
}

@Composable
private fun TextDialog(text: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var typed by rememberSaveable { mutableStateOf(text) }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = DogShapes.Dialog,
        title = { Text(stringResource(R.string.marks_text_title), style = MaterialTheme.typography.titleMedium) },
        text = {
            OutlinedTextField(typed, { typed = it.replace('\n', ' ').take(80) }, singleLine = true, shape = DogShapes.Main)
        },
        confirmButton = {
            TextButton({ onDone(typed.trim()) }, enabled = typed.isNotBlank()) { Text(stringResource(R.string.marks_ok)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.marks_cancel)) } },
    )
}
