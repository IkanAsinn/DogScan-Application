package com.dogscan.app.scan.export

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.dogscan.app.data.newShareFolder
import java.io.File
import kotlinx.serialization.Serializable

@Serializable
data class ExportOptions(
    val name: String = "",
    val format: Format = Format.PDF,
    val imageType: ImageType = ImageType.JPG,
    val searchable: Boolean = true,
    val pageSize: PageSize = PageSize.A4,
) {
    enum class Format(val mime: String, val extension: String) {
        PDF("application/pdf", "pdf"), IMAGES("image/*", ""), ZIP("application/zip", "zip")
    }
}

/** Turns rendered pages into files. [pictures] renders lazily, one page at a time. All calls block. */
class Exporter(private val context: Context, private val reader: TextReader) {
    /** Builds the PDF or ZIP in [folder]. Returns the file and the recognized text. */
    fun document(options: ExportOptions, pictures: Sequence<File>, count: Int, folder: File): Pair<File, String> {
        val out = File(folder, "${options.name}.${options.format.extension}")
        var text = ""
        if (options.format == ExportOptions.Format.PDF) {
            text = writePdf(pictures, options.pageSize, out, reader.takeIf { options.searchable })
        } else {
            writeZip(pictures, count, options.name, options.imageType, out)
        }
        return out to text
    }

    fun copyTo(file: File, target: Uri) {
        checkNotNull(context.contentResolver.openOutputStream(target, "wt")).use { out -> file.inputStream().use { it.copyTo(out) } }
    }

    fun saveToGallery(options: ExportOptions, pictures: Sequence<File>, count: Int) =
        saveToGallery(options.imageType, pictures) { index, _ -> imageName(options.name, options.imageType, index, count) }

    /** Pictures/DogScan in the phone's gallery. */
    fun saveToGallery(type: ImageType, pictures: Sequence<File>, nameOf: (Int, File) -> String) {
        val temp = File(context.cacheDir, "gallery.tmp")
        val resolver = context.contentResolver
        pictures.forEachIndexed { index, picture ->
            writeImage(picture, type, temp)
            val name = nameOf(index, picture)
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, type.mime)
                if (Build.VERSION.SDK_INT >= 29) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$ALBUM")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                } else {
                    @Suppress("DEPRECATION")
                    val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), ALBUM)
                    folder.mkdirs()
                    var target = File(folder, name)
                    var number = 2
                    while (target.exists()) target = File(folder, "${name.substringBeforeLast('.')} (${number++}).${type.extension}")
                    put(MediaStore.MediaColumns.DATA, target.path)
                }
            }
            val uri = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
            try {
                copyTo(temp, uri)
                if (Build.VERSION.SDK_INT >= 29) {
                    resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                }
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        }
        temp.delete()
    }

    fun shareImages(options: ExportOptions, pictures: Sequence<File>, count: Int, folder: File): List<File> =
        pictures.mapIndexed { index, picture ->
            File(folder, imageName(options.name, options.imageType, index, count)).also { writeImage(picture, options.imageType, it) }
        }.toList()

    fun shareIntent(files: List<File>, mime: String): Intent {
        val uris = ArrayList(files.map { FileProvider.getUriForFile(context, "${context.packageName}.files", it) })
        val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        send.type = mime
        send.clipData = ClipData.newRawUri(null, uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(send, null)
    }

    fun shareFolder() = newShareFolder(context)

    /** For a file that is copied to the place the user chose. */
    fun saveFolder() = File(context.cacheDir, "export").apply {
        deleteRecursively()
        mkdirs()
    }

    private companion object {
        const val ALBUM = "DogScan"
    }
}
