package com.dogscan.office

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import android.util.Log
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/** Runs LibreOffice in the ":office" process, one call at a time. See [LibreOfficeEngine] for the other side. */
class OfficeService : Service() {
    // LibreOffice wants all calls from the thread that started it.
    private val thread = Executors.newSingleThreadExecutor { Thread(null, it, "LibreOffice", 8L shl 20) }
    private val session by lazy { OfficeSession(this) }

    private val binder = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code !in Call.CONVERT..Call.STOP) return super.onTransact(code, data, reply, flags)
            if (code == Call.STOP) Process.killProcess(Process.myPid())
            val args = data.readBundle(javaClass.classLoader) ?: Bundle.EMPTY
            val result = try {
                thread.submit(Callable { session.handle(code, args) }).get()
            } catch (e: ExecutionException) {
                val cause = e.cause
                Log.w("OfficeService", "Call $code failed", cause)
                Bundle().apply {
                    putString(Key.ERROR, ((cause as? OfficeException)?.reason ?: OfficeException.Reason.DAMAGED).name)
                    putString(Key.MESSAGE, cause?.message ?: cause.toString())
                }
            }
            reply?.writeBundle(result)
            return true
        }
    }

    override fun onBind(intent: Intent): IBinder = binder

    /** LibreOffice cannot be started twice in one process, and this gives back several hundred MB. */
    override fun onDestroy() = Process.killProcess(Process.myPid())
}

internal object Call {
    const val CONVERT = IBinder.FIRST_CALL_TRANSACTION
    const val OPEN_SHEETS = CONVERT + 1
    const val RENDER = CONVERT + 2
    const val CELL = CONVERT + 3
    const val CLOSE_SHEETS = CONVERT + 4
    const val STOP = CONVERT + 5
}

internal object Key {
    const val ERROR = "error"
    const val MESSAGE = "message"
    const val SOURCE = "source"
    const val TARGET = "target"
    const val FORMAT = "format"
    const val PASSWORD = "password"
    const val NAMES = "names"
    const val COLUMNS = "columns" // + sheet index
    const val ROWS = "rows" // + sheet index
    const val SHEET = "sheet"
    const val AREA = "area"
    const val WIDTH = "width"
    const val HEIGHT = "height"
    const val BITMAP = "bitmap"
    const val X = "x"
    const val Y = "y"
    const val ADDRESS = "address"
    const val COLUMN = "column"
    const val ROW = "row"
    const val CONTENT = "content"
}
