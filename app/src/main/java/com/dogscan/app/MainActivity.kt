package com.dogscan.app

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.os.BundleCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.dogscan.app.data.Appearance
import com.dogscan.app.ui.DogScanTheme

class MainActivity : ComponentActivity() {
    private var incoming by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        // DogScanApp sets the color of the icons for each screen.
        val bars = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        if (savedInstanceState == null) take(intent)
        else incoming = BundleCompat.getParcelable(savedInstanceState, INCOMING, Uri::class.java)
        setContent {
            val night = when (container.settings.appearance) {
                Appearance.SYSTEM -> isSystemInDarkTheme()
                Appearance.LIGHT -> false
                Appearance.DARK -> true
            }
            DogScanTheme(night) { DogScanApp(incoming, onIncomingOpened = { incoming = null }) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    /** A file that is still being opened when the screen turns is opened again. */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putParcelable(INCOMING, incoming)
    }

    private fun take(intent: Intent) {
        if (intent.action == Intent.ACTION_VIEW) incoming = intent.data
    }

    private companion object {
        const val INCOMING = "incoming"
    }
}
