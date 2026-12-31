package com.dogscan.app.scan.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dogscan.app.R
import com.dogscan.app.scan.camera.Flash
import com.dogscan.app.scan.camera.frameToView
import com.dogscan.app.scan.session.ScanMode
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogIcon
import com.dogscan.app.ui.DogShapes
import com.dogscan.app.ui.IconAction
import com.dogscan.app.ui.SecondaryButton
import com.dogscan.scan.Quad

enum class CameraAccess { GRANTED, ASK, DENIED, BROKEN }

/** [outline] is in 0 to 1 of the upright camera frame. */
data class CameraUi(
    val access: CameraAccess = CameraAccess.GRANTED,
    val mode: ScanMode = ScanMode.SINGLE,
    val auto: Boolean = true,
    val flash: Flash = Flash.OFF,
    val hasFlash: Boolean = true,
    val outline: Quad? = null,
    val frameWidth: Int = 3,
    val frameHeight: Int = 4,
    val shadowHint: Boolean = false,
    val capturing: Boolean = false,
    val pageCount: Int = 0,
    val cardBack: Boolean = false,
)

class CameraActions(
    val close: () -> Unit = {},
    val toggleAuto: () -> Unit = {},
    val flash: (Flash) -> Unit = {},
    val mode: (ScanMode) -> Unit = {},
    val capture: () -> Unit = {},
    val twoShots: () -> Unit = {},
    val import: () -> Unit = {},
    val pages: () -> Unit = {},
    val allow: () -> Unit = {},
    val focus: (x: Float, y: Float) -> Unit = { _, _ -> },
)

@Composable
fun CameraScreen(ui: CameraUi, actions: CameraActions, lastPage: ImageBitmap?, viewfinder: @Composable (Modifier) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(DogColors.Dark)) {
        val landscape = maxWidth > maxHeight
        if (landscape) {
            Row(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Viewfinder(ui, actions, viewfinder, Modifier.weight(1f).fillMaxHeight())
                Column(Modifier.width(280.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
                    TopBar(ui, actions)
                    Modes(ui, actions)
                    Controls(ui, actions, lastPage)
                }
            }
        } else {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                TopBar(ui, actions)
                Viewfinder(ui, actions, viewfinder, Modifier.weight(1f).fillMaxWidth())
                Modes(ui, actions)
                Controls(ui, actions, lastPage, Modifier.padding(top = 4.dp, bottom = 8.dp))
            }
        }
    }
}

@Composable
private fun TopBar(ui: CameraUi, actions: CameraActions) = Row(
    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
    horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
) {
    IconAction(R.drawable.ic_close, stringResource(R.string.scan_close_camera), actions.close, tint = Color.White)
    Row(
        Modifier.weight(1f, fill = false).heightIn(min = 48.dp).clip(DogShapes.Small)
            .toggleable(ui.auto, role = Role.Switch) { actions.toggleAuto() }.padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        DogIcon(R.drawable.ic_auto, size = 18.dp, tint = if (ui.auto) DogColors.Yellow else DogColors.DarkMuted)
        Text(
            stringResource(if (ui.auto) R.string.scan_auto_on else R.string.scan_auto_off),
            color = Color.White, style = MaterialTheme.typography.labelLarge,
        )
    }
    Box {
        var open by remember { mutableStateOf(false) }
        IconAction(
            if (ui.flash == Flash.OFF) R.drawable.ic_flash_off else R.drawable.ic_flash,
            stringResource(R.string.scan_flash_settings, stringResource(flashName(ui.flash))), { open = true },
            tint = if (ui.flash == Flash.OFF) Color.White else DogColors.Yellow, enabled = ui.hasFlash,
        )
        DropdownMenu(open, onDismissRequest = { open = false }) {
            Flash.entries.forEach { flash ->
                DropdownMenuItem(
                    text = { Text(stringResource(flashName(flash))) },
                    trailingIcon = { if (flash == ui.flash) DogIcon(R.drawable.ic_check) },
                    onClick = { open = false; actions.flash(flash) },
                )
            }
        }
    }
}

private fun flashName(flash: Flash) = when (flash) {
    Flash.OFF -> R.string.scan_flash_off
    Flash.ON -> R.string.scan_flash_on
    Flash.AUTO -> R.string.scan_flash_auto
    Flash.TORCH -> R.string.scan_flash_torch
}

@Composable
private fun Viewfinder(ui: CameraUi, actions: CameraActions, camera: @Composable (Modifier) -> Unit, modifier: Modifier) {
    val description = stringResource(R.string.scan_camera_view)
    Box(modifier.clipToBounds()) {
        if (ui.access != CameraAccess.GRANTED) {
            NoCamera(ui.access, actions)
            return@Box
        }
        camera(Modifier.fillMaxSize())
        Canvas(
            Modifier.fillMaxSize().semantics { contentDescription = description }
                .pointerInput(Unit) { detectTapGestures { actions.focus(it.x, it.y) } },
        ) {
            val quad = ui.outline ?: return@Canvas
            val points = quad.corners.map { frameToView(it, ui.frameWidth, ui.frameHeight, size.width, size.height) }
            val path = Path().apply {
                moveTo(points[0].x, points[0].y)
                points.drop(1).forEach { lineTo(it.x, it.y) }
                close()
            }
            drawPath(path, DogColors.Yellow, style = Stroke(2.dp.toPx()))
            points.forEach { drawCircle(Color.White, 5.dp.toPx(), Offset(it.x, it.y)) }
        }
        if (ui.mode == ScanMode.ID_CARD) CardGuide(ui.cardBack)
        if (ui.shadowHint) ShadowHint(actions.twoShots)
    }
}

