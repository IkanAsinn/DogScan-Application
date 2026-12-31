package com.dogscan.app.scan.export

import android.graphics.BitmapFactory
import android.graphics.Bitmap
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class ImageType(val extension: String, val mime: String) { JPG("jpg", "image/jpeg"), PNG("png", "image/png") }

/** A name the file system accepts. */
fun safeName(name: String, fallback: String) =
    name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").trim().trim('.').take(100).trim().ifEmpty { fallback }

fun imageName(name: String, type: ImageType, index: Int, count: Int) =
    if (count == 1) "$name.${type.extension}" else "$name ${index + 1}.${type.extension}"

/** Writes a picture file in the wanted [type]. */
fun writeImage(picture: File, type: ImageType, out: File) {
    if (picture.extension == type.extension || type == ImageType.JPG) {
        picture.copyTo(out, overwrite = true)
        return
    }
    val bitmap = checkNotNull(BitmapFactory.decodeFile(picture.path))
    out.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    bitmap.recycle()
}

/** One entry per picture, converted one at a time. */
fun writeZip(pictures: Sequence<File>, count: Int, name: String, type: ImageType, out: File) {
    val temp = File(out.path + ".page")
    ZipOutputStream(out.outputStream().buffered()).use { zip ->
        pictures.forEachIndexed { index, picture ->
            writeImage(picture, type, temp)
            zip.putNextEntry(ZipEntry(imageName(name, type, index, count)))
            temp.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
        }
    }
    temp.delete()
}
