package com.dogscan.app.tools

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.dogscan.app.R
import com.dogscan.app.data.DocItem
import com.dogscan.app.data.DocKind
import com.dogscan.app.data.contentHash
import com.dogscan.app.data.createAtomically
import com.dogscan.app.data.extensionForMime
import com.dogscan.app.data.extensionOf
import com.dogscan.app.data.kindOf
import com.dogscan.app.scan.export.PageSize
import com.dogscan.app.scan.export.writePdf
import com.dogscan.app.scan.imaging.importPhoto
import com.dogscan.app.scan.session.newId
import com.dogscan.app.viewer.ViewerDeps
import com.dogscan.office.OfficeException
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.withContext

/** A file as the user gave it, copied to where nothing can change it. */
class GivenFile(val name: String, val kind: DocKind, val file: File)

/** The file needs a password, or the one given is [wrong]. */
class PasswordNeeded(val wrong: Boolean) : Exception()

/** Brings what the user picked into the form all tools work with. */
class Inputs(private val context: Context, private val deps: ViewerDeps, private val folder: File) {
    suspend fun copy(uri: Uri): GivenFile = withContext(deps.io) {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri)
        var name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: uri.lastPathSegment ?: "document"
        name = name.substringAfterLast('/')
        if (kindOf(name) == DocKind.OTHER) extensionForMime(mime)?.let { name = "$name.$it" }
        val target = File(folder, "${newId()}.${extensionOf(name)}").apply { parentFile?.mkdirs() }
        val input = resolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString())
        input.use { from -> target.outputStream().use { from.copyTo(it) } }
        GivenFile(name, kindOf(name, mime), target)
    }

    suspend fun copy(item: DocItem): GivenFile = withContext(deps.io) {
        val target = File(folder, "${newId()}.${extensionOf(item.name)}").apply { parentFile?.mkdirs() }
        deps.documents.localFile(item).copyTo(target)
        GivenFile(item.name, item.kind, target)
    }

    suspend fun open(given: GivenFile, password: String?): ToolSource {
        val id = newId()
        val pdf = File(folder, "$id.pdf")
        var locked = false
        when (given.kind) {
            DocKind.PDF -> locked = withContext(deps.io) { unlock(given.file, pdf, password) }
            DocKind.IMAGE -> withContext(deps.io) {
                val picture = File(folder, "$id.jpg")
                importPhoto({ given.file.inputStream() }, picture)
                writePdf(sequenceOf(picture), PageSize.PICTURE, pdf)
                picture.delete()
            }
            DocKind.WORD, DocKind.EXCEL, DocKind.POWERPOINT, DocKind.TEXT -> {
                convert(given.file, pdf, password)
                locked = password != null
            }
            DocKind.OTHER -> throw ToolException(R.string.error_unsupported)
        }
        val pages = deps.openPdf(pdf)
        if (pages.sizes.isEmpty()) throw ToolException(R.string.error_damaged)
        return ToolSource(id, given.name.substringBeforeLast('.'), given.kind, pdf, pages, locked)
    }

    /** Returns true when a password was needed. */
    private fun unlock(source: File, target: File, password: String?): Boolean {
        val document = try {
            PDDocument.load(source, password.orEmpty(), MemoryUsageSetting.setupTempFileOnly())
        } catch (e: InvalidPasswordException) {
            throw PasswordNeeded(wrong = password != null)
        }
        document.use {
            if (it.isEncrypted) {
                it.isAllSecurityToBeRemoved = true
                it.save(target)
            } else {
                source.copyTo(target, overwrite = true)
            }
        }
        return password != null
    }

    private suspend fun convert(source: File, target: File, password: String?) = try {
        if (password != null) {
            deps.office.convertToPdf(source, target, password)
        } else {
            // The viewer keeps its converted files under the same name, so an open document is ready at once.
            val kept = withContext(deps.io) { File(deps.cacheDir, "converted/${source.contentHash()}.pdf") }
            if (!kept.isFile) kept.createAtomically {
                deps.office.convertToPdf(source, it, null)
                check(it.length() > 0) { "Nothing was converted" }
            }
            withContext(deps.io) { kept.copyTo(target, overwrite = true) }
        }
    } catch (e: OfficeException) {
        throw when (e.reason) {
            OfficeException.Reason.PASSWORD_NEEDED -> PasswordNeeded(false)
            OfficeException.Reason.WRONG_PASSWORD -> PasswordNeeded(true)
            OfficeException.Reason.DAMAGED -> ToolException(R.string.error_damaged)
            OfficeException.Reason.CRASHED -> ToolException(R.string.error_crashed)
        }
    }
}
