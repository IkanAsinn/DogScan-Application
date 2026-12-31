package com.dogscan.app.tools

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dogscan.app.R
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogShapes
import com.dogscan.app.ui.IconAction
import com.dogscan.app.ui.OutlineButton
import com.dogscan.app.ui.PrimaryButton
import com.dogscan.app.ui.ToolAction
import java.io.File

/** The saved signatures, and the two ways to add one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SignatureSheet(
    saved: List<File>, picture: (File) -> ImageBitmap?, onUse: (File) -> Unit, onDelete: (File) -> Unit,
    onDraw: () -> Unit, onPhoto: () -> Unit, onDismiss: () -> Unit,
) = ModalBottomSheet(
    onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), shape = DogShapes.Sheet,
    containerColor = DogColors.Surface,
) {
    Column(
        Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding()
            .padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(R.string.marks_signatures), Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        if (saved.isEmpty()) Text(stringResource(R.string.marks_no_signatures), color = DogColors.Muted)
        saved.chunked(2).forEachIndexed { row, files ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                files.forEachIndexed { column, file ->
                    val number = row * 2 + column + 1
                    val use = stringResource(R.string.marks_use_signature, number)
                    Box(Modifier.weight(1f).height(76.dp).clip(DogShapes.Main).background(Color.White).border(1.dp, DogColors.Line, DogShapes.Main)) {
                        Box(
                            Modifier.fillMaxSize().clickable { onUse(file) }.semantics { contentDescription = use }
                                .padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 40.dp),
                        ) { picture(file)?.let { Image(it, null, Modifier.fillMaxSize()) } }
                        IconAction(
                            R.drawable.ic_trash, stringResource(R.string.marks_delete_signature, number), { onDelete(file) },
                            Modifier.align(Alignment.TopEnd), tint = DogColors.PaperMuted,
                        )
                    }
                }
                if (files.size == 1) Box(Modifier.weight(1f))
            }
        }
        if (saved.size < MAX_SIGNATURES) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlineButton(stringResource(R.string.marks_new), onDraw, icon = R.drawable.ic_pen)
            OutlineButton(stringResource(R.string.marks_from_photo), onPhoto, icon = R.drawable.ic_image)
        } else {
            Text(stringResource(R.string.marks_full), color = DogColors.Muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private val inks = listOf(
    Color(0xFF14181F) to R.string.marks_black, Color(0xFF1F4FB0) to R.string.marks_blue, Color(0xFFB3261E) to R.string.marks_red,
)

/** A full screen to sign on. It stays usable in landscape, where the line to sign on is longer. */
@Composable
fun SignaturePad(onDone: (List<Stroke>, base: Float) -> Unit, onDismiss: () -> Unit) = Dialog(
    onDismiss, DialogProperties(usePlatformDefaultWidth = false),
) {
    var color by rememberSaveable { mutableIntStateOf(inks[0].first.toArgb()) }
    var strokes by rememberSaveable { mutableStateOf(ArrayList<Stroke>()) }
    // The line under the finger, and a counter that makes it be drawn again.
    val current = remember { ArrayList<Float>() }
    var moved by remember { mutableIntStateOf(0) }
    val base = with(LocalDensity.current) { 3.dp.toPx() }

    Column(Modifier.fillMaxSize().background(DogColors.Surface).safeDrawingPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconAction(R.drawable.ic_close, stringResource(R.string.marks_cancel), onDismiss)
            Text(
                stringResource(R.string.marks_draw_title), Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            PrimaryButton(stringResource(R.string.marks_done), { onDone(strokes, base) }, enabled = strokes.isNotEmpty())
        }
        val area = stringResource(R.string.marks_draw_area)
        Box(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                .clip(DogShapes.Main).background(Color.White).border(1.dp, DogColors.Line, DogShapes.Main),
            contentAlignment = Alignment.Center,
        ) {
            if (strokes.isEmpty() && moved == 0) {
                Text(stringResource(R.string.marks_sign_here), color = DogColors.PaperMuted, textAlign = TextAlign.Center)
            }
            Canvas(
                Modifier.fillMaxSize().clipToBounds().systemGestureExclusion().semantics { contentDescription = area }
                    // After the phone was turned, a drawing that is now too large is made to fit.
                    .onSizeChanged { size ->
                        val right = strokes.maxOfOrNull { s -> (s.points.indices step 3).maxOf { s.points[it] } } ?: 0f
                        val low = strokes.maxOfOrNull { s -> (s.points.indices step 3).maxOf { s.points[it + 1] } } ?: 0f
                        val scale = minOf(size.width / maxOf(1f, right), size.height / maxOf(1f, low))
                        if (scale < 1f) strokes = ArrayList(strokes.map { s ->
                            Stroke(s.color, FloatArray(s.points.size) { if (it % 3 == 2) s.points[it] else s.points[it] * scale })
                        })
                    }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            fun add(x: Float, y: Float, time: Long) {
                                current.add(x.coerceIn(0f, size.width.toFloat()))
                                current.add(y.coerceIn(0f, size.height.toFloat()))
                                current.add((time - down.uptimeMillis).toFloat())
                                moved++
                            }
                            current.clear()
                            add(down.position.x, down.position.y, down.uptimeMillis)
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                change.consume()
                                change.historical.forEach { add(it.position.x, it.position.y, it.uptimeMillis) }
                                if (!change.pressed) break
                                add(change.position.x, change.position.y, change.uptimeMillis)
                            }
                            strokes = ArrayList(strokes + Stroke(color, current.toFloatArray()))
                            current.clear()
                            moved = 0
                        }
                    },
            ) {
                val drawn = if (moved > 0 && current.isNotEmpty()) strokes + Stroke(color, current.toFloatArray()) else strokes
                drawIntoCanvas { drawStrokes(it.nativeCanvas, drawn, base) }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            inks.forEach { (ink, name) -> Swatch(ink, stringResource(name), color == ink.toArgb()) { color = ink.toArgb() } }
            Box(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                ToolAction(
                    R.drawable.ic_undo, stringResource(R.string.marks_undo), { strokes = ArrayList(strokes.dropLast(1)) },
                    enabled = strokes.isNotEmpty(),
                )
                ToolAction(
                    R.drawable.ic_eraser, stringResource(R.string.marks_clear), { strokes = ArrayList() },
                    enabled = strokes.isNotEmpty(),
                )
            }
        }
    }
}
