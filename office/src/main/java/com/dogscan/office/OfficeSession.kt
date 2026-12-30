package com.dogscan.office

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import com.dogscan.office.OfficeException.Reason
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.libreoffice.kit.Document
import org.libreoffice.kit.LibreOfficeKit
import org.libreoffice.kit.Office

/** LibreOffice itself, inside the ":office" process. Not thread-safe. */
internal class OfficeSession(private val context: Context) {
    private var password: String? = null
    private var passwordRequests = 0
    private val messages = LinkedBlockingQueue<Pair<Int, String>>()
    private var sheets: Document? = null

    private val office: Office by lazy {
        val home = unpack()
        LibreOfficeKit.putenv("SAL_LOK_OPTIONS=compact_fonts")
        if (!LibreOfficeKit.init(context, home.path)) throw OfficeException(Reason.CRASHED, "LibreOffice did not start")
        Office(LibreOfficeKit.getLibreOfficeKitHandle()).apply {
            setOptionalFeatures(Document.LOK_FEATURE_DOCUMENT_PASSWORD)
            setMessageCallback { type, payload ->
                // LibreOffice waits inside the load call until it gets an answer. No password means: give up.
                if (type == Document.CALLBACK_DOCUMENT_PASSWORD || type == Document.CALLBACK_DOCUMENT_PASSWORD_TO_MODIFY) {
                    setDocumentPassword(payload, if (passwordRequests++ == 0) password else null)
                }
            }
        }
    }

    fun handle(call: Int, args: Bundle): Bundle = Bundle().apply {
        when (call) {
            Call.CONVERT -> convert(args)
            Call.OPEN_SHEETS -> openSheets(args, this)
            Call.RENDER -> putParcelable(Key.BITMAP, render(args))
            Call.CELL -> cell(args, this)
            Call.CLOSE_SHEETS -> closeSheets()
        }
    }

    private fun convert(args: Bundle) {
        closeSheets()
        val target = File(args.getString(Key.TARGET)!!)
        val format = args.getString(Key.FORMAT)!!
        val document = load(args)
        try {
            document.saveAs(target.url, format, if (format == "html") "EmbedImages" else "")
        } finally {
            document.destroy()
        }
        if (target.length() == 0L) throw OfficeException(Reason.DAMAGED, "Nothing was written: ${office.error}")
    }

    private fun load(args: Bundle): Document {
        password = args.getString(Key.PASSWORD)
        passwordRequests = 0
        val document = office.documentLoad(File(args.getString(Key.SOURCE)!!).url)
        if (document != null) return document
        val reason = when {
            passwordRequests == 0 -> Reason.DAMAGED
            password == null -> Reason.PASSWORD_NEEDED
            else -> Reason.WRONG_PASSWORD
        }
        throw OfficeException(reason, "Could not open the file: ${office.error}")
    }

    private fun openSheets(args: Bundle, result: Bundle) {
        closeSheets()
        val document = load(args)
        sheets = document
        document.initializeForRendering()
        document.setMessageCallback { type, payload -> messages.offer(type to payload) }
        val count = document.parts
        result.putStringArray(Key.NAMES, Array(count) { document.getPartName(it) })
        for (sheet in 0 until count) {
            document.part = sheet
            val geometry = JSONObject(document.getCommandValues(GEOMETRY))
            result.putIntArray(Key.COLUMNS + sheet, edges(geometry.getJSONObject("columns"), document.documentWidth))
            result.putIntArray(Key.ROWS + sheet, edges(geometry.getJSONObject("rows"), document.documentHeight))
        }
    }

    private fun closeSheets() {
        sheets?.destroy()
        sheets = null
    }

    private fun openDocument() = sheets ?: throw OfficeException(Reason.CRASHED, "The workbook is no longer open")

