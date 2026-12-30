package com.dogscan.app.scan

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import androidx.navigation.navigation
import com.dogscan.app.R
import com.dogscan.app.Routes
import com.dogscan.app.container
import com.dogscan.app.data.DocItem
import com.dogscan.app.scan.export.Exporter
import com.dogscan.app.scan.export.MlKitTextReader
import com.dogscan.app.scan.imaging.OpenCvImaging
import com.dogscan.app.scan.screens.BusyOverlay
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

private const val CAMERA = "scan/camera"
private const val TWO_SHOTS = "scan/two"
private const val PAGES = "scan/pages"
private const val EXPORT = "scan/export"

/** Camera, crop, lighting, pages and export. [onFinish] gets the saved PDF, or null when the user left or saved images. */
fun NavGraphBuilder.scanGraph(nav: NavController, onFinish: (DocItem?) -> Unit) =
    navigation(startDestination = CAMERA, route = Routes.SCAN) {
        fun screen(route: String, content: @Composable (ScanViewModel, NavBackStackEntry) -> Unit) =
            composable(route, arguments = arguments(route)) { entry ->
                val vm = scanViewModel(nav, entry)
                Steps(vm, nav, onFinish)
                content(vm, entry)
                if (vm.busy) {
                    val pages = vm.progress
                    BusyOverlay(
                        if (pages == null) stringResource(R.string.scan_working)
                        else stringResource(R.string.scan_working_page, pages.first, pages.second),
                    )
                }
            }

        screen(CAMERA) { vm, _ -> CameraRoute(vm, onTwoShots = { nav.navigate(TWO_SHOTS) }, onPages = { nav.navigate(PAGES) }, onClose = { onFinish(null) }) }
        screen(TWO_SHOTS) { vm, _ -> TwoShotRoute(vm, onBack = { nav.popBackStack() }) }
        screen("scan/crop/{page}/{shot}?fresh={fresh}") { vm, entry ->
            val pageId = entry.arguments?.getString("page").orEmpty()
            val shot = entry.arguments?.getInt("shot") ?: 0
            CropRoute(
                vm, pageId, shot,
                onBack = {
                    // Going back from a picture just taken means taking it again.
                    if (entry.arguments?.getBoolean("fresh") == true && shot == 0) vm.delete(pageId)
                    nav.popBackStack()
                },
                onNext = { lastShot -> nav.navigate(if (lastShot) "scan/light/$pageId" else "scan/crop/$pageId/${shot + 1}") },
            )
        }
        screen("scan/light/{page}") { vm, entry ->
            LightRoute(vm, entry.arguments?.getString("page").orEmpty(), onBack = { nav.popBackStack() }, onDone = { nav.showPages() })
        }
        screen(PAGES) { vm, _ ->
            PagesRoute(
                vm,
                onBack = { nav.popBackStack(CAMERA, inclusive = false) },
                onOpen = { nav.navigate("scan/crop/$it/0") },
                onExport = { nav.navigate(EXPORT) },
            )
        }
        screen(EXPORT) { vm, _ -> ExportRoute(vm, onBack = { nav.popBackStack() }) }
    }

private fun arguments(route: String) = if (!route.startsWith("scan/crop")) emptyList() else listOf(
    navArgument("shot") { type = NavType.IntType },
    navArgument("fresh") { type = NavType.BoolType; defaultValue = false },
)

private fun NavController.showPages() = navigate(PAGES) { popUpTo(CAMERA) }

/** One ViewModel for the whole flow, so it lives as long as the scan graph. */
@Composable
private fun scanViewModel(nav: NavController, entry: NavBackStackEntry): ScanViewModel {
    val graph = remember(entry) { nav.getBackStackEntry(Routes.SCAN) }
    val context = LocalContext.current.applicationContext
    return viewModel(
        graph,
        factory = viewModelFactory {
            initializer {
                PDFBoxResourceLoader.init(context)
                ScanViewModel(
                    createSavedStateHandle(), ScanViewModel.sessions(context), OpenCvImaging.get(context),
                    Exporter(context, MlKitTextReader()), context.container.documents,
                )
            }
        },
    )
}

/** Carries out what the ViewModel asks for next. */
@Composable
private fun Steps(vm: ScanViewModel, nav: NavController, onFinish: (DocItem?) -> Unit) {
    val context = LocalContext.current
    Messages(vm)
    LaunchedEffect(vm.step) {
        val step = vm.step ?: return@LaunchedEffect
        vm.stepDone()
        when (step) {
            // Leaves the two-shot screen behind, so going back returns to the camera.
            is Step.Crop -> nav.navigate("scan/crop/${step.pageId}/${step.shot}?fresh=${step.fresh}") { popUpTo(CAMERA) }
            Step.Pages -> nav.showPages()
            is Step.Share -> context.startActivity(step.intent)
            is Step.Finish -> onFinish(step.saved)
        }
    }
}