@Composable
private fun BoxScope.CardGuide(back: Boolean) = Column(
    Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 32.dp),
    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    Box(Modifier.fillMaxWidth().aspectRatio(85.6f / 54f).border(2.dp, Color.White, DogShapes.Main))
    Text(
        stringResource(if (back) R.string.scan_card_back else R.string.scan_card_front),
        Modifier.clip(DogShapes.Small).background(DogColors.Dark).padding(horizontal = 14.dp, vertical = 8.dp),
        color = Color.White, style = MaterialTheme.typography.titleSmall,
    )
}

@Composable
private fun BoxScope.ShadowHint(onTwoShots: () -> Unit) = Row(
    Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp, vertical = 14.dp).clip(DogShapes.Main)
        .background(DogColors.Dark).padding(start = 16.dp, top = 10.dp, end = 10.dp, bottom = 10.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(stringResource(R.string.scan_shadow_title), color = Color.White, style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.scan_shadow_text), color = DogColors.DarkMuted, style = MaterialTheme.typography.bodySmall)
    }
    Box(
        Modifier.heightIn(min = 44.dp).clip(DogShapes.Small).background(DogColors.DarkButton)
            .clickable(role = Role.Button, onClick = onTwoShots).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(stringResource(R.string.scan_use_two_shots), color = Color.White, style = MaterialTheme.typography.labelLarge) }
}

@Composable
private fun NoCamera(access: CameraAccess, actions: CameraActions) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
) {
    val text = when (access) {
        CameraAccess.ASK -> R.string.scan_permission_ask
        CameraAccess.BROKEN -> R.string.scan_camera_broken
        else -> R.string.scan_permission_denied
    }
    Text(stringResource(text), color = Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
    if (access != CameraAccess.BROKEN) {
        SecondaryButton(
            stringResource(if (access == CameraAccess.ASK) R.string.scan_permission_allow else R.string.scan_permission_settings),
            actions.allow, container = Color.White, content = DogColors.OnPaper,
        )
    }
}

@Composable
private fun Modes(ui: CameraUi, actions: CameraActions) = Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp)) {
        val names = listOf(
            R.string.scan_mode_single, R.string.scan_mode_batch, R.string.scan_mode_book, R.string.scan_mode_id,
            R.string.tool_slides, R.string.tool_whiteboard,
        )
        ScanMode.entries.forEach { mode ->
            val on = mode == ui.mode
            val view = remember { BringIntoViewRequester() }
            // The strip is wider than the screen; the chosen mode must be on it, also when a tool chose it.
            if (on) LaunchedEffect(Unit) {
                // Not before the strip has been laid out once.
                withFrameNanos {}
                view.bringIntoView()
            }
            Box(
                Modifier.bringIntoViewRequester(view).heightIn(min = 48.dp).selectable(on, role = Role.Tab) { actions.mode(mode) }.padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(names[mode.ordinal]), color = if (on) DogColors.Yellow else Color(0xFFD4DAE1),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun Controls(ui: CameraUi, actions: CameraActions, lastPage: ImageBitmap?, modifier: Modifier = Modifier) = Row(
    modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 8.dp),
    horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
) {
    val import = stringResource(R.string.scan_import)
    Box(
        Modifier.size(48.dp).clip(DogShapes.Main).background(DogColors.DarkPanel)
            .clickable(role = Role.Button, onClick = actions.import).semantics { contentDescription = import },
        contentAlignment = Alignment.Center,
    ) { DogIcon(R.drawable.ic_image, tint = Color.White) }
    val capture = stringResource(R.string.scan_capture)
    val ready = ui.access == CameraAccess.GRANTED && !ui.capturing
    Box(
        Modifier.size(72.dp).alpha(if (ready) 1f else .4f).clip(CircleShape).border(4.dp, Color.White, CircleShape)
            .clickable(ready, role = Role.Button, onClick = actions.capture).semantics { contentDescription = capture }
            .padding(8.dp).clip(CircleShape).background(DogColors.Yellow),
    )
    if (ui.pageCount == 0) {
        Box(Modifier.size(48.dp))
    } else {
        val label = pluralStringResource(R.plurals.scan_view_pages, ui.pageCount, ui.pageCount)
        Box(
            Modifier.size(48.dp).clickable(role = Role.Button, onClick = actions.pages).semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            Picture(lastPage, label, Modifier.size(34.dp, 48.dp).background(Color.White), ContentScale.Crop)
            Box(
                Modifier.align(Alignment.TopEnd).heightIn(min = 18.dp).clip(CircleShape).background(Color.White)
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) { Text("${ui.pageCount}", color = DogColors.OnPaper, style = MaterialTheme.typography.labelSmall) }
        }
    }
}
