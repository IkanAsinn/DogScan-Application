package com.dogscan.app.scan.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dogscan.app.R
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogIcon
import com.dogscan.app.ui.DogShapes
import com.dogscan.app.ui.PrimaryButton
import com.dogscan.app.ui.ScreenHeader
import com.dogscan.app.ui.SegmentedChoice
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
) = Column(Modifier.fillMaxSize().background(DogColors.Dark).navigationBarsPadding()) {
    ScreenHeader(stringResource(R.string.scan_crop_title), stringResource(R.string.scan_crop_subtitle), actions.back, dark = true)
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        // On short screens the controls keep their size and the whole column scrolls.
        val short = maxHeight < 480.dp
        Column(if (short) Modifier.verticalScroll(rememberScrollState()) else Modifier.fillMaxSize()) {
            val picture = Modifier.fillMaxWidth().then(if (short) Modifier.height(320.dp) else Modifier.weight(1f))
            if (showFlat) Picture(flattened, stringResource(R.string.scan_crop_flat_picture), picture.background(PanelDark).padding(16.dp))
            else CornerEditor(photo, photoSize, quad, actions.corners, picture)
            SegmentedChoice(
                listOf(stringResource(R.string.scan_original), stringResource(R.string.scan_flattened)),
                if (showFlat) 1 else 0, { actions.showFlat(it == 1) },
                Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp), dark = true,
            )
            Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                Tool(R.drawable.ic_auto, R.string.scan_auto, actions.auto)
                Tool(R.drawable.ic_rotate, R.string.scan_rotate, actions.rotate)
                Tool(R.drawable.ic_fit, R.string.scan_full_photo, actions.full)
            }
            Box(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp)) {
                PrimaryButton(stringResource(R.string.scan_continue), actions.next, Modifier.fillMaxWidth(), enabled = quad != null)
            }
        }
    }
}

@Composable
private fun RowScope.Tool(icon: Int, text: Int, onClick: () -> Unit) = Column(
    Modifier.weight(1f).heightIn(min = 56.dp).clip(DogShapes.Small).clickable(role = Role.Button, onClick = onClick),
    verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
) {
    val color = Color(0xFFE6EAEE)
    DogIcon(icon, size = 22.dp, tint = color)
    Text(stringResource(text), color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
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
        val scale = minOf((constraints.maxWidth - 2 * margin) / photoSize.width, (constraints.maxHeight - 2 * margin) / photoSize.height)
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
            drawPath(outline(corners), DogColors.Yellow, style = Stroke(3.dp.toPx()))
            handles(edited).map(::place).forEachIndexed { index, at ->
                val radius = if (index < 4) 11.dp.toPx() else 8.dp.toPx()
                drawCircle(DogColors.Yellow, radius, at)
                drawCircle(DogColors.Ink, radius, at, style = Stroke(2.dp.toPx()))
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
    drawCircle(DogColors.Yellow, radius, center, style = Stroke(3.dp.toPx()))
    val arm = 12.dp.toPx()
    drawLine(DogColors.Yellow, center - Offset(arm, 0f), center + Offset(arm, 0f), 2.dp.toPx())
    drawLine(DogColors.Yellow, center - Offset(0f, arm), center + Offset(0f, arm), 2.dp.toPx())
}
