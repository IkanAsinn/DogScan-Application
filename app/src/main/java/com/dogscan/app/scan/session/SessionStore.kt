package com.dogscan.app.scan.session

import java.io.File
import kotlinx.serialization.json.Json

/** Scans in progress live in [root]/<id>/ so that nothing is lost when the process dies. */
class SessionStore(private val root: File) {
    private val json = Json { ignoreUnknownKeys = true }

    fun folder(id: String) = File(root, id).apply { mkdirs() }

    fun save(session: ScanSession) {
        val target = File(folder(session.id), FILE)
        // Written aside and renamed, so a crash never leaves half a file.
        val temp = File(target.path + ".tmp")
        temp.writeText(json.encodeToString(ScanSession.serializer(), session))
        check(temp.renameTo(target)) { "Cannot save the scan" }
    }

    fun load(id: String): ScanSession? = runCatching {
        json.decodeFromString(ScanSession.serializer(), File(File(root, id), FILE).readText())
    }.getOrNull()?.let { session ->
        // A page whose photo vanished cannot be rendered any more.
        session.copy(pages = session.pages.filter { page -> page.shots.all { File(File(root, id), it.photo).exists() } })
    }

    /** The newest scan that has pages. Empty leftovers are removed. */
    fun unfinished(): ScanSession? = root.listFiles().orEmpty()
        .sortedByDescending { File(it, FILE).lastModified() }
        .mapNotNull { folder -> load(folder.name).also { if (it == null || it.pages.isEmpty()) folder.deleteRecursively() } }
        .firstOrNull { it.pages.isNotEmpty() }

    fun delete(id: String) {
        File(root, id).deleteRecursively()
    }

    private companion object {
        const val FILE = "session.json"
    }
}
