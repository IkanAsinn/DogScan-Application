package com.dogscan.app.tools

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.core.graphics.createBitmap
import com.dogscan.app.FakePages
import com.dogscan.app.data.DocKind
import com.dogscan.app.scan.export.TextReader
import com.dogscan.app.ui.DogScanTheme
import com.dogscan.app.viewer.PageDocument
import com.github.takahirom.roborazzi.captureRoboImage
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-xhdpi")
class PagesToolsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val temp = TemporaryFolder()

    @Before fun init() = PDFBoxResourceLoader.init(RuntimeEnvironment.getApplication())

    private fun file(name: String) = File(temp.root, name)

    /** Pages with their words as text. The page size sits on the page tree, as some programs write it. */
    private fun pdf(name: String, vararg words: String, build: (PDDocument) -> Unit = {}) = file(name).also { out ->
        PDDocument().use { document ->
            words.forEach { word ->
                val page = PDPage(PDRectangle.A4)
                document.addPage(page)
                PDPageContentStream(document, page).use {
                    it.beginText()
                    it.setFont(PDType1Font.HELVETICA, 24f)
                    it.newLineAtOffset(72f, 700f)
                    it.showText(word)
                    it.endText()
                }
            }
            build(document)
            document.save(out)
        }
    }

    private fun texts(file: File, password: String = "") = PDDocument.load(file, password).use { document ->
        (1..document.numberOfPages).map {
            PDFTextStripper().apply { startPage = it; endPage = it }.getText(document).trim()
        }
    }

    @Test fun ranges() {
        assertEquals("1-3, 7", formatRanges(listOf(6, 2, 0, 1)))
        assertEquals("", formatRanges(emptyList()))
        assertEquals(setOf(0, 1, 2, 6), parseRanges("1-3, 7", 10))
        assertEquals(setOf(2, 3, 4), parseRanges(" 5 - 3 ,", 10))
        assertNull(parseRanges("1-", 10))
        assertNull(parseRanges("11", 10))
        assertNull(parseRanges("0", 10))
        assertNull(parseRanges("a", 10))
    }

    @Test fun extractKeepsOnlyTheChosenPages() {
        val source = pdf("source.pdf", "one", "two", "three") { document ->
            document.getPage(0).annotations.add(
                PDAnnotationLink().apply {
                    rectangle = PDRectangle(10f, 10f, 50f, 50f)
                    action = PDActionGoTo().apply { destination = PDPageFitDestination().apply { page = document.getPage(1) } }
                },
            )
        }
        val out = file("out.pdf")
        arrangePages(source, listOf(PageEdit(0), PageEdit(2)), out)
        assertEquals(listOf("one", "three"), texts(out))
        PDDocument.load(out).use { document ->
            val streams = document.document.objects.mapNotNull { it.`object` as? COSStream }
            assertTrue(streams.none { stream -> stream.createInputStream().use { "(two)" in it.readBytes().decodeToString() } })
        }
        assertTrue(out.length() < source.length())
        PDDocument.load(out).use { assertNull((it.getPage(0).annotations.single() as PDAnnotationLink).action) }
    }

    @Test fun reorderAddsRotationAndKeepsBoxes() {
        val source = pdf("source.pdf", "one", "two") { document ->
            document.getPage(1).rotation = 90
            document.getPage(1).cropBox = PDRectangle(10f, 20f, 300f, 400f)
            val tree = document.pages.cosObject
            tree.setItem(COSName.MEDIA_BOX, PDRectangle.A4)
            document.getPage(0).cosObject.removeItem(COSName.MEDIA_BOX)
        }
        val out = file("out.pdf")
        arrangePages(source, listOf(PageEdit(1, 90), PageEdit(0, 270)), out)
        PDDocument.load(out).use {
            assertEquals(listOf(180, 270), it.pages.map { page -> page.rotation })
            assertEquals(300f, it.getPage(0).cropBox.width)
            assertEquals(PDRectangle.A4.height, it.getPage(1).mediaBox.height)
        }
        assertEquals(2, texts(out).size)
    }

    @Test fun mergeJoinsInOrder() {
        val first = pdf("a.pdf", "one", "two")
        val second = pdf("b.pdf", "three") { it.getPage(0).rotation = 90 }
        val out = file("out.pdf")
        mergePdfs(listOf(second, first), out)
        assertEquals(listOf("three", "one", "two"), texts(out))
        PDDocument.load(out).use { assertEquals(90, it.getPage(0).rotation) }
        mergePdfs(listOf(first), file("copy.pdf"))
        assertEquals(listOf("one", "two"), texts(file("copy.pdf")))
    }

    @Test fun lockedFileOpensOnlyWithItsPassword() {
        val out = file("locked.pdf")
        lockPdf(pdf("source.pdf", "secret words"), "Rahasia 123", out)
        assertThrows(InvalidPasswordException::class.java) { PDDocument.load(out).close() }
        assertThrows(InvalidPasswordException::class.java) { PDDocument.load(out, "wrong").close() }
        PDDocument.load(out, "Rahasia 123").use { assertEquals(256, it.encryption.length) }
        assertEquals(listOf("secret words"), texts(out, "Rahasia 123"))
    }

    private fun photo(width: Int, height: Int): Bitmap = createBitmap(width, height).also {
        it.setHasAlpha(false)
        val canvas = Canvas(it)
        val random = Random(1)
        val paint = Paint()
        for (x in 0 until width step 8) for (y in 0 until height step 8) {
            paint.color = Color.rgb(x * 255 / width, y * 255 / height, random.nextInt(256))
            canvas.drawRect(x.toFloat(), y.toFloat(), x + 8f, y + 8f, paint)
        }
    }

    private fun PDDocument.draw(page: Int, draw: PDPageContentStream.() -> Unit) =
        PDPageContentStream(this, getPage(page), PDPageContentStream.AppendMode.APPEND, true, true).use { it.draw() }

    private fun images(file: File) = PDDocument.load(file).use { document ->
        val resources = document.getPage(0).resources
        resources.xObjectNames.mapNotNull { resources.getXObject(it) as? PDImageXObject }.map { it.width to it.height }
    }

    @Test fun compressMakesPhotosSmallerAndKeepsText() {
        val source = pdf("source.pdf", "one", "two") { document ->
            val shared = JPEGFactory.createFromImage(document, photo(1600, 1200), .95f)
            val flat = LosslessFactory.createFromImage(document, photo(800, 600))
            // 4 inches wide, so 150 dpi needs 600 pixels.
            document.draw(0) { drawImage(shared, 72f, 300f, 288f, 216f) }
            document.draw(1) { drawImage(shared, 72f, 300f, 144f, 108f) }
            val form = PDFormXObject(document).apply {
                bBox = PDRectangle(200f, 150f)
                resources = PDResources()
            }
            PDPageContentStream(document, form, form.contentStream.createOutputStream())
                .use { it.drawImage(flat, 0f, 0f, 200f, 150f) }
            document.draw(1) { drawForm(form) }
        }
        val out = file("out.pdf")
        assertTrue(compressPdf(source, out, Compression.BALANCED))
        assertTrue("${source.length()} to ${out.length()}", out.length() < source.length() / 3)
        assertEquals(listOf(600 to 450), images(out))
        assertEquals(listOf("one", "two"), texts(out))
        PDDocument.load(out).use { document ->
            val resources = document.getPage(1).resources
            val objects = resources.xObjectNames.map { resources.getXObject(it) }
            val inside = objects.filterIsInstance<PDFormXObject>().single().resources
            val image = inside.getXObject(inside.xObjectNames.single()) as PDImageXObject
            assertEquals(417, image.width)
            assertEquals("jpg", image.suffix)
        }
    }

    @Test fun compressLeavesAFileWithoutPhotosAlone() {
        val source = pdf("source.pdf", "only text")
        val out = file("out.pdf")
        assertFalse(compressPdf(source, out, Compression.SMALLEST))
        assertTrue(source.readBytes().contentEquals(out.readBytes()))
    }

    @Test fun compressHandlesGrayPictures() {
        val source = pdf("source.pdf", "gray") { document ->
            val pixels = ByteArray(1200 * 1200) { ((it % 1200) / 5 + (it / 1200 % 7)).toByte() }
            val image = PDImageXObject(
                document, java.io.ByteArrayInputStream(deflate(pixels)), COSName.FLATE_DECODE, 1200, 1200, 8,
                com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceGray.INSTANCE,
            )
            document.draw(0) { drawImage(image, 72f, 300f, 144f, 144f) }
        }
        val out = file("out.pdf")
        compressPdf(source, out, Compression.SMALLEST)
        assertEquals(listOf(200 to 200), images(out))
        PDDocument.load(out).use { document ->
            val resources = document.getPage(0).resources
            val image = resources.getXObject(resources.xObjectNames.single()) as PDImageXObject
            val jpeg = image.createInputStream(listOf(COSName.DCT_DECODE.name)).readBytes()
            val bitmap = android.graphics.BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
            // Darker on the left than on the right, as before.
            assertTrue(Color.red(bitmap.getPixel(5, 100)) + 100 < Color.red(bitmap.getPixel(195, 100)))
        }
    }

    private fun deflate(bytes: ByteArray) = java.io.ByteArrayOutputStream().also { out ->
        java.util.zip.DeflaterOutputStream(out).use { it.write(bytes) }
    }.toByteArray()

    private class Work(override val folder: File) : ToolWork {
        var result: ToolResult? = null
        override val reader = TextReader { emptyList() }
        override val busy = false
        override fun run(job: suspend (Progress) -> ToolResult?) {
            result = kotlinx.coroutines.runBlocking { job { _, _ -> } }
        }
        override fun say(text: Int) = Unit
    }

    private val work by lazy { Work(temp.root) }

    private fun source(name: String = "Training proposal", pages: Int = 7, locked: Boolean = false) = ToolSource(
        name, name, DocKind.PDF, pdf("$name source.pdf", *Array(pages) { "page ${it + 1}" }), FakePages(count = pages), locked,
    )

    @Test fun resultStaysOpenWhileShown() {
        val closed = mutableListOf<String>()
        var file by mutableStateOf(File("a.pdf"))
        var shown: PageDocument? = null
        show {
            shown = rememberPdf(file) {
                object : PageDocument by FakePages() {
                    override suspend fun close() {
                        closed += it.name
                    }
                }
            }
        }
        rule.waitForIdle()
        assertNotNull(shown)
        Thread.sleep(200) // A wrong close would come from another thread.
        assertEquals(emptyList<String>(), closed)

        file = File("b.pdf")
        rule.waitForIdle()
        rule.waitUntil { closed.isNotEmpty() }
        assertEquals(listOf("a.pdf"), closed)
    }

    private fun show(content: @Composable () -> Unit) = rule.setContent { DogScanTheme(content = content) }

    private fun capture(name: String) {
        repeat(3) {
            rule.waitForIdle()
            rule.onRoot().captureRoboImage("build/outputs/roborazzi/tool_$name.png")
        }
    }

    @Test fun mergeScreen() {
        val sources = listOf(source(), source("Lease agreement with a rather long name 2027", 2), source("Receipt", 1))
        show { MergeScreen(Tool.MERGE, sources, work, MergeActions()) }
        capture("merge")
        rule.onNodeWithText("Merge").performClick()
        assertEquals(10, texts((work.result as ToolResult.Document).file).size)
    }

    @Test fun extractScreen() {
        val source = source()
        show { ExtractPagesScreen(source, work) {} }
        rule.onNodeWithText("Pages").performTextInput("2-3, 5")
        capture("extract")
        rule.onNodeWithText("Extract").performClick()
        assertEquals(listOf("page 2", "page 3", "page 5"), texts((work.result as ToolResult.Document).file))
    }

    @Test fun reorderScreen() {
        val source = source(pages = 5)
        show { ReorderScreen(source, work) {} }
        rule.onNodeWithContentDescription("Delete page 2").performClick()
        rule.onNodeWithContentDescription("Rotate page 1").performClick()
        rule.onNodeWithText("Undo").performClick()
        rule.onNodeWithContentDescription("Delete page 3").performClick()
        rule.onAllNodesWithContentDescription("Page 2").onFirst().performClick()
        capture("reorder")
        rule.onNodeWithText("Save").performClick()
        val out = (work.result as ToolResult.Document).file
        assertEquals(4, texts(out).size)
        PDDocument.load(out).use { assertEquals(listOf(90, 0, 0, 0), it.pages.map { page -> page.rotation }) }
    }

    @Test fun lockScreen() {
        val source = source(locked = true)
        show { LockScreen(source, work) {} }
        rule.onNodeWithText("Password").performTextInput("abc")
        rule.onNodeWithText("Password again").performTextInput("abd")
        capture("lock")
    }

    @Test fun compressScreen() {
        val source = source()
        show { CompressScreen(source, work) {} }
        capture("compress")
    }
}
