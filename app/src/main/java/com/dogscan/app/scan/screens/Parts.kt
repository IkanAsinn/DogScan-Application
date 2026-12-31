package com.dogscan.app.scan.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dogscan.app.scan.imaging.decodeSampled
import com.dogscan.app.scan.session.Page
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogShapes
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Renders a page to a file; null when that failed. */
typealias PageLoader = suspend (Page) -> File?

val PanelDark = Color(0xFF1B2129)

val LocalImageDispatcher = staticCompositionLocalOf<CoroutineDispatcher> { Dispatchers.IO }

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
        if (picture == null) CircularProgressIndicator(color = DogColors.Yellow)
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
        CircularProgressIndicator(color = DogColors.Yellow)
        Text(label, color = Color.White, fontWeight = FontWeight.SemiBold)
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
