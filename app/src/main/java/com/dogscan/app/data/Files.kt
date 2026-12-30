package com.dogscan.app.data

import android.util.AtomicFile
import java.io.File
import java.security.MessageDigest

/** Writes through a temporary file, so a crash never leaves half a file behind. */
fun File.writeAtomically(text: String) {
    parentFile?.mkdirs()
    val file = AtomicFile(this)
    val stream = file.startWrite()
    try {
        stream.write(text.toByteArray())
        file.finishWrite(stream)
    } catch (e: Exception) {
        file.failWrite(stream)
        throw e
    }
}

/** Lets [write] fill a temporary file that becomes [this] only when it succeeded. */
inline fun File.createAtomically(write: (File) -> Unit): File {
    parentFile?.mkdirs()
    val part = File.createTempFile("part", ".$extension", parentFile)
    try {
        write(part)
        check(part.renameTo(this)) { "Cannot write $this" }
    } finally {
        part.delete()
    }
    return this
}

fun hashOf(text: String): String = MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).toHex()

/** Identifies a file by what is in it, so a converted copy is reused only for the same content. */
fun File.contentHash(): String {
    val digest = MessageDigest.getInstance("SHA-1")
    inputStream().use { input ->
        val buffer = ByteArray(1 shl 16)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest().toHex()
}

private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
