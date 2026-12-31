package com.dogscan.app.tools

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.TimePickerDialogDefaults
import androidx.compose.material3.TimePickerDisplayMode
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dogscan.app.R
import com.dogscan.app.scan.export.ImageType
import com.dogscan.app.scan.imaging.decodeSampled
import com.dogscan.app.scan.imaging.saveJpeg
import com.dogscan.app.scan.screens.LocalImageDispatcher
import com.dogscan.app.scan.screens.rememberPicture
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogShapes
import com.dogscan.app.ui.FilterButton
import com.dogscan.app.ui.ToolAction
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.withContext

enum class StampFormat(private val pattern: String) {
    WORDS("d MMM yyyy HH:mm"), ISO("yyyy-MM-dd HH:mm"), DAY("dd/MM/yyyy"), TIME_FIRST("HH:mm  d MMM yyyy");

    fun text(time: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH).format(Instant.ofEpochMilli(time).atZone(zone))
}

enum class StampCorner(val left: Boolean, val top: Boolean) {
    TOP_LEFT(true, true), TOP_RIGHT(false, true), BOTTOM_LEFT(true, false), BOTTOM_RIGHT(false, false),
}

/** [share] is the text size relative to the shorter side of the picture. */
enum class StampSize(val share: Float) { S(.032f), M(.046f), L(.066f) }

private val stampColors = listOf(0xFFFFFFFF.toInt(), 0xFFFFD12E.toInt(), 0xFFFF8A1F.toInt(), 0xFF000000.toInt())

data class Stamp(val lines: List<String>, val color: Int, val corner: StampCorner, val size: StampSize)

/** Writes [stamp] on a picture of [width] by [height]. Everything is relative, so a small preview looks like the result. */
fun drawStamp(canvas: Canvas, width: Int, height: Int, stamp: Stamp) {
    if (stamp.lines.isEmpty()) return
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG)
    paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    paint.color = stamp.color
    paint.textSize = minOf(width, height) * stamp.size.share
    val margin = paint.textSize * .8f
    val widest = stamp.lines.maxOf { paint.measureText(it) }
    // A long line of the user's own makes the whole stamp smaller instead of leaving the picture.
    if (widest > width - 2 * margin) paint.textSize *= (width - 2 * margin) / widest
    val size = paint.textSize
    val shadow = if (stamp.color == 0xFF000000.toInt()) 0xE6FFFFFF.toInt() else 0xD9000000.toInt()
    paint.setShadowLayer(size * .14f, 0f, size * .05f, shadow)
    paint.textAlign = if (stamp.corner.left) Paint.Align.LEFT else Paint.Align.RIGHT
    val x = if (stamp.corner.left) margin else width - margin
    val step = size * 1.3f
    val first = if (stamp.corner.top) margin + size * .9f else height - margin - size * .2f - step * (stamp.lines.size - 1)
    stamp.lines.forEachIndexed { index, line -> canvas.drawText(line, x, first + step * index, paint) }
}

/** Stamps a copy of [photo] in its own resolution. */
fun stampPhoto(photo: File, stamp: Stamp, out: File) {
    val picture = checkNotNull(BitmapFactory.decodeFile(photo.path, BitmapFactory.Options().apply { inMutable = true }))
    drawStamp(Canvas(picture), picture.width, picture.height, stamp)
    picture.saveJpeg(out, 95)
    picture.recycle()
}

/** "name.ext" in [folder], or "name 2.ext" and so on when it is taken. */
fun freeFile(folder: File, name: String, extension: String): File {
    folder.mkdirs()
    return generateSequence(1) { it + 1 }.map { File(folder, if (it == 1) "$name.$extension" else "$name $it.$extension") }
        .first { !it.exists() }
}

private enum class DateMode { PHOTO, NOW, OWN }

@Composable
fun TimestampScreen(work: ToolWork, onBack: () -> Unit) {
    var pictures by rememberSaveable { mutableStateOf(ArrayList<Picture>()) }
    val source = rememberPictureSource(work, several = true) { pictures = ArrayList(it) }
    val present = remember(pictures) { pictures.filter { it.file.exists() } }
    if (present.isEmpty()) {
        PictureStart(
            stringResource(R.string.tool_timestamp), R.drawable.ic_clock, stringResource(R.string.timestamp_start), source,
            onBack,
        )
    } else {
        TimestampEditor(work, present, source, onBack)
    }
}

