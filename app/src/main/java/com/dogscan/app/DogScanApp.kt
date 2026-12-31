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
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.dogscan.app.library.AboutScreen
import com.dogscan.app.library.LibraryScreen
import com.dogscan.app.scan.DARK_SCREENS
import com.dogscan.app.scan.scanGraph
import com.dogscan.app.scan.session.ScanMode
import com.dogscan.app.tools.Tool
import com.dogscan.app.tools.ToolHost
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.SlidingNavHost
import com.dogscan.app.viewer.ViewerScreen
import kotlinx.coroutines.CancellationException

object Routes {
    const val LIBRARY = "library"
    const val ABOUT = "about"
    const val SCAN = "scan?mode={mode}&import={import}"
    fun scan(mode: ScanMode = ScanMode.SINGLE, import: Boolean = false) = "scan?mode=$mode&import=$import"
    fun viewer(documentId: String) = "viewer/${Uri.encode(documentId)}"
    fun tool(tool: Tool, documentId: String? = null) = "tool/$tool" + documentId?.let { "?document=${Uri.encode(it)}" }.orEmpty()
}

/** Some tools are ways to start a scan. */
private fun routeOf(tool: Tool) = when (tool) {
    Tool.ID_CARDS -> Routes.scan(ScanMode.ID_CARD)
    Tool.BOOK -> Routes.scan(ScanMode.BOOK)
    Tool.SLIDES -> Routes.scan(ScanMode.SLIDES)
    Tool.WHITEBOARD -> Routes.scan(ScanMode.WHITEBOARD)
    Tool.IMPORT_IMAGES -> Routes.scan(ScanMode.BATCH, import = true)
    else -> Routes.tool(tool)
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
    DarkSystemBars(DogColors.night || shown?.destination?.route in DARK_SCREENS)
    SlidingNavHost(nav, Routes.LIBRARY) {
        composable(Routes.LIBRARY) { entry ->
            LibraryScreen(
                onOpen = { nav.ifOn(entry) { navigate(Routes.viewer(it.id)) } },
                onScan = { nav.ifOn(entry) { navigate(Routes.scan()) } },
                onTool = { nav.ifOn(entry) { navigate(routeOf(it)) } },
                onAbout = { nav.ifOn(entry) { navigate(Routes.ABOUT) } },
            )
        }
        composable(Routes.ABOUT) { entry -> AboutScreen { nav.ifOn(entry) { popBackStack() } } }
        composable("viewer/{id}") { entry ->
            val id = entry.arguments?.getString("id").orEmpty()
            ViewerScreen(
                id, onBack = { nav.ifOn(entry) { popBackStack() } },
                onTool = { nav.ifOn(entry) { navigate(Routes.tool(it, id)) } },
            )
        }
        composable("tool/{tool}?document={document}", listOf(navArgument("document") { nullable = true })) { entry ->
            ToolHost(
                Tool.valueOf(entry.arguments?.getString("tool").orEmpty()), entry.arguments?.getString("document"),
                onBack = { nav.ifOn(entry) { popBackStack() } },
                onOpen = { saved ->
                    nav.ifOn(entry) { navigate(Routes.viewer(saved.id)) { popUpTo(Routes.LIBRARY) } }
                },
            )
        }
        // Leaves the whole scan flow, then opens the saved document when there is one.
        scanGraph(nav, onFinish = { saved ->
            nav.popBackStack(Routes.LIBRARY, inclusive = false)
            if (saved != null) nav.navigate(Routes.viewer(saved.id))
        })
    }
}