    private fun render(args: Bundle): Bitmap {
        val document = openDocument()
        val width = args.getInt(Key.WIDTH)
        val height = args.getInt(Key.HEIGHT)
        @Suppress("DEPRECATION") val area = args.getParcelable<Rect>(Key.AREA)!!
        show(document, args.getInt(Key.SHEET))
        document.setClientZoom(width, height, area.width(), area.height())
        val buffer = ByteBuffer.allocateDirect(width * height * 4)
        document.paintTile(buffer, width, height, area.left, area.top, area.width(), area.height())
        buffer.rewind()
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(buffer) }
    }

    /** LibreOffice tells the address and formula of a cell only when a click moves the cell cursor. */
    private fun cell(args: Bundle, result: Bundle) {
        val document = openDocument()
        show(document, args.getInt(Key.SHEET))
        val x = args.getInt(Key.X)
        val y = args.getInt(Key.Y)
        if (click(document, x, y, result, 400)) return
        // Nothing moved: the cell was already selected. Go somewhere else and come back.
        click(document, document.documentWidth.toInt() + 300, document.documentHeight.toInt() + 300, Bundle(), 1000)
        result.clear()
        click(document, x, y, result, 1000)
    }

    private fun click(document: Document, x: Int, y: Int, result: Bundle, timeoutMs: Long): Boolean {
        messages.clear()
        document.postMouseEvent(Document.MOUSE_EVENT_BUTTON_DOWN, x, y, 1, Document.MOUSE_BUTTON_LEFT, 0)
        document.postMouseEvent(Document.MOUSE_EVENT_BUTTON_UP, x, y, 1, Document.MOUSE_BUTTON_LEFT, 0)
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (!result.containsKey(Key.ADDRESS) || !result.containsKey(Key.CONTENT)) {
            val (type, payload) = messages.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS) ?: return false
            when (type) {
                Document.CALLBACK_CELL_ADDRESS -> result.putString(Key.ADDRESS, payload)
                Document.CALLBACK_CELL_FORMULA -> result.putString(Key.CONTENT, payload)
            }
        }
        return true
    }

    private fun show(document: Document, sheet: Int) {
        if (document.part != sheet) document.part = sheet
    }

    /** Files that LibreOffice needs outside the APK. Unpacked again after every app update. */
    private fun unpack(): File {
        val home = File(context.filesDir, "libreoffice")
        val done = File(home, "version")
        val version = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString()
        if (done.exists() && done.readText() == version) return home
        home.deleteRecursively()
        for (tree in listOf("unpack", "office-extra")) copyAssets(tree, home)
        done.writeText(version)
        return home
    }

    private fun copyAssets(path: String, target: File) {
        val children = context.assets.list(path).orEmpty()
        if (children.isEmpty()) {
            context.assets.open(path).use { input -> target.outputStream().use { input.copyTo(it) } }
        } else {
            target.mkdirs()
            for (child in children) copyAssets("$path/$child", File(target, child))
        }
    }

    private val File.url get() = "file://" + absolutePath.split('/').joinToString("/") { Uri.encode(it) }

    companion object {
        const val GEOMETRY = ".uno:SheetGeometryData?columns=true&rows=true&sizes=true&hidden=true&filtered=true"

        /**
         * LibreOffice packs equal neighbours together: sizes "1280:3 900:1023" means that columns 0 to 3 are 1280 wide
         * and those up to 1023 are 900. Hidden "0:4 1:6 0:1023" hides 5 and 6.
         */
        internal fun edges(axis: JSONObject, end: Long): IntArray {
            val sizes = spans(axis.optString("sizes"))
            val hidden = spans(axis.optString("hidden")) + spans(axis.optString("filtered"))
            val result = ArrayList<Int>()
            var edge = 0L
            var index = 0
            for ((_, last, size) in sizes) {
                while (index <= last && edge < end) {
                    if (hidden.none { it.value == 1 && index > it.before && index <= it.last }) edge += size
                    result += edge.toInt()
                    index++
                }
            }
            return result.toIntArray()
        }

        /** [value] holds for the indexes after [before] up to and including [last]. */
        private data class Span(val before: Int, val last: Int, val value: Int)

        private fun spans(text: String): List<Span> {
            var before = -1
            return text.trim().split(' ').filter { ':' in it }.map { part ->
                val (value, last) = part.split(':').map(String::toInt)
                Span(before, last, value).also { before = last }
            }
        }
    }
}
