package com.dogscan.app

import android.app.Application
import android.content.Context
import com.dogscan.app.data.DocumentRepository
import com.dogscan.app.data.LocalDocumentRepository
import com.dogscan.app.data.Settings
import com.dogscan.office.LibreOfficeEngine
import com.dogscan.office.OfficeEngine
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Objects that live as long as the app. */
class AppContainer(context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val documents: DocumentRepository by lazy { LocalDocumentRepository(context, scope) }
    val settings by lazy { Settings(context) }
    val office: OfficeEngine by lazy { LibreOfficeEngine(context) }

    init {
        // Unlocked copies of protected files, left behind when the app was killed. The ":office" process never gets here.
        for (name in listOf("protected", "office", "tools")) File(context.cacheDir, name).deleteRecursively()
    }
}

class DogScanApplication : Application() {
    val container by lazy { AppContainer(this) }
}

val Context.container get() = (applicationContext as DogScanApplication).container
