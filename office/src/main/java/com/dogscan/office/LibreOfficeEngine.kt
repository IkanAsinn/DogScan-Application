package com.dogscan.office

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Bundle
import android.os.DeadObjectException
import android.os.IBinder
import android.os.Parcel
import com.dogscan.office.OfficeException.Reason
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Talks to [OfficeService]. One call at a time; calls wait for each other. */
class LibreOfficeEngine(context: Context) : OfficeEngine {
    private val context = context.applicationContext
    private val mutex = Mutex()
    private val background = CoroutineScope(Dispatchers.Main.immediate)
    private var connection: Connection? = null
    private var openSheets: Sheets? = null
    private var idle: Job? = null

    private class Connection : ServiceConnection {
        val binder = CompletableDeferred<IBinder>()
        @Volatile var alive = true
        override fun onServiceConnected(name: ComponentName, service: IBinder) { binder.complete(service) }
        override fun onServiceDisconnected(name: ComponentName) { alive = false }
        override fun onBindingDied(name: ComponentName) { alive = false }
    }

    override suspend fun convertToPdf(source: File, target: File, password: String?) = convert(source, target, "pdf", password)

    override suspend fun convertToHtml(source: File, target: File, password: String?) = convert(source, target, "html", password)

    override suspend fun openSheets(source: File, password: String?): SheetDocument = mutex.withLock {
        Sheets(loadSheets(source, password), source, password).also { openSheets = it }
    }

    private suspend fun loadSheets(source: File, password: String?): List<Sheet> = withPlainName(source) { file ->
        openSheets = null
        // The edges of every row can be more than one call may carry, so they come in a file.
        val geometry = File(file.parentFile, "geometry")
        call(Call.OPEN_SHEETS, slow = true) {
            putString(Key.SOURCE, file.path)
            putString(Key.PASSWORD, password)
            putString(Key.TARGET, geometry.path)
        }
        withContext(Dispatchers.IO) { readSheets(geometry) }
    }

    private suspend fun convert(source: File, target: File, format: String, password: String?) = mutex.withLock {
        withPlainName(source) { file ->
            // Written next to the target first, so that a stopped conversion never leaves half a file behind.
            val part = File(target.absoluteFile.parentFile!!.apply { mkdirs() }, "${UUID.randomUUID()}.$format")
            openSheets = null
            try {
                call(Call.CONVERT, slow = true) {
                    putString(Key.SOURCE, file.path)
                    putString(Key.TARGET, part.path)
                    putString(Key.FORMAT, format)
                    putString(Key.PASSWORD, password)
                }
                if (!part.renameTo(target)) throw OfficeException(Reason.DAMAGED, "Cannot write $target")
            } finally {
                part.delete()
            }
        }
    }

    /** LibreOffice locks and names things after the file, so it gets a copy in a folder of its own. CSV becomes a workbook. */
    private suspend fun <T> withPlainName(source: File, block: suspend (File) -> T): T {
        val folder = File(context.cacheDir, "office/${UUID.randomUUID()}")
        try {
            val copy = withContext(Dispatchers.IO) {
                folder.mkdirs()
                when (val type = source.extension.lowercase()) {
                    "csv", "tsv" -> csvToXlsx(source, File(folder, "document.xlsx"))
                    else -> source.copyTo(File(folder, "document." + type.ifEmpty { "bin" }))
                }
            }
            return block(copy)
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { folder.deleteRecursively() }
        }
    }

    /** [slow] calls stop LibreOffice when they are cancelled: there is no other way to interrupt it. */
    private suspend fun call(code: Int, slow: Boolean = false, fill: Bundle.() -> Unit): Bundle {
        idle?.cancel()
        val binder = connect()
        try {
            val result = coroutineScope {
                val reply = async(Dispatchers.IO) { binder.send(code, Bundle().apply(fill)) }
                try {
                    reply.await()
                } catch (e: CancellationException) {
                    if (slow) stop(binder)
                    throw e
                }
            }
            result.getString(Key.ERROR)?.let { throw OfficeException(Reason.valueOf(it), result.getString(Key.MESSAGE).orEmpty()) }
            return result
        } catch (e: DeadObjectException) {
            disconnect()
            throw OfficeException(Reason.CRASHED, "LibreOffice stopped", e)
        } finally {
            idle = background.launch {
                delay(IDLE_MS)
                if (openSheets == null) disconnect()
            }
        }
    }

