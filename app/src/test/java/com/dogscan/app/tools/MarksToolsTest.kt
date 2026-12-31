package com.dogscan.app.tools

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ApplicationProvider
import com.dogscan.app.FakePages
import com.dogscan.app.data.DocKind
import com.dogscan.app.scan.export.TextReader
import com.dogscan.app.scan.screens.LocalImageDispatcher
import com.dogscan.app.ui.DogScanTheme
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.contentstream.PDFGraphicsStreamEngine
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImage
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-xhdpi")
class MarksToolsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val folder = File(context.cacheDir, "marks").apply { mkdirs() }

    @Before fun setUp() = PDFBoxResourceLoader.init(context)

    /** Pages with a line of text, turned by [rotations] and with a visible box that does not start at 0,0. */
    private fun sample(vararg rotations: Int): File = File(folder, "source.pdf").also { file ->
        PDDocument().use { document ->
            rotations.forEachIndexed { index, turn ->
                val page = PDPage(PDRectangle(0f, 0f, 700f, 900f))
                page.cropBox = PDRectangle(40f, 30f, 500f, 800f)
                page.rotation = turn
                document.addPage(page)
                PDPageContentStream(document, page).use {
                    it.beginText()
                    it.setFont(PDType1Font.HELVETICA, 12f)
                    it.newLineAtOffset(100f, 400f)
                    it.showText("Page number ${index + 1}")
                    it.endText()
                }
            }
            document.save(file)
        }
    }

    /** Where the four corners of every drawn image land on the page as a viewer shows it, from the top left. */
    private fun shownImages(page: PDPage): List<List<PointF>> {
        val found = mutableListOf<List<PointF>>()
        val box = page.cropBox
        fun shown(x: Float, y: Float): PointF {
            val right = x - box.lowerLeftX
            val up = y - box.lowerLeftY
            // Turning the page clockwise, a quarter at a time.
            return when (page.rotation) {
                90 -> PointF(up, right)
                180 -> PointF(box.width - right, up)
                270 -> PointF(box.height - up, box.width - right)
                else -> PointF(right, box.height - up)
            }
        }
        object : PDFGraphicsStreamEngine(page) {
            override fun drawImage(image: PDImage) {
                val m = graphicsState.currentTransformationMatrix
                // Bottom left, bottom right, top right, top left of the picture.
                found += listOf(0f to 0f, 1f to 0f, 1f to 1f, 0f to 1f).map { (u, v) ->
                    val p = m.transformPoint(u, v)
                    shown(p.x, p.y)
                }
            }
            override fun appendRectangle(p0: PointF, p1: PointF, p2: PointF, p3: PointF) = Unit
            override fun clip(windingRule: android.graphics.Path.FillType) = Unit
            override fun moveTo(x: Float, y: Float) = Unit
            override fun lineTo(x: Float, y: Float) = Unit
            override fun curveTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) = Unit
            override fun getCurrentPoint() = PointF()
            override fun closePath() = Unit
            override fun endPath() = Unit
            override fun strokePath() = Unit
            override fun fillPath(windingRule: android.graphics.Path.FillType) = Unit
            override fun fillAndStrokePath(windingRule: android.graphics.Path.FillType) = Unit
            override fun shadingFill(shadingName: COSName) = Unit
        }.processPage(page)
        return found
    }

    private fun assertPoint(x: Float, y: Float, point: PointF) {
        assertEquals("x of $point", x, point.x, .01f)
        assertEquals("y of $point", y, point.y, .01f)
    }

    @Test fun signaturesLandUprightWhereTheyWereShownOnTurnedAndCroppedPages() {
        val picture = File(folder, "mark.png")
        createBitmap(200, 100).apply { eraseColor(Color.BLACK) }.compress(Bitmap.CompressFormat.PNG, 100, picture.outputStream())
        val source = sample(0, 90, 180, 270)
        val marks = List(4) { SignMark("$it", picture.path, it, .3f, .6f, .4f) }
        val out = File(folder, "signed.pdf")
        writeSignatures(source, marks, out) { _, _ -> }

        PDDocument.load(out).use { document ->
            marks.forEach { mark ->
                val page = document.getPage(mark.page)
                val sideways = page.rotation % 180 != 0
                val width = if (sideways) 800f else 500f
                val height = if (sideways) 500f else 800f
                val (bottomLeft, bottomRight, topRight, topLeft) = shownImages(page).single()
                val left = .3f * width - .2f * width
                val top = .6f * height - .1f * width
                assertPoint(left, top, topLeft)
                assertPoint(left + .4f * width, top, topRight)
                assertPoint(left, top + .2f * width, bottomLeft)
                assertPoint(left + .4f * width, top + .2f * width, bottomRight)
            }
        }
    }

    @Test fun aPlacedMarkStaysOnThePage() {
        val place = signPlace(SignMark("a", "", 0, 1.4f, -.2f, 1.5f), 2f, 400f, 600f)
        assertEquals(Placed(200f, 100f, 400f, 200f), place)
        val turned = Placed(0f, 0f, 500f, 50f, 45f).inside(300f, 800f)
        assertTrue(turned.boundsWidth <= 300.01f)
        assertEquals(turned.boundsWidth / 2, turned.x, .01f)
    }

    @Test fun everyPageGetsTheWatermarkOnceStoredAndKeepsItsText() {
        val out = File(folder, "watermarked.pdf")
        val source = sample(0, 90, 270)
        val before = source.readBytes()
        val mark = Watermark("RAHASIA 机密 سري", Color.RED, tiled = false, angle = 30f, x = .5f, y = .5f)
        writeWatermark(source, mark, out) { _, _ -> }

        assertTrue(before.contentEquals(source.readBytes()))
        PDDocument.load(out).use { document ->
            val images = document.pages.map { page ->
                val corners = shownImages(page).single()
                val (bottomLeft, bottomRight) = corners
                // Turned by 30 degrees counterclockwise as seen: the right end is higher.
                val up = (bottomLeft.y - bottomRight.y).toDouble()
                val rise = Math.toDegrees(Math.atan2(up, (bottomRight.x - bottomLeft.x).toDouble()))
                assertEquals(30.0, rise, .1)
                val sideways = page.rotation % 180 != 0
                assertEquals(if (sideways) 400f else 250f, corners.map { it.x }.average().toFloat(), .01f)
                assertEquals(if (sideways) 250f else 400f, corners.map { it.y }.average().toFloat(), .01f)
                val name = page.resources.xObjectNames.single()
                page.resources.getXObject(name).cosObject
            }
            assertEquals(1, images.toSet().size)
            assertNotNull(images.first().getDictionaryObject(COSName.SMASK))
            val state = document.getPage(0).resources
            assertEquals(.25f, state.getExtGState(state.extGStateNames.single()).nonStrokingAlphaConstant, .001f)
            // The same text as before; turned pages come out in pieces either way.
            assertEquals(PDDocument.load(source).use { PDFTextStripper().getText(it) }, PDFTextStripper().getText(document))
        }
    }

    @Test fun tiledMarksCoverThePageWithoutOverlapping() {
        val places = watermarkPlaces(Watermark("A", Color.BLACK, angle = 0f, size = .4f), 5f, 600f, 800f)
        assertTrue(places.size > 8)
        assertTrue(places.any { it.x < 200 && it.y < 200 } && places.any { it.x > 400 && it.y > 600 })
        places.forEach { a ->
            places.filter { it !== a }.forEach { b ->
                assertTrue(Math.abs(a.x - b.x) >= a.width || Math.abs(a.y - b.y) >= a.height)
            }
        }
    }

    /** A dark stroke on paper with a strong shadow from left to right. */
    private fun photo(): Bitmap = createBitmap(600, 400).also { bitmap ->
        val pixels = IntArray(600 * 400) {
            val light = 90 + (it % 600) * 150 / 600
            Color.rgb(light, light, light)
        }
        bitmap.setPixels(pixels, 0, 600, 0, 0, 600, 400)
        val pen = Paint().apply { color = Color.rgb(25, 30, 70); strokeWidth = 8f }
        Canvas(bitmap).drawLine(150f, 150f, 450f, 250f, pen)
    }

    @Test fun thePaperOfAPhotographedSignatureBecomesTransparent() {
        val signature = signatureFromPhoto(photo())!!
        assertEquals(312f, signature.width.toFloat(), 8f)
        assertEquals(115f, signature.height.toFloat(), 8f)
        assertEquals(255, Color.alpha(signature.getPixel(signature.width / 2, signature.height / 2)))
        assertEquals(0, Color.alpha(signature.getPixel(signature.width - 10, 10)))
        assertEquals(0, Color.alpha(signature.getPixel(10, signature.height - 10)))
        assertNull(signatureFromPhoto(createBitmap(200, 200).apply { eraseColor(Color.LTGRAY) }))
    }

    @Test fun trimmingAndDrawingLeaveNoEmptyBorders() {
        val picture = createBitmap(300, 200)
        assertNull(trimmed(picture))
        Canvas(picture).drawRect(100f, 50f, 160f, 90f, Paint())
        val cut = trimmed(picture)!!
        assertEquals(68 to 48, cut.width to cut.height)

        val line = Stroke(Color.BLUE, floatArrayOf(100f, 100f, 0f, 200f, 140f, 50f, 300f, 100f, 100f))
        val drawn = signatureFromStrokes(listOf(line), 6f)!!
        assertTrue("${drawn.width}x${drawn.height}", drawn.width in 290..340 && drawn.height in 40..80)
        assertNull(signatureFromStrokes(emptyList(), 6f))
    }

    private val work = object : ToolWork {
        override val folder get() = this@MarksToolsTest.folder
        override val reader = TextReader { emptyList() }
        override val busy = false
        override fun run(job: suspend (Progress) -> ToolResult?) = Unit
        override fun say(text: Int) = Unit
    }

    private val source get() = ToolSource("1", "Contract", DocKind.PDF, File(folder, "none.pdf"), FakePages(count = 12))

    private fun show(content: @Composable () -> Unit) = rule.setContent {
        CompositionLocalProvider(LocalImageDispatcher provides Dispatchers.Main) { DogScanTheme(content = content) }
    }

    private fun capture(name: String) {
        repeat(3) {
            rule.waitForIdle()
            captureScreenRoboImage("build/outputs/roborazzi/tool_$name.png")
        }
    }

    @Test fun watermarkScreen() {
        show { WatermarkScreen(source, work) {} }
        capture("watermark")
        rule.onNodeWithText("Layout").performScrollTo().performClick()
        rule.onNodeWithText("Single").performClick()
        rule.onNodeWithContentDescription("Watermark, drag to move").performTouchInput {
            down(center)
            moveBy(Offset(0f, 300f))
            up()
        }
        capture("watermark_single")
        rule.onNodeWithText("Opacity").performScrollTo().performClick()
        capture("watermark_opacity")
        rule.onNodeWithText("Text").performScrollTo()
        // A dialog with a text field never becomes idle here, so the clock is moved by hand.
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Text").performClick()
        rule.mainClock.advanceTimeBy(1000)
        captureScreenRoboImage("build/outputs/roborazzi/tool_watermark_text.png")
    }

    @Test @Config(qualifiers = "w844dp-h390dp-xhdpi") fun watermarkLandscape() {
        show { WatermarkScreen(source, work) {} }
        capture("watermark_landscape")
    }

    @Test fun signScreen() {
        val store = SignatureStore(File(context.filesDir, "signatures"))
        val line = floatArrayOf(10f, 90f, 0f, 60f, 10f, 40f, 90f, 120f, 80f, 140f, 30f, 120f, 220f, 90f, 200f, 320f, 40f, 260f)
        store.add(signatureFromStrokes(listOf(Stroke(0xFF1F4FB0.toInt(), line)), 7f)!!)
        show { SignScreen(source, work) {} }
        rule.onNodeWithText("Done").assertIsNotEnabled()
        capture("sign_empty")
        rule.onNodeWithText("Signature").performClick()
        capture("sign_sheet")
        rule.onNodeWithContentDescription("Use signature 1").performClick()
        rule.onNodeWithText("Date").performClick()
        capture("sign_placed")
        rule.onNodeWithText("Signature").performClick()
        rule.onNodeWithText("New").performClick()
        rule.onNodeWithContentDescription("Signature drawing area").performTouchInput {
            down(Offset(width * .2f, height * .6f))
            repeat(20) { moveBy(Offset(width * .03f, if (it % 6 < 3) -40f else 45f), 12) }
            up()
        }
        capture("sign_pad")
    }
}
