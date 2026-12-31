package com.dogscan.app.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.dogscan.scan.Look

/** What the user chose for new scans. */
class Settings(context: Context) {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private var savedLook by mutableStateOf(
        store.getString(LOOK, null)?.let { name -> Look.entries.find { it.name == name } } ?: Look.CLEAN,
    )
    private var savedAuto by mutableStateOf(store.getBoolean(AUTO, true))

    /** The filter new pages start with. */
    var look: Look
        get() = savedLook
        set(value) {
            savedLook = value
            store.edit { putString(LOOK, value.name) }
        }

    var autoCapture: Boolean
        get() = savedAuto
        set(value) {
            savedAuto = value
            store.edit { putBoolean(AUTO, value) }
        }

    private companion object {
        const val LOOK = "look"
        const val AUTO = "auto"
    }
}