    private fun IBinder.send(code: Int, args: Bundle): Bundle {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeBundle(args)
            transact(code, data, reply, 0)
            return reply.readBundle(Bitmap::class.java.classLoader) ?: throw DeadObjectException()
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private fun stop(binder: IBinder) {
        val data = Parcel.obtain()
        try {
            binder.transact(Call.STOP, data, null, IBinder.FLAG_ONEWAY)
        } catch (_: DeadObjectException) {
            // Stopped already.
        }
        data.recycle()
        disconnect()
    }

    private suspend fun connect(): IBinder {
        connection?.takeIf { it.alive }?.let { return it.binder.await() }
        disconnect()
        val fresh = Connection()
        val bound = context.bindService(Intent(context, OfficeService::class.java), fresh, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)
        connection = fresh
        if (!bound) {
            disconnect()
            throw OfficeException(Reason.CRASHED, "LibreOffice did not start")
        }
        return fresh.binder.await()
    }

    private fun disconnect() {
        try {
            connection?.let(context::unbindService)
        } catch (_: IllegalArgumentException) {
            // Was never bound.
        }
        connection = null
        openSheets = null
    }

    private inner class Sheets(
        override val sheets: List<Sheet>, private val source: File, private val password: String?,
    ) : SheetDocument {
        private var closed = false

        override suspend fun render(sheet: Int, area: Rect, width: Int, height: Int): Bitmap = whenOpen {
            val result = call(Call.RENDER) {
                putInt(Key.SHEET, sheet)
                putParcelable(Key.AREA, area)
                putInt(Key.WIDTH, width)
                putInt(Key.HEIGHT, height)
            }
            @Suppress("DEPRECATION") result.getParcelable<Bitmap>(Key.BITMAP)!!
        }

        override suspend fun cellAt(sheet: Int, x: Int, y: Int): Cell = whenOpen {
            val column = sheets[sheet].columns.indexOfFirst { x < it }.coerceAtLeast(0)
            val row = sheets[sheet].rows.indexOfFirst { y < it }.coerceAtLeast(0)
            val result = call(Call.CELL) {
                putInt(Key.SHEET, sheet)
                putInt(Key.X, x)
                putInt(Key.Y, y)
            }
            // A merged area comes as "A1:F1"; like Excel, only its first cell is named.
            val address = result.getString(Key.ADDRESS)?.substringBefore(':') ?: (columnName(column) + (row + 1))
            val (c, r) = cellIndex(address) ?: (column to row)
            Cell(address, c, r, withoutTextMark(result.getString(Key.CONTENT).orEmpty()))
        }

        override suspend fun close() = mutex.withLock {
            closed = true
            if (openSheets === this) {
                openSheets = null
                call(Call.CLOSE_SHEETS) {}
            }
        }

        /** Opens the workbook again when another file took its place or LibreOffice was stopped, but only once per call. */
        private suspend fun <T> whenOpen(block: suspend () -> T): T = mutex.withLock {
            check(!closed) { "The workbook is closed" }
            if (openSheets === this) {
                try {
                    return@withLock block()
                } catch (e: OfficeException) {
                    if (e.reason != Reason.CRASHED) throw e
                }
            }
            val again = loadSheets(source, password)
            val same = again.size == sheets.size &&
                again.zip(sheets).all { (new, old) -> new.columns.contentEquals(old.columns) && new.rows.contentEquals(old.rows) }
            if (!same) throw OfficeException(Reason.CRASHED, "The workbook has changed")
            openSheets = this
            block()
        }
    }

    companion object {
        private const val IDLE_MS = 120_000L
    }
}

/** LibreOffice puts an apostrophe before a text that looks like a number or date. Excel does not show it. */
internal fun withoutTextMark(content: String) = if (TEXT_MARK.matches(content)) content.drop(1) else content

private val TEXT_MARK = Regex("'[-+0-9.,/:% ]*[0-9][-+0-9.,/:% ]*")

/** "D8" is column 3, row 7. */
internal fun cellIndex(address: String): Pair<Int, Int>? {
    val match = Regex("([A-Z]+)([0-9]+)").matchEntire(address) ?: return null
    val (letters, digits) = match.destructured
    return letters.fold(0) { n, c -> n * 26 + (c - 'A' + 1) } - 1 to digits.toInt() - 1
}

/** 0 is A, 26 is AA. */
fun columnName(index: Int): String {
    var n = index
    var name = ""
    do {
        name = ('A' + n % 26).toString() + name
        n = n / 26 - 1
    } while (n >= 0)
    return name
}
