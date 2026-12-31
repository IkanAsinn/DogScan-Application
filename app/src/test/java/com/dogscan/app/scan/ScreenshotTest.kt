package com.dogscan.app.scan

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.dogscan.app.data.Settings
import com.dogscan.app.scan.export.ExportOptions
import com.dogscan.app.scan.export.Exporter
import com.dogscan.app.scan.export.TextReader
import com.dogscan.app.scan.imaging.PageRenderer
import com.dogscan.app.scan.imaging.saveJpeg
import com.dogscan.app.scan.screens.CameraAccess
import com.dogscan.app.scan.screens.CameraActions
import com.dogscan.app.scan.screens.CameraScreen
import com.dogscan.app.scan.screens.CameraUi
import com.dogscan.app.scan.screens.CropActions
import com.dogscan.app.scan.screens.CropScreen
import com.dogscan.app.scan.screens.ExportActions
import com.dogscan.app.scan.screens.ExportScreen
import com.dogscan.app.scan.screens.LightActions
import com.dogscan.app.scan.screens.LightScreen
import com.dogscan.app.scan.screens.LocalImageDispatcher
import com.dogscan.app.scan.screens.PagesActions
import com.dogscan.app.scan.screens.PagesScreen
import com.dogscan.app.scan.screens.TwoShotScreen
import com.dogscan.app.scan.session.Page
import com.dogscan.app.scan.session.ScanMode
import com.dogscan.app.scan.session.SessionStore
import com.dogscan.app.scan.session.Shot
import com.dogscan.app.ui.DogScanTheme
import com.dogscan.scan.Corner
import com.dogscan.scan.Look
import com.dogscan.scan.Quad
import com.github.takahirom.roborazzi.captureRoboImage
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import java.io.File
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-xhdpi")
class ScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private val folder = File(ApplicationProvider.getApplicationContext<Context>().filesDir, "scans/shots")
    private val renderer by lazy { PageRenderer(FakeImaging(), folder) }
    private val pages = (1..4).map { Page("$it", listOf(Shot("p$it.jpg")), strength = it / 4f) }

    @Before fun setUp() {
        System.setProperty("roborazzi.test.record", "true")
        folder.mkdirs()
        pages.forEach { Samples.photo().saveJpeg(File(folder, it.shots[0].photo)) }
    }

    private fun show(content: @Composable () -> Unit) = compose.setContent {
        CompositionLocalProvider(LocalImageDispatcher provides Dispatchers.Unconfined) { DogScanTheme(content = content) }
    }

    private fun capture(name: String) = compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")

    private fun shoot(name: String, content: @Composable () -> Unit) {
        show(content)
        capture(name)
    }

    private val outline = Quad(Corner(.15f, .13f), Corner(.85f, .1f), Corner(.93f, .9f), Corner(.08f, .915f))

    @Composable
    private fun Camera(ui: CameraUi) = CameraScreen(ui, CameraActions(), Samples.page().asImageBitmap()) { modifier ->
        Image(Samples.photo().asImageBitmap(), null, modifier, contentScale = ContentScale.Crop)
    }

    @Test fun camera() = shoot("5-camera") {
        Camera(CameraUi(mode = ScanMode.BATCH, outline = outline, shadowHint = true, pageCount = 3))
    }

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun cameraLastMode() = shoot("5-camera-whiteboard") { Camera(CameraUi(mode = ScanMode.WHITEBOARD, outline = outline)) }

    @Test fun cameraIdCard() = shoot("5-camera-id") { Camera(CameraUi(mode = ScanMode.ID_CARD, cardBack = true)) }

    @Test fun cameraDenied() = shoot("5-camera-denied") { Camera(CameraUi(access = CameraAccess.DENIED)) }

    @Test @Config(qualifiers = "w844dp-h390dp-land-xhdpi")
    fun cameraLandscape() = shoot("5-camera-landscape") { Camera(CameraUi(outline = outline, pageCount = 1)) }

    @Test fun twoShots() = shoot("6-two-shots") {
        TwoShotScreen(
            Samples.photo().asImageBitmap(), Samples.photo(shadow = false).asImageBitmap(), Samples.page().asImageBitmap(),
            failed = false, usable = true, onRetake = {}, onUse = {},
        )
    }

    @Test fun twoShotsFailed() = shoot("6-two-shots-failed") {
        TwoShotScreen(Samples.photo().asImageBitmap(), Samples.photo(shadow = false).asImageBitmap(), null, true, true, {}, {})
    }

    @Test fun crop() = shoot("7-crop") {
        CropScreen(Samples.photo().asImageBitmap(), IntSize(750, 1000), Samples.quad, null, false, CropActions())
    }

    @Test fun cropMagnifier() {
        show { CropScreen(Samples.photo().asImageBitmap(), IntSize(750, 1000), Samples.quad, null, false, CropActions()) }
        compose.onNodeWithContentDescription("Photo with the edges of the page").performTouchInput {
            // The top left corner; the finger stays down so the magnifier is visible.
            val scale = minOf((width - 96f) / 750, (height - 96f) / 1000)
            val start = androidx.compose.ui.geometry.Offset((width - 750 * scale) / 2 + 110 * scale, (height - 1000 * scale) / 2 + 130 * scale)
            down(start)
            moveBy(androidx.compose.ui.geometry.Offset(40f, 40f))
            moveBy(androidx.compose.ui.geometry.Offset(10f, 10f))
        }
        capture("7-crop-magnifier")
    }

    @Test fun cropFlat() = shoot("7-crop-flat") {
        CropScreen(null, IntSize(750, 1000), Samples.quad, Samples.page().asImageBitmap(), true, CropActions())
    }

    @Composable
    private fun Light(look: Look = Look.CLEAN, count: Int = 3) {
        val after = Samples.page(title = if (look == Look.BLACK_WHITE) "BLACK AND WHITE" else "RESIDENTIAL LEASE").asImageBitmap()
        LightScreen(
            Samples.page(0xFFEADFC6.toInt(), shadow = true).asImageBitmap(), after, look, 1f, true, count,
            Look.entries.associateWith { if (it == Look.NONE) Samples.page(0xFFEADFC6.toInt(), true).asImageBitmap() else after },
            LightActions(),
        )
    }

    private fun shootLight(name: String, clicks: List<String> = emptyList(), content: @Composable () -> Unit = { Light() }) {
        show(content)
        clicks.forEach { compose.onNodeWithText(it).performClick() }
        capture(name)
    }

    @Test fun lighting() = shootLight("8-light")

    @Test fun lightingOff() = shootLight("8-light-off", content = { Light(Look.NONE, 1) })

    @Test fun lightingCompare() = shootLight("8-light-compare", listOf("Compare"))

    @Test fun lightingAdjust() = shootLight("8-light-adjust", listOf("Adjust"))

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun lightingSmall() = shootLight("8-light-small", listOf("Adjust"))

    @Test @Config(qualifiers = "w844dp-h390dp-land-xhdpi")
    fun lightingLandscape() = shootLight("8-light-landscape", listOf("Adjust"))

    @Test fun lightingLargeFont() {
        RuntimeEnvironment.setFontScale(2f)
        shootLight("8-light-large-font", listOf("Adjust"))
    }

    @Test @Config(qualifiers = "w844dp-h390dp-land-xhdpi")
    fun cropLandscape() = shoot("7-crop-landscape") {
        CropScreen(Samples.photo().asImageBitmap(), IntSize(750, 1000), Samples.quad, null, false, CropActions())
    }

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun cropLargeFont() {
        RuntimeEnvironment.setFontScale(2f)
        shoot("7-crop-large-font") {
            CropScreen(Samples.photo().asImageBitmap(), IntSize(750, 1000), Samples.quad, null, false, CropActions())
        }
    }

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun exportLargeFont() {
        RuntimeEnvironment.setFontScale(2f)
        shoot("10-export-large-font") { Export(ExportOptions("Scan 2026-12-30", ExportOptions.Format.IMAGES)) }
    }

    @Test @Config(qualifiers = "w844dp-h390dp-land-xhdpi")
    fun pagesLandscape() = shoot("9-pages-landscape") { PagesScreen("Scan", pages, renderer::render.asLoader(), PagesActions()) }

    @Test fun offIsChosenAndAllPagesFollow() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        PDFBoxResourceLoader.init(context)
        val imaging = FakeImaging()
        val vm = ScanViewModel(
            SavedStateHandle(), SessionStore(File(context.filesDir, "scans")), imaging,
            Exporter(context, TextReader { emptyList() }), FakeDocuments(), Settings(context), Dispatchers.Unconfined,
        )
        repeat(3) { vm.captured(vm.captureFile().also { Samples.photo().saveJpeg(it) }, ScanMode.BATCH) }
        val first = vm.session.value.pages.first().id
        show { LightRoute(vm, first, onBack = {}, onDone = {}) }

        compose.waitForIdle()
        imaging.finishes.clear()
        compose.onNodeWithText("Off").performClick()
        compose.waitForIdle()
        assertEquals(listOf(Look.NONE, Look.CLEAN, Look.CLEAN), vm.session.value.pages.map { it.look })
        // Only the preview is made again, without a filter.
        assertEquals(listOf(Look.NONE), imaging.finishes.map { it.look })
        compose.onNodeWithText("Adjust").assertIsNotEnabled()

        compose.onNodeWithText("All pages").performClick()
        compose.waitForIdle()
        assertEquals(List(3) { Look.NONE }, vm.session.value.pages.map { it.look })
        assertEquals("Applied to all pages", ShadowToast.getTextOfLatestToast())
    }

    @Test fun pages() = shoot("9-pages") { PagesScreen("Scan 2026-12-30", pages, renderer::render.asLoader(), PagesActions()) }

    @Test fun draggingReordersAndDeletingCanBeUndone() {
        val list = mutableStateListOf<Page>().apply { addAll(pages) }
        var undone = false
        show {
            PagesScreen(
                "Scan", list.toList(), renderer::render.asLoader(),
                PagesActions(move = { from, to -> list.add(to, list.removeAt(from)) }, delete = { list.remove(it) }, undo = { undone = true }),
            )
        }
        compose.onNodeWithContentDescription("Edit page 1").performTouchInput {
            down(center)
        }
        compose.mainClock.advanceTimeBy(1000)
        compose.onNodeWithContentDescription("Edit page 1").performTouchInput {
            moveBy(androidx.compose.ui.geometry.Offset(width * .6f, 0f))
            moveBy(androidx.compose.ui.geometry.Offset(width * .5f, 0f))
            up()
        }
        compose.waitForIdle()
        assertEquals(listOf("2", "1", "3", "4"), list.map { it.id })
        compose.onNodeWithContentDescription("Delete page 1").performClick()
        assertEquals(listOf("1", "3", "4"), list.map { it.id })
        capture("9-pages-deleted")
        compose.onNodeWithText("Undo").performClick()
        compose.waitForIdle()
        assertEquals(true, undone)
    }

    @Composable
    private fun Export(options: ExportOptions) =
        ExportScreen(pages, renderer::render.asLoader(), options, ExportActions())

    @Test fun export() = shoot("10-export") { Export(ExportOptions("Scan 2026-12-30")) }

    @Test fun exportImages() = shoot("10-export-images") {
        Export(ExportOptions("Scan 2026-12-30", ExportOptions.Format.IMAGES))
    }

    private fun ((Page, Int) -> File).asLoader(): suspend (Page) -> File? = { this(it, 700) }
}