@Composable
internal fun TimestampEditor(work: ToolWork, pictures: List<Picture>, source: PictureSource, onBack: () -> Unit) {
    var shown by rememberSaveable { mutableIntStateOf(0) }
    var mode by rememberSaveable { mutableStateOf(DateMode.PHOTO) }
    var now by rememberSaveable { mutableLongStateOf(0L) }
    var own by rememberSaveable { mutableLongStateOf(0L) }
    var format by rememberSaveable { mutableStateOf(StampFormat.WORDS) }
    var line by rememberSaveable { mutableStateOf("") }
    var color by rememberSaveable { mutableIntStateOf(0) }
    var corner by rememberSaveable { mutableStateOf(StampCorner.BOTTOM_RIGHT) }
    var size by rememberSaveable { mutableStateOf(StampSize.M) }
    var picking by rememberSaveable { mutableStateOf<Int?>(null) }

    val index = shown.coerceIn(0, pictures.lastIndex)
    fun timeOf(picture: Picture) = when (mode) {
        DateMode.PHOTO -> picture.taken
        DateMode.NOW -> now
        DateMode.OWN -> own
    }
    fun stampOf(picture: Picture) = Stamp(
        listOfNotNull(format.text(timeOf(picture)), line.trim().ifEmpty { null }), stampColors[color], corner, size,
    )
    val time = timeOf(pictures[index])

    ToolScaffold(
        stringResource(R.string.tool_timestamp), null, onBack, stringResource(R.string.timestamp_action),
        onAction = {
            val jobs = pictures.map { Triple(it.file, stampOf(it), timeOf(it)) }
            work.run { progress ->
                // Files of an earlier run would push the new ones to "name 2".
                val folder = File(work.folder, "stamped").apply { deleteRecursively() }
                val files = jobs.mapIndexed { number, (photo, stamp, taken) ->
                    progress.at(number, jobs.size)
                    val name = "Photo " + DateTimeFormatter.ofPattern("yyyy-MM-dd HHmm", Locale.ENGLISH)
                        .format(Instant.ofEpochMilli(taken).atZone(ZoneId.systemDefault()))
                    freeFile(folder, name, "jpg").also { stampPhoto(photo, stamp, it) }
                }
                ToolResult.Pictures(files, ImageType.JPG)
            }
        },
        actionEnabled = !source.busy,
        tools = {
            ToolAction(R.drawable.ic_image, stringResource(R.string.picture_gallery), source.gallery)
            ToolAction(R.drawable.ic_camera, stringResource(R.string.picture_camera), source.camera)
        },
    ) { modifier ->
        BoxWithConstraints(modifier) {
            val panelLimit = maxHeight * .55f
            Column(Modifier.fillMaxSize()) {
                StampPreview(
                    pictures[index].file, stampOf(pictures[index]),
                    Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
                if (pictures.size > 1) Thumbnails(pictures, index) { shown = it }
                HorizontalDivider(color = DogColors.Line)
                Column(
                    Modifier.fillMaxWidth().heightIn(max = panelLimit).background(DogColors.Surface)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    ChipRow {
                        val photoDate = stringResource(R.string.timestamp_photo_date)
                        FilterButton(photoDate, mode == DateMode.PHOTO, { mode = DateMode.PHOTO })
                        FilterButton(stringResource(R.string.timestamp_now), mode == DateMode.NOW, {
                            now = System.currentTimeMillis()
                            mode = DateMode.NOW
                        })
                        val date = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
                        val clock = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
                        val at = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault())
                        FilterButton(date.format(at), mode == DateMode.OWN, { picking = PICK_DATE })
                        FilterButton(clock.format(at), mode == DateMode.OWN, { picking = PICK_TIME })
                    }
                    ChipRow {
                        StampFormat.entries.forEach { FilterButton(it.text(time), format == it, { format = it }) }
                    }
                    LineField(line) { line = it.take(80) }
                    HorizontalDivider(Modifier.padding(top = 6.dp), color = DogColors.Line)
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                val names = listOf(
                                    R.string.timestamp_white, R.string.timestamp_yellow, R.string.timestamp_orange,
                                    R.string.timestamp_black,
                                )
                                stampColors.forEachIndexed { number, value ->
                                    Dot(Color(value), stringResource(names[number]), number == color) { color = number }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                StampSize.entries.forEach { FilterButton(it.name, size == it, { size = it }) }
                            }
                        }
                        CornerChoice(corner) { corner = it }
                    }
                }
            }
        }
    }

    val zone = ZoneId.systemDefault()
    fun choose(change: (LocalDateTime) -> LocalDateTime) {
        own = change(LocalDateTime.ofInstant(Instant.ofEpochMilli(time), zone)).atZone(zone).toInstant().toEpochMilli()
        mode = DateMode.OWN
        picking = null
    }
    val current = LocalDateTime.ofInstant(Instant.ofEpochMilli(time), zone)
    if (picking == PICK_DATE) {
        DateDialog(current, { picking = null }) { day -> choose { day.toLocalDate().atTime(it.toLocalTime()) } }
    }
    if (picking == PICK_TIME) {
        TimeDialog(current, { picking = null }) { hour, minute -> choose { it.withHour(hour).withMinute(minute) } }
    }
}

private const val PICK_DATE = 1
private const val PICK_TIME = 2

