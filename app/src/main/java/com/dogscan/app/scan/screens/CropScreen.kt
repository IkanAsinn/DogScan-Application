package com.dogscan.app.scan.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.dogscan.app.R
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.ScreenHeader
import com.dogscan.scan.Corner
import com.dogscan.scan.Quad
import kotlin.math.hypot
import kotlin.math.roundToInt

class CropActions(
    val back: () -> Unit = {},
    val showFlat: (Boolean) -> Unit = {},
    val corners: (Quad) -> Unit = {},
    val auto: () -> Unit = {},
    val rotate: () -> Unit = {},
    val full: () -> Unit = {},
    val next: () -> Unit = {},
)

/** [photoSize] is the size of the original in pixels, the space in which [quad] is given. */
@Composable
fun CropScreen(
    photo: ImageBitmap?, photoSize: IntSize, quad: Quad?, flattened: ImageBitmap?, showFlat: Boolean, actions: CropActions,
) = BoxWithConstraints(Modifier.fillMaxSize().background(DogColors.Dark)) {
    // Held sideways there is room for the choice in the bar, and the photo needs the height.
    val wide = maxWidth > maxHeight
    val choice: @Composable (Modifier) -> Unit = { modifier ->
        SmallDarkChoice(
            listOf(stringResource(R.string.scan_original), stringResource(R.string.scan_flattened)),
            if (showFlat) 1 else 0, { actions.showFlat(it == 1) }, modifier,
        )
    }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(stringResource(R.string.scan_crop_title), stringResource(R.string.scan_crop_subtitle), actions.back, dark = true)
        val picture = Modifier.fillMaxWidth().weight(1f)
        if (showFlat) Picture(flattened, stringResource(R.string.scan_crop_flat_picture), picture.background(PanelDark).padding(16.dp))
        else CornerEditor(photo, photoSize, quad, actions.corners, picture)
        if (!wide) choice(Modifier.align(Alignment.CenterHorizontally).padding(vertical = 4.dp))
        DarkActionBar(stringResource(R.string.scan_next), actions.next, enabled = quad != null) {
            DarkToolAction(R.drawable.ic_scan, stringResource(R.string.scan_auto), actions.auto)
            DarkToolAction(R.drawable.ic_rotate, stringResource(R.string.scan_rotate), actions.rotate)
            DarkToolAction(R.drawable.ic_fit, stringResource(R.string.scan_full_photo), actions.full)
            if (wide) choice(Modifier.align(Alignment.CenterVertically).padding(start = 16.dp))
        }
    }
}

/** Handles 0 to 3 are the corners, 4 and 5 move the whole top or bottom edge. */
private fun handles(quad: Quad) = quad.corners + listOf(middle(quad.topLeft, quad.topRight), middle(quad.bottomLeft, quad.bottomRight))

private fun middle(a: Corner, b: Corner) = Corner((a.x + b.x) / 2, (a.y + b.y) / 2)

fun moveHandle(quad: Quad, handle: Int, dx: Float, dy: Float, width: Int, height: Int): Quad {
    val moved = when (handle) {
        4 -> listOf(0, 1)
        5 -> listOf(2, 3)
        else -> listOf(handle)
    }
    val (a, b, c, d) = quad.corners.mapIndexed { i, p ->
        if (i !in moved) p else Corner((p.x + dx).coerceIn(0f, width.toFloat()), (p.y + dy).coerceIn(0f, height.toFloat()))
    }
    return Quad(a, b, c, d)
}

