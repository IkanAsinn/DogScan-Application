package com.dogscan.app.scan.screens

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dogscan.app.scan.imaging.decodeSampled
import com.dogscan.app.scan.session.Page
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogIcon
import com.dogscan.app.ui.DogShapes
import com.dogscan.app.ui.SecondaryButton
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Renders a page to a file; null when that failed. */
typealias PageLoader = suspend (Page) -> File?

val PanelDark = Color(0xFF1B2129)

val LocalImageDispatcher = staticCompositionLocalOf<CoroutineDispatcher> { Dispatchers.IO }

/** For things with a fixed size: very large system fonts stop growing at [max]. */
@Composable
fun CappedFont(max: Float = 1.3f, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(max)), content)
}

/** The dark counterpart of the ActionBar, for the screens that show a photo. */
@Composable
fun DarkActionBar(
    action: String, onAction: () -> Unit, enabled: Boolean = true, tools: @Composable RowScope.() -> Unit,
) = CappedFont {
    Row(
        Modifier.fillMaxWidth().background(PanelDark).navigationBarsPadding().height(60.dp).padding(start = 8.dp, end = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp), content = tools)
        // White, so that it stands out on the dark bar.
        SecondaryButton(action, onAction, container = Color.White, content = DogColors.OnPaper, enabled = enabled)
    }
}

@Composable
fun DarkToolAction(@DrawableRes icon: Int, text: String, onClick: () -> Unit) = Column(
    Modifier.widthIn(min = 56.dp).height(52.dp).clip(DogShapes.Small).clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 6.dp),
    verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
) {
    DogIcon(icon, size = 20.dp, tint = Color.White)
    Text(text, color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1)
}

/** A small [SegmentedChoice] on dark, only as wide as its words. It looks 36 dp high and takes touches over 44 dp. */
@Composable
fun SmallDarkChoice(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) = CappedFont {
    Row(modifier.drawBehind { pill(DogColors.DarkPanel, 4.dp.toPx(), 8.dp) }.padding(horizontal = 3.dp)) {
        options.forEachIndexed { index, text ->
            val on = index == selected
            Box(
                Modifier.height(44.dp).selectable(on, role = Role.RadioButton) { onSelect(index) }
                    .drawBehind { if (on) pill(DogColors.DarkSelected, 7.dp.toPx(), 6.dp) }.padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) { Text(text, color = Color.White, style = MaterialTheme.typography.labelLarge, maxLines = 1) }
        }
    }
}

private fun DrawScope.pill(color: Color, inset: Float, radius: Dp) = drawRoundRect(
    color, Offset(0f, inset), Size(size.width, size.height - 2 * inset), CornerRadius(radius.toPx()),
)

@Composable
fun rememberPicture(file: File?, maxSide: Int = 1400, decode: (File, Int) -> Bitmap? = ::decodeSampled): ImageBitmap? {
    val dispatcher = LocalImageDispatcher.current
    // The previous picture stays until the next one is ready, so changing a setting does not flash.
    val picture by produceState<ImageBitmap?>(null, file, maxSide) {
        if (file != null) value = withContext(dispatcher) { decode(file, maxSide)?.asImageBitmap() }
    }
    return picture
}

@Composable
fun rememberPageFile(page: Page?, load: PageLoader): File? {
    val file by produceState<File?>(null, page) { if (page != null) value = load(page) }
    return file
}

/** A picture, or a spinner while it is being made. */
@Composable
fun Picture(picture: ImageBitmap?, description: String, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Fit) {
    Box(modifier.semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        if (picture == null) CircularProgressIndicator(color = DogColors.DarkMuted)
        else Image(picture, contentDescription = null, Modifier.fillMaxSize(), contentScale = scale)
    }
}

/** Covers the screen and takes all touches while something slow runs. */
@Composable
fun BusyOverlay(label: String) = Box(
    Modifier.fillMaxSize().background(Color.Black.copy(alpha = .45f)).clickable(enabled = true, onClick = {})
        .semantics { contentDescription = label },
    contentAlignment = Alignment.Center,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        CircularProgressIndicator(color = Color.White)
        Text(label, color = Color.White, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
fun ChoiceDialog(
    title: String, text: String, confirm: String, onConfirm: () -> Unit, dismiss: String, onDismiss: () -> Unit,
    onCancel: () -> Unit = onDismiss,
) = AlertDialog(
    onDismissRequest = onCancel,
    shape = DogShapes.Dialog,
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = { TextButton(onConfirm) { Text(confirm) } },
    dismissButton = { TextButton(onDismiss) { Text(dismiss) } },
)
