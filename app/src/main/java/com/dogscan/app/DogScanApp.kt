package com.dogscan.app

import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.dogscan.app.library.LibraryScreen
import com.dogscan.app.scan.scanGraph
import com.dogscan.app.viewer.ViewerScreen

object Routes {
    const val LIBRARY = "library"
    const val SCAN = "scan"
    fun viewer(documentId: String) = "viewer/${Uri.encode(documentId)}"
}

@Composable
fun DogScanApp(incoming: Uri?, onIncomingOpened: () -> Unit) {
    val nav = rememberNavController()
    val context = LocalContext.current
    LaunchedEffect(incoming) {
        val uri = incoming ?: return@LaunchedEffect
        runCatching { context.container.documents.open(uri) }
            .onSuccess { nav.navigate(Routes.viewer(it.id)) }
            .onFailure { Toast.makeText(context, R.string.cannot_open, Toast.LENGTH_LONG).show() }
        onIncomingOpened()
    }
    NavHost(nav, startDestination = Routes.LIBRARY) {
        composable(Routes.LIBRARY) {
            LibraryScreen(onOpen = { nav.navigate(Routes.viewer(it.id)) }, onScan = { nav.navigate(Routes.SCAN) })
        }
        composable("viewer/{id}") { entry ->
            ViewerScreen(entry.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() })
        }
        // Leaves the whole scan flow, then opens the saved document when there is one.
        scanGraph(nav, onFinish = { saved ->
            nav.popBackStack(Routes.LIBRARY, inclusive = false)
            if (saved != null) nav.navigate(Routes.viewer(saved.id))
        })
    }
}
