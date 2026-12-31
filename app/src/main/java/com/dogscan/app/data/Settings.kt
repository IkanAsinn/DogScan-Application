package com.dogscan.app.data

import android.app.UiModeManager
import android.content.Context
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.dogscan.scan.Look

enum class Appearance { SYSTEM, LIGHT, DARK }

/** What the user chose. */
class Settings(private val context: Context) {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private var savedLook by mutableStateOf(
        store.getString(LOOK, null)?.let { name -> Look.entries.find { it.name == name } } ?: Look.CLEAN,
    )
    private var savedAppearance by mutableStateOf(
        store.getString(APPEARANCE, null)?.let { name -> Appearance.entries.find { it.name == name } } ?: Appearance.SYSTEM,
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

    var appearance: Appearance
        get() = savedAppearance
        set(value) {
            savedAppearance = value
            store.edit { putString(APPEARANCE, value.name) }
            // Also tells the phone, so that the start screen has the right color. Older phones only color the app.
            if (Build.VERSION.SDK_INT >= 31) context.getSystemService(UiModeManager::class.java).setApplicationNightMode(
                when (value) {
                    Appearance.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
                    Appearance.LIGHT -> UiModeManager.MODE_NIGHT_NO
                    Appearance.DARK -> UiModeManager.MODE_NIGHT_YES
                },
            )
        }

    private companion object {
        const val APPEARANCE = "appearance"
        const val LOOK = "look"
        const val AUTO = "auto"
    }
}
