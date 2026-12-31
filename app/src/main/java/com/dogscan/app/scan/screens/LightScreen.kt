package com.dogscan.app.scan.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.dogscan.app.R
import com.dogscan.app.ui.ActionBar
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogIcon
import com.dogscan.app.ui.DogShapes
import com.dogscan.app.ui.DogSlider
import com.dogscan.app.ui.ScreenHeader
import com.dogscan.app.ui.ToolAction
import com.dogscan.scan.Look
import kotlin.math.roundToInt

class LightActions(
    val back: () -> Unit = {},
    val change: (Look, Float, Boolean) -> Unit = { _, _, _ -> },
    val rotate: () -> Unit = {},
    val applyAll: () -> Unit = {},
    val done: () -> Unit = {},
)

/** The finished page, the filters to choose from right under it, and the tools in the bar. [back] leads to the crop screen. */
@Composable
fun LightScreen(
    before: ImageBitmap?, after: ImageBitmap?, look: Look, strength: Float, keepInk: Boolean, pageCount: Int,
    thumbnails: Map<Look, ImageBitmap?>, actions: LightActions,
) = BoxWithConstraints(Modifier.fillMaxSize().background(DogColors.Background)) {
    val wide = maxWidth > maxHeight
    val short = maxHeight < 560.dp
    val narrow = maxWidth < 390.dp || LocalDensity.current.fontScale > 1.15f
    var comparing by rememberSaveable { mutableStateOf(false) }
    var adjusting by rememberSaveable { mutableStateOf(false) }
    val filtered = look != Look.NONE
    val open = adjusting && filtered
    val select = { it: Look -> actions.change(it, strength, keepInk) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(stringResource(R.string.scan_light_title), null, actions.back)
        Row(Modifier.weight(1f).fillMaxWidth()) {
            Box(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 12.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
                when {
                    after == null || before == null -> CircularProgressIndicator(color = DogColors.Ink)
                    comparing && filtered -> Comparison(before, after)
                    else -> Image(
                        after, stringResource(R.string.scan_light_picture),
                        Modifier.aspectRatio(after.width.toFloat() / after.height).shadow(2.dp), contentScale = ContentScale.FillBounds,
                    )
                }
                if (filtered) CompareChip(comparing, { comparing = it }, Modifier.align(Alignment.BottomEnd))
            }
            // Held sideways, the panel stands beside the page, in place of the strip, so that the page keeps its height.
            if (wide && open) Box(Modifier.width(300.dp).fillMaxHeight().background(DogColors.Surface).verticalScroll(rememberScrollState())) {
                Adjust(look, strength, keepInk, actions.change)
            } else if (wide) Column(
                Modifier.fillMaxHeight().background(DogColors.Surface).verticalScroll(rememberScrollState()).padding(8.dp).selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) { Filters(look, thumbnails, select) }
        }
        if (open && !wide) Adjust(look, strength, keepInk, actions.change)
        HorizontalDivider(color = DogColors.Line)
        // On a short screen the panel takes the place of the strip.
        if (!wide && !(open && short)) Row(
            Modifier.fillMaxWidth().background(DogColors.Surface).horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 6.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) { Filters(look, thumbnails, select) }
        // Without its icon the button leaves room for all four tools on a narrow phone.
        ActionBar(stringResource(R.string.scan_done), actions.done, icon = R.drawable.ic_check.takeUnless { narrow }) {
            // Scrolls only when very large fonts leave no room.
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                ToolAction(R.drawable.ic_crop, stringResource(R.string.scan_crop), actions.back)
                ToolAction(R.drawable.ic_rotate, stringResource(R.string.scan_rotate), actions.rotate)
                ToolAction(
                    R.drawable.ic_tune, stringResource(R.string.scan_adjust), { adjusting = !adjusting },
                    selected = open, enabled = filtered,
                )
                if (pageCount > 1) ToolAction(R.drawable.ic_apply_all, stringResource(R.string.scan_all_pages), actions.applyAll)
            }
        }
    }
}

@StringRes
fun nameOf(look: Look) = when (look) {
    Look.NONE -> R.string.scan_look_none
    Look.CLEAN -> R.string.scan_look_clean
    Look.COLOR -> R.string.scan_look_color
    Look.GRAY -> R.string.scan_look_gray
    Look.BLACK_WHITE -> R.string.scan_look_bw
}

