package com.dogscan.app.scan

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.IntSize
import androidx.test.core.app.ApplicationProvider
import com.dogscan.app.scan.export.ExportOptions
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
import com.dogscan.app.scan.session.Shot
import com.dogscan.app.ui.DogScanTheme
import com.dogscan.scan.Corner
import com.dogscan.scan.Look
import com.dogscan.scan.Quad
import com.github.takahirom.roborazzi.captureRoboImage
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
        CompositionLocalProvider(LocalImageDispatcher provides Dispatchers.Unconfined) { DogScanTheme(content) }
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

    private val light: @Composable () -> Unit = {
        LightScreen(
            Samples.page(0xFFEADFC6.toInt(), shadow = true).asImageBitmap(), Samples.page().asImageBitmap(),
            Look.CLEAN, 1f, true, LightActions(),
        )
    }

    @Test fun lighting() = shoot("8-light", light)

    @Test fun lightingLargeFont() {
        RuntimeEnvironment.setFontScale(1.6f)
        shoot("8-light-large-font", light)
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