@Composable
private fun CornerEditor(photo: ImageBitmap?, photoSize: IntSize, quad: Quad?, onCorners: (Quad) -> Unit, modifier: Modifier) {
    val description = stringResource(R.string.scan_crop_original_picture)
    BoxWithConstraints(modifier.semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        if (photo == null || quad == null || photoSize.width <= 0) {
            Picture(null, description)
            return@BoxWithConstraints
        }
        val density = LocalDensity.current
        val margin = with(density) { 24.dp.toPx() }
        // Never negative, also when a split screen leaves no room.
        val scale = minOf((constraints.maxWidth - 2 * margin) / photoSize.width, (constraints.maxHeight - 2 * margin) / photoSize.height)
            .coerceAtLeast(.01f)
        val origin = Offset((constraints.maxWidth - photoSize.width * scale) / 2, (constraints.maxHeight - photoSize.height * scale) / 2)
        var edited by remember(quad) { mutableStateOf(quad) }
        var active by remember { mutableIntStateOf(-1) }
        val latest by rememberUpdatedState(onCorners)
        fun place(c: Corner) = Offset(origin.x + c.x * scale, origin.y + c.y * scale)

        Canvas(
            Modifier.fillMaxSize().pointerInput(quad, scale) {
                detectDragGestures(
                    onDragStart = { start ->
                        val points = handles(edited).map(::place)
                        val nearest = points.indices.minBy { hypot(points[it].x - start.x, points[it].y - start.y) }
                        val reach = 40.dp.toPx()
                        active = if (hypot(points[nearest].x - start.x, points[nearest].y - start.y) <= reach) nearest else -1
                    },
                    onDragEnd = {
                        if (active >= 0) latest(edited)
                        active = -1
                    },
                    onDragCancel = { active = -1 },
                ) { change, drag ->
                    if (active < 0) return@detectDragGestures
                    change.consume()
                    edited = moveHandle(edited, active, drag.x / scale, drag.y / scale, photoSize.width, photoSize.height)
                }
            },
        ) {
            val shown = IntSize((photoSize.width * scale).roundToInt(), (photoSize.height * scale).roundToInt())
            drawImage(photo, dstOffset = IntOffset(origin.x.roundToInt(), origin.y.roundToInt()), dstSize = shown)
            val corners = edited.corners.map(::place)
            drawPath(outline(corners), DogColors.Yellow, style = Stroke(2.dp.toPx()))
            handles(edited).map(::place).forEachIndexed { index, at ->
                val radius = if (index < 4) 9.dp.toPx() else 6.dp.toPx()
                drawCircle(Color.White, radius, at)
                drawCircle(DogColors.OnPaper, radius, at, style = Stroke(2.dp.toPx()))
            }
            if (active >= 0) magnifier(photo, handles(edited)[active], photoSize, scale, place(handles(edited)[active]))
        }

        // Screen readers move the handles step by step instead of dragging.
        val names = stringArrayResource(R.array.scan_handles)
        val directions = stringArrayResource(R.array.scan_moves)
        val half = with(density) { 24.dp.toPx() }
        handles(edited).forEachIndexed { index, corner ->
            val at = place(corner)
            val step = photoSize.width * .02f
            val actions = listOf(-step to 0f, step to 0f, 0f to -step, 0f to step).mapIndexed { i, (dx, dy) ->
                CustomAccessibilityAction(directions[i]) {
                    latest(moveHandle(edited, index, dx, dy, photoSize.width, photoSize.height))
                    true
                }
            }
            Box(
                Modifier.align(Alignment.TopStart).offset { IntOffset((at.x - half).roundToInt(), (at.y - half).roundToInt()) }
                    .size(48.dp).semantics { contentDescription = names[index]; customActions = actions },
            )
        }
    }
}

private fun outline(points: List<Offset>) = Path().apply {
    moveTo(points[0].x, points[0].y)
    points.drop(1).forEach { lineTo(it.x, it.y) }
    close()
}

/** An enlarged view around the handle, in the upper corner away from the finger. */
private fun DrawScope.magnifier(photo: ImageBitmap, corner: Corner, photoSize: IntSize, scale: Float, finger: Offset) {
    val radius = 56.dp.toPx()
    val center = Offset(if (finger.x < size.width / 2) size.width - radius - 8.dp.toPx() else radius + 8.dp.toPx(), radius + 8.dp.toPx())
    val circle = Path().apply { addOval(Rect(center, radius)) }
    val zoom = scale * 3
    // Where the whole photo would lie when enlarged so that the handle sits in the middle of the circle.
    val topLeft = Offset(center.x - corner.x * zoom, center.y - corner.y * zoom)
    clipPath(circle) {
        drawRect(DogColors.Dark, center - Offset(radius, radius), Size(radius * 2, radius * 2))
        drawImage(
            photo, dstOffset = IntOffset(topLeft.x.roundToInt(), topLeft.y.roundToInt()),
            dstSize = IntSize((photoSize.width * zoom).roundToInt(), (photoSize.height * zoom).roundToInt()),
        )
    }
    drawCircle(Color.White, radius, center, style = Stroke(2.dp.toPx()))
    val arm = 12.dp.toPx()
    drawLine(DogColors.Yellow, center - Offset(arm, 0f), center + Offset(arm, 0f), 2.dp.toPx())
    drawLine(DogColors.Yellow, center - Offset(0f, arm), center + Offset(0f, arm), 2.dp.toPx())
}