/** Small pictures of the page, one for each look, with the name on a band. */
@Composable
private fun Filters(selected: Look, pictures: Map<Look, ImageBitmap?>, onSelect: (Look) -> Unit) = CappedFont(1.1f) {
    Look.entries.forEach { look ->
        val on = look == selected
        Box(
            Modifier.size(64.dp, 76.dp).clip(DogShapes.Small).background(DogColors.Segment)
                .border(if (on) 2.dp else 1.dp, if (on) DogColors.Chosen else DogColors.Line, DogShapes.Small)
                .selectable(on, role = Role.RadioButton) { onSelect(look) },
        ) {
            pictures[look]?.let {
                Image(it, null, Modifier.fillMaxSize(), alignment = Alignment.TopCenter, contentScale = ContentScale.Crop)
            }
            Text(
                stringResource(nameOf(look)),
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(if (on) DogColors.Chosen else DogColors.Surface.copy(alpha = .92f)).padding(vertical = 2.dp),
                color = if (on) DogColors.OnChosen else DogColors.Ink, style = MaterialTheme.typography.labelMedium,
                textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CompareChip(on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier) = CappedFont {
    Box(modifier.height(44.dp).toggleable(on, role = Role.Switch, onValueChange = onChange), contentAlignment = Alignment.Center) {
        Row(
            Modifier.background(if (on) DogColors.Ink else DogColors.Surface, DogShapes.Small)
                .border(1.dp, if (on) DogColors.Ink else DogColors.Border, DogShapes.Small).height(32.dp).padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            val color = if (on) DogColors.OnInk else DogColors.Ink
            DogIcon(R.drawable.ic_compare, size = 16.dp, tint = color)
            Text(stringResource(R.string.scan_compare_short), color = color, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun Adjust(look: Look, strength: Float, keepInk: Boolean, change: (Look, Float, Boolean) -> Unit) =
    Column(Modifier.fillMaxWidth().background(DogColors.Surface).padding(start = 16.dp, end = 16.dp, top = 8.dp)) {
        var shown by remember(strength) { mutableFloatStateOf(strength) }
        val name = stringResource(R.string.scan_shadow_removal)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            Text(stringResource(R.string.scan_percent, (shown * 100).roundToInt()), style = MaterialTheme.typography.labelLarge)
        }
        DogSlider(
            shown, { shown = it }, Modifier.semantics { contentDescription = name },
            onValueChangeFinished = { change(look, shown, keepInk) },
        )
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).toggleable(keepInk, role = Role.Checkbox) { change(look, strength, it) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.scan_keep_ink), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            Checkbox(keepInk, null)
        }
    }

/** The finished page on the right of a divider that can be dragged, the page as photographed on the left. */
@Composable
private fun Comparison(before: ImageBitmap, after: ImageBitmap) {
    var split by rememberSaveable { mutableFloatStateOf(.46f) }
    val description = stringResource(R.string.scan_compare)
    BoxWithConstraints(
        Modifier.aspectRatio(after.width.toFloat() / after.height).shadow(2.dp).semantics {
            contentDescription = description
            progressBarRangeInfo = ProgressBarRangeInfo(split, 0f..1f)
            setProgress { split = it.coerceIn(0f, 1f); true }
        }
            .pointerInput(Unit) { detectTapGestures { split = (it.x / size.width).coerceIn(0f, 1f) } }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ -> split = (change.position.x / size.width).coerceIn(0f, 1f) }
            },
    ) {
        Image(before, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        Image(
            after, null,
            Modifier.fillMaxSize().drawWithContent { clipRect(left = size.width * split) { this@drawWithContent.drawContent() } },
            contentScale = ContentScale.FillBounds,
        )
        val x = (constraints.maxWidth * split).roundToInt()
        Box(Modifier.offset { IntOffset(x - 1.dp.roundToPx(), 0) }.width(2.dp).fillMaxHeight().background(DogColors.OnPaper))
        Box(
            Modifier.align(Alignment.CenterStart).offset { IntOffset(x - 16.dp.roundToPx(), 0) }.size(32.dp)
                .background(DogColors.OnPaper, CircleShape),
            contentAlignment = Alignment.Center,
        ) { DogIcon(R.drawable.ic_compare, size = 18.dp, tint = Color.White) }
    }
}
