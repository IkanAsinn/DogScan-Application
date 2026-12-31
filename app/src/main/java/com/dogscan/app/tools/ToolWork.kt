package com.dogscan.app.tools

import androidx.annotation.StringRes
import com.dogscan.app.data.DocKind
import com.dogscan.app.scan.export.ImageType
import com.dogscan.app.scan.export.TextReader
import com.dogscan.app.viewer.PageDocument
import java.io.File

/**
 * A file the user gave to a tool, always as a PDF without protection: pictures and Office files are converted first.
 * [name] has no extension. [pages] draws the pages of [pdf]. [wasLocked] when a password was needed to open it.
 */
class ToolSource(
    val id: String, val name: String, val kind: DocKind, val pdf: File, val pages: PageDocument, val wasLocked: Boolean = false,
)

/** What a tool made. [note] is a short line for the result screen, for example how much smaller the file became. */
sealed interface ToolResult {
    val note: String?

    /** One file. The user chooses its name and where it goes. [file] has the right extension already. */
    class Document(val file: File, override val note: String? = null) : ToolResult

    /** Pictures for the gallery, as files of the given [type]. [numbers] go into their names, for example those of the pages. */
    class Pictures(
        val files: List<File>, val type: ImageType, override val note: String? = null,
        val numbers: List<Int> = files.indices.map { it + 1 },
    ) : ToolResult
}

fun interface Progress {
    /** [done] of [total] steps are finished. */
    fun at(done: Int, total: Int)
}

/** A failure with a message for the user. Anything else that is thrown shows a general one. */
class ToolException(@param:StringRes val text: Int) : Exception()

/** What the host of the tools does for each of them. */
interface ToolWork {
    /** For results and temporary files. Deleted when the tool is closed. */
    val folder: File

    /** Recognizes the text in a picture file, on the phone. Blocks. */
    val reader: TextReader

    /** True while a job runs; the host covers the screen then. */
    val busy: Boolean

    /**
     * Runs [job] away from the main thread, one at a time, and shows its result, to be saved or shared.
     * A null result means that there is nothing to show. When it fails the user is told and stays on the tool's screen.
     */
    fun run(job: suspend (Progress) -> ToolResult?)

    /** Shows a short message. */
    fun say(@StringRes text: Int)
}
