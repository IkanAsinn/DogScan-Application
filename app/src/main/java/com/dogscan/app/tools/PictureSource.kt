package com.dogscan.app.tools

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.pm.PackageManager
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.dogscan.app.R
import com.dogscan.app.data.newShareFolder
import com.dogscan.app.data.open
import com.dogscan.app.scan.imaging.importPhoto
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogIcon
import com.dogscan.app.ui.OutlineButton
import com.dogscan.app.ui.PrimaryButton
import com.dogscan.app.ui.ScreenHeader
import com.dogscan.app.viewer.Loading
import java.io.File
import java.io.InputStream
import java.io.Serializable
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A picture the user chose, already upright. [taken] is when it was taken, as far as that is known. */
data class Picture(val path: String, val taken: Long) : Serializable {
    val file get() = File(path)
}

class PictureSource(val gallery: () -> Unit, val camera: () -> Unit, val busy: Boolean)

/** The time the camera wrote into the photo, in the time zone of the phone. */
fun exifTime(photo: InputStream): Long? = runCatching {
    val written = photo.use { ExifInterface(it).getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) } ?: return null
    LocalDateTime.parse(written.trim(), DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss"))
        .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}.getOrNull()

/** Copies a picture into [folder], upright. [fallback] is its time when the picture does not say. */
fun importPicture(open: () -> InputStream, folder: File, fallback: Long): Picture {
    folder.mkdirs()
    val out = File(folder, "${UUID.randomUUID()}.jpg")
    val taken = exifTime(open()) ?: fallback
    importPhoto(open, out)
    return Picture(out.path, taken)
}

/** When the file behind [uri] was last changed, or now when its provider does not tell. */
private fun fileTime(context: Context, uri: Uri): Long = runCatching {
    context.contentResolver.query(uri, null, null, null, null)?.use { row ->
        if (!row.moveToFirst() || row.getColumnIndex(OpenableColumns.DISPLAY_NAME) < 0) return@use null
        // Media providers count in seconds, document providers in milliseconds.
        fun column(name: String, factor: Long) = row.getColumnIndex(name).takeIf { it >= 0 }?.let { row.getLong(it) * factor }
        listOfNotNull(column("datetaken", 1), column("last_modified", 1), column("date_modified", 1000)).firstOrNull { it > 0 }
    }
}.getOrNull() ?: System.currentTimeMillis()

/** Pictures from the gallery, one or [several], or a new photo made with the camera app of the phone. */
@Composable
fun rememberPictureSource(work: ToolWork, several: Boolean, onPictures: (List<Picture>) -> Unit): PictureSource {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    // The camera app may push this app out of memory, so where it writes has to be remembered.
    var pending by rememberSaveable { mutableStateOf<String?>(null) }

    fun take(uris: List<Uri>, done: () -> Unit = {}) {
        if (uris.isEmpty()) return
        busy = true
        scope.launch {
            val app = context.applicationContext
            val pictures = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri ->
                    try {
                        importPicture({ checkNotNull(app.contentResolver.openInputStream(uri)) }, work.folder, fileTime(app, uri))
                    } catch (e: Exception) {
                        null
                    } catch (e: OutOfMemoryError) {
                        null
                    }
                }.also { done() }
            }
            busy = false
            if (pictures.size < uris.size) work.say(R.string.picture_failed)
            if (pictures.isNotEmpty()) onPictures(pictures)
        }
    }

    val one = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { take(listOfNotNull(it)) }
    val many = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { take(it) }
    val capture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val photo = pending?.let(::File) ?: return@rememberLauncherForActivityResult
        pending = null
        if (taken && photo.length() > 0) take(listOf(Uri.fromFile(photo))) { photo.delete() } else photo.delete()
    }

    fun shoot() {
        val photo = File(newShareFolder(context), "photo.jpg")
        pending = photo.path
        try {
            capture.launch(FileProvider.getUriForFile(context, "${context.packageName}.files", photo))
        } catch (e: ActivityNotFoundException) {
            work.say(R.string.picture_no_camera)
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) shoot() else work.say(R.string.picture_camera_denied)
    }
    return PictureSource(
        gallery = {
            val request = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            if (several) many.open(context, request) else one.open(context, request)
        },
        camera = {
            // Android refuses to open the camera app for an app that declares the permission and does not hold it.
            val held = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA)
            if (held == PackageManager.PERMISSION_GRANTED) shoot()
            else permission.launch(Manifest.permission.CAMERA)
        },
        busy = busy,
    )
}

/** The screen of a picture tool before it has a picture. */
@Composable
fun PictureStart(title: String, @DrawableRes icon: Int, text: String, source: PictureSource, onBack: () -> Unit) =
    Column(Modifier.fillMaxSize().background(DogColors.Background)) {
        ScreenHeader(title, null, onBack)
        if (source.busy) {
            Loading()
        } else {
            Column(
                Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            ) {
                DogIcon(icon, size = 48.dp, tint = DogColors.Muted)
                Text(text, color = DogColors.Muted, textAlign = TextAlign.Center)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton(stringResource(R.string.picture_gallery), source.gallery, icon = R.drawable.ic_image)
                    OutlineButton(stringResource(R.string.picture_camera), source.camera, icon = R.drawable.ic_camera)
                }
            }
        }
    }
