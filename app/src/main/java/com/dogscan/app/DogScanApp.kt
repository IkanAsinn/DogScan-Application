package com.dogscan.app

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.dogscan.app.library.LibraryScreen
import com.dogscan.app.scan.DARK_SCREENS
import com.dogscan.app.scan.scanGraph
import com.dogscan.app.viewer.ViewerScreen
import kotlinx.coroutines.CancellationException

object Routes {
    const val LIBRARY = "library"
    const val SCAN = "scan"
    fun viewer(documentId: String) = "viewer/${Uri.encode(documentId)}"
}

/** Does [action] only while [entry] is on screen, so that a quick second tap does not go one screen too far. */
fun NavController.ifOn(entry: NavBackStackEntry, action: NavController.() -> Unit) {
    if (currentBackStackEntry?.id == entry.id) action()
}

/** Light icons on dark screens, dark icons on the others. */
@Composable
private fun DarkSystemBars(dark: Boolean) {
    val view = LocalView.current
    val window = LocalActivity.current?.window ?: return
    SideEffect {
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
}

@Composable
fun DogScanApp(incoming: Uri?, onIncomingOpened: () -> Unit) {
    val nav = rememberNavController()
    val context = LocalContext.current
    LaunchedEffect(incoming) {
        val uri = incoming ?: return@LaunchedEffect
        try {
            nav.navigate(Routes.viewer(context.container.documents.open(uri).id))
        } catch (e: CancellationException) {
            // The screen was turned or another file came in. Neither is a failure.
            throw e
        } catch (e: Exception) {
            Toast.makeText(context, R.string.cannot_open, Toast.LENGTH_LONG).show()
        }
        onIncomingOpened()
    }
    val shown by nav.currentBackStackEntryAsState()
    DarkSystemBars(shown?.destination?.route in DARK_SCREENS)
    NavHost(nav, startDestination = Routes.LIBRARY) {
        composable(Routes.LIBRARY) { entry ->
            LibraryScreen(
                onOpen = { nav.ifOn(entry) { navigate(Routes.viewer(it.id)) } },
                onScan = { nav.ifOn(entry) { navigate(Routes.SCAN) } },
            )
        }
        composable("viewer/{id}") { entry ->
            ViewerScreen(entry.arguments?.getString("id").orEmpty(), onBack = { nav.ifOn(entry) { popBackStack() } })
        }
        // Leaves the whole scan flow, then opens the saved document when there is one.
        scanGraph(nav, onFinish = { saved ->
            nav.popBackStack(Routes.LIBRARY, inclusive = false)
            if (saved != null) nav.navigate(Routes.viewer(saved.id))
        })
    }
}