/** The date picker of Material counts days in UTC. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateDialog(current: LocalDateTime, dismiss: () -> Unit, chosen: (LocalDateTime) -> Unit) {
    val state = rememberDatePickerState(current.toLocalDate().atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
    DatePickerDialog(
        onDismissRequest = dismiss,
        confirmButton = {
            TextButton(onClick = {
                val day = state.selectedDateMillis
                if (day == null) dismiss() else chosen(LocalDateTime.ofInstant(Instant.ofEpochMilli(day), ZoneOffset.UTC))
            }) { Text(stringResource(R.string.done)) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) } },
        shape = DogShapes.Dialog,
    ) { DatePicker(state) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(current: LocalDateTime, dismiss: () -> Unit, chosen: (Int, Int) -> Unit) {
    val state = rememberTimePickerState(current.hour, current.minute, is24Hour = true)
    TimePickerDialog(
        onDismissRequest = dismiss,
        confirmButton = { TextButton(onClick = { chosen(state.hour, state.minute) }) { Text(stringResource(R.string.done)) } },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) } },
        title = { TimePickerDialogDefaults.Title(TimePickerDisplayMode.Picker) },
        shape = DogShapes.Dialog,
    ) { TimePicker(state) }
}

@Composable
private fun StampPreview(photo: File, stamp: Stamp, modifier: Modifier) {
    val dispatcher = LocalImageDispatcher.current
    val base by produceState<Bitmap?>(null, photo) { value = withContext(dispatcher) { decodeSampled(photo, 1600) } }
    val stamped = remember(base, stamp) {
        base?.let { plain ->
            plain.copy(Bitmap.Config.ARGB_8888, true).also { drawStamp(Canvas(it), it.width, it.height, stamp) }.asImageBitmap()
        }
    }
    val description = stringResource(R.string.timestamp_preview, stamp.lines.joinToString(", "))
    Box(modifier.semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        if (stamped == null) CircularProgressIndicator(color = DogColors.Ink)
        else Image(stamped, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
    }
}

@Composable
private fun Thumbnails(pictures: List<Picture>, selected: Int, onSelect: (Int) -> Unit) = LazyRow(
    Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
    contentPadding = PaddingValues(horizontal = 16.dp),
) {
    itemsIndexed(pictures) { number, picture ->
        val label = stringResource(R.string.timestamp_photo, number + 1)
        val thumbnail = rememberPicture(picture.file, 160)
        Box(
            Modifier.size(52.dp).background(DogColors.Surface)
                .border(if (number == selected) 2.dp else 1.dp, if (number == selected) DogColors.Ink else DogColors.Line)
                .selectable(number == selected, role = Role.Tab) { onSelect(number) }.semantics { contentDescription = label }
                .padding(2.dp),
        ) { if (thumbnail != null) Image(thumbnail, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

@Composable
internal fun ChipRow(content: @Composable () -> Unit) = Row(
    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
) { content() }

@Composable
private fun LineField(text: String, onChange: (String) -> Unit) {
    val label = stringResource(R.string.timestamp_line)
    BasicTextField(
        text, onChange, Modifier.fillMaxWidth().padding(horizontal = 16.dp).semantics { contentDescription = label },
        singleLine = true, textStyle = MaterialTheme.typography.bodyMedium.copy(color = DogColors.Ink), cursorBrush = SolidColor(DogColors.Ink),
    ) { field ->
        Box(
            Modifier.height(44.dp).clip(DogShapes.Main).border(1.dp, DogColors.Border, DogShapes.Main)
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (text.isEmpty()) Text(label, color = DogColors.Muted, maxLines = 1)
            field()
        }
    }
}

@Composable
private fun Dot(color: Color, name: String, selected: Boolean, onClick: () -> Unit) = Box(
    Modifier.size(44.dp).clip(CircleShape).selectable(selected, role = Role.RadioButton, onClick = onClick)
        .semantics { contentDescription = name },
    contentAlignment = Alignment.Center,
) {
    Box(Modifier.size(28.dp).border(1.5.dp, if (selected) DogColors.Ink else Color.Transparent, CircleShape), Alignment.Center) {
        Box(Modifier.size(20.dp).background(color, CircleShape).border(1.dp, DogColors.Border, CircleShape))
    }
}

/** Four cells standing for the corners of the picture. */
@Composable
private fun CornerChoice(selected: StampCorner, onSelect: (StampCorner) -> Unit) = Column(
    Modifier.clip(DogShapes.Small).border(1.dp, DogColors.Border, DogShapes.Small),
) {
    val names = listOf(
        R.string.timestamp_top_left, R.string.timestamp_top_right, R.string.timestamp_bottom_left,
        R.string.timestamp_bottom_right,
    )
    StampCorner.entries.chunked(2).forEach { row ->
        Row {
            row.forEach { corner ->
                val name = stringResource(names[corner.ordinal])
                val on = corner == selected
                val across = if (corner.left) -1f else 1f
                val down = if (corner.top) -1f else 1f
                Box(
                    Modifier.size(46.dp).selectable(on, role = Role.RadioButton) { onSelect(corner) }
                        .semantics { contentDescription = name }.padding(6.dp),
                    contentAlignment = BiasAlignment(across, down),
                ) {
                    Box(
                        Modifier.size(if (on) 18.dp else 12.dp, if (on) 6.dp else 4.dp)
                            .background(if (on) DogColors.Ink else DogColors.Border),
                    )
                }
            }
        }
    }
}
