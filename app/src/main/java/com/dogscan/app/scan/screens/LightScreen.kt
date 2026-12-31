package com.dogscan.app.scan.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dogscan.app.R
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogIcon
import com.dogscan.app.ui.FilterButton
import com.dogscan.app.ui.PrimaryButton
import com.dogscan.app.ui.ScreenHeader
import com.dogscan.scan.Look
import kotlin.math.roundToInt

class LightActions(
    val back: () -> Unit = {},
    val change: (Look, Float, Boolean) -> Unit = { _, _, _ -> },
    val applyAll: () -> Unit = {},
    val thisPage: () -> Unit = {},
)

@Composable
fun LightScreen(before: ImageBitmap?, after: ImageBitmap?, look: Look, strength: Float, keepInk: Boolean, actions: LightActions) =
    Column(Modifier.fillMaxSize().background(DogColors.Background).navigationBarsPadding()) {
        ScreenHeader(stringResource(R.string.scan_light_title), stringResource(R.string.scan_light_subtitle), actions.back)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val short = maxHeight < 600.dp
            Column(
                if (short) Modifier.verticalScroll(rememberScrollState()) else Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Comparison(before, after, if (short) Modifier.height(360.dp) else Modifier.weight(1f))
                Filters(look) { actions.change(it, strength, keepInk) }
                Column(Modifier.padding(horizontal = 20.dp)) {
                    var shown by remember(strength) { mutableFloatStateOf(strength) }
                    val name = stringResource(R.string.scan_shadow_removal)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text(stringResource(R.string.scan_percent, (shown * 100).roundToInt()), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    }
                    Slider(
                        shown, { shown = it }, Modifier.semantics { contentDescription = name },
                        onValueChangeFinished = { actions.change(look, shown, keepInk) },
                    )
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .toggleable(keepInk, role = Role.Checkbox) { actions.change(look, strength, it) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.scan_keep_ink), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text(stringResource(R.string.scan_keep_ink_note), color = DogColors.Muted, fontSize = 13.sp)
                        }
                        Checkbox(keepInk, null)
                    }
                }
                Column(Modifier.padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    PrimaryButton(stringResource(R.string.scan_apply_all), actions.applyAll, Modifier.fillMaxWidth(), R.drawable.ic_check)
                    TextButton(actions.thisPage, Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.scan_this_page), color = DogColors.Ink, fontWeight = FontWeight.Bold)
                    }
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

@Composable
private fun Filters(selected: Look, onSelect: (Look) -> Unit) = Row(
    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
    horizontalArrangement = Arrangement.spacedBy(10.dp),
) {
    Look.entries.forEach { look ->
        FilterButton(stringResource(nameOf(look)), look == selected, { onSelect(look) })
    }
}

/** The finished page on the right of a divider that can be dragged, the page as photographed on the left. */
@Composable
private fun Comparison(before: ImageBitmap?, after: ImageBitmap?, modifier: Modifier) {
    Box(modifier.fillMaxWidth().padding(horizontal = 20.dp), contentAlignment = Alignment.Center) {
        if (before == null || after == null) {
            CircularProgressIndicator(color = DogColors.Ink)
            return@Box
        }
        var split by rememberSaveable { mutableFloatStateOf(.46f) }
        val description = stringResource(R.string.scan_compare)
        BoxWithConstraints(
            Modifier.aspectRatio(after.width.toFloat() / after.height).shadow(8.dp).semantics {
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
            Box(Modifier.offset { IntOffset(x - 1.5.dp.roundToPx(), 0) }.width(3.dp).fillMaxHeight().background(DogColors.Yellow))
            Box(
                Modifier.align(Alignment.CenterStart).offset { IntOffset(x - 22.dp.roundToPx(), 0) }.size(44.dp)
                    .background(DogColors.Yellow, CircleShape),
                contentAlignment = Alignment.Center,
            ) { DogIcon(R.drawable.ic_compare, tint = DogColors.Ink) }
        }
    }
}
