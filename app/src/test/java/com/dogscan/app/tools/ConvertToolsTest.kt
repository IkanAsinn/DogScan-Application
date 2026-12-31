package com.dogscan.app.tools

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.dogscan.app.FakePages
import com.dogscan.app.data.DocKind
import com.dogscan.app.scan.export.ImageType
import com.dogscan.app.scan.export.TextLine
import com.dogscan.app.scan.export.TextReader
import com.dogscan.app.scan.screens.LocalImageDispatcher
import com.dogscan.app.ui.DogScanTheme
import com.dogscan.app.viewer.PageSize
import com.github.takahirom.roborazzi.captureRoboImage
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import java.io.File
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
class ConvertToolsTest {
    @get:Rule val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val folder = File(context.filesDir, "convert").apply { mkdirs() }
    private val noReader = TextReader { error("This page has a text layer") }
    private val quiet = Progress { _, _ -> }

    @Before fun setUp() {
        System.setProperty("roborazzi.test.record", "true")
        PDFBoxResourceLoader.init(context)
    }

    private fun PDPageContentStream.line(text: String, x: Float, y: Float, size: Float = 12f, bold: Boolean = false) {
        beginText()
        setFont(if (bold) PDType1Font.HELVETICA_BOLD else PDType1Font.HELVETICA, size)
        newLineAtOffset(x, y)
        showText(text)
        endText()
    }

    /** A report of two pages with a centered title, two paragraphs, a small picture and, on page 2, one that is the page. */
    private fun report(): File = File(folder, "report.pdf").also { file ->
        PDDocument().use { document ->
            val picture = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
            val image = LosslessFactory.createFromImage(document, picture)
            val first = PDPage(PDRectangle.A4)
            document.addPage(first)
            PDPageContentStream(document, first).use {
                it.line("Annual Report", 215f, 770f, 24f, true)
                it.line("The first paragraph talks about <paper> & \"ink\" and goes on for a long", 60f, 720f)
                it.line("while, so that it reaches the right margin and continues on a sec-", 60f, 705f)
                it.line("ond line before it ends here.", 60f, 690f)
                it.line("The second paragraph has a bold", 60f, 650f)
                it.line("word", 260f, 650f, bold = true)
                it.drawImage(image, 60f, 500f, 180f, 120f)
                it.line("Text below the picture.", 60f, 470f)
            }
            val second = PDPage(PDRectangle.A4)
            document.addPage(second)
            PDPageContentStream(document, second).use {
                it.drawImage(image, 0f, 0f, PDRectangle.A4.width, PDRectangle.A4.height)
                it.line("Second page text, which a scanning app put on its picture.", 60f, 770f)
            }
            document.save(file)
        }
    }

    /** Parses every XML part and checks that every relationship points at a part that is there. */
    private fun checkPackage(file: File): Map<String, String> = ZipFile(file).use { zip ->
        val names = zip.entries().toList().map { it.name }.toSet()
        val parts = names.filter { it.endsWith(".xml") || it.endsWith(".rels") }
            .associateWith { zip.getInputStream(zip.getEntry(it)).readBytes().decodeToString() }
        val parser = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder()
        parts.forEach { (_, xml) -> parser.parse(xml.byteInputStream()) }
        for ((name, xml) in parts.filterKeys { it.endsWith(".rels") }) {
            val base = name.substringBefore("_rels/")
            Regex("Target=\"([^\"]+)\"").findAll(xml).forEach {
                val target = File("/$base", it.groupValues[1]).canonicalPath.removePrefix("/")
                assertTrue("$name points at $target", target in names)
            }
        }
        val overrides = Regex("PartName=\"/([^\"]+)\"").findAll(parts.getValue("[Content_Types].xml"))
        overrides.forEach { assertTrue(it.groupValues[1], it.groupValues[1] in names) }
        parts
    }

    @Test fun reportBecomesEditableWordDocument() = runBlocking {
        val out = File(folder, "report.docx")
        writeDocx(report(), FakePages(), noReader, folder, true, out, quiet)
        keep(out)
        val parts = checkPackage(out)
        val document = parts.getValue("word/document.xml")
        val text = Regex("<w:t [^>]*>([^<]*)</w:t>").findAll(document).joinToString("") { it.groupValues[1] }
        val order = listOf(
            "Annual Report", "&lt;paper&gt; &amp; &quot;ink&quot;", "a second line before it ends here.", "The second paragraph",
            "Text below the picture.", "Second page text",
        )
        val at = order.map { text.indexOf(it) }
        assertTrue("$at in $text", at.all { it >= 0 } && at == at.sorted())
        val paragraphs = document.split("</w:p>")
        val title = paragraphs.first { "Annual Report" in it }
        assertTrue(title, "Heading1" in title && "<w:b/>" in title && "center" in title)
        val body = paragraphs.first { "first paragraph" in it }
        assertTrue(body, "ends here." in body && "Heading" !in body && "<w:sz w:val=\"24\"/>" in body)
        assertTrue(paragraphs.first { "Second page text" in it }.contains("pageBreakBefore"))
        // The small picture stays, between its neighbours; the one that covers page 2 does not.
        assertEquals(1, Regex("<w:drawing>").findAll(document).count())
        assertTrue(document.indexOf("<w:drawing>") in document.indexOf("second paragraph")..document.indexOf("below the"))
        assertTrue("w:w=\"11906\"" in document || "w:w=\"11905\"" in document)

        writeDocx(report(), FakePages(), noReader, folder, false, out, quiet)
        assertTrue("<w:drawing>" !in checkPackage(out).getValue("word/document.xml"))
    }

    @Test fun scanIsReadByRecognition() = runBlocking {
        val scan = File(folder, "scan.pdf")
        PDDocument().use {
            it.addPage(PDPage(PDRectangle(595f, 842f)))
            it.save(scan)
        }
        val reader = TextReader { picture ->
            assertTrue(picture.length() > 0)
            // Pixels of a 1652 pixel wide rendering.
            listOf(
                TextLine("LEASE", 700f, 100f, 950f, 160f), TextLine("This agreement is made", 160f, 300f, 1400f, 335f),
                TextLine("between both parties.", 160f, 345f, 800f, 380f),
            )
        }
        val pages = mutableListOf<PageContent>()
        readPages(scan, FakePages(count = 1), reader, folder, true, quiet) { pages += it }
        assertEquals("LEASE\n\nThis agreement is made between both parties.", pages.single().text)
        assertTrue((pages.single().blocks.first() as Paragraph).level > 0)
    }

    @Test fun presentationHasOneSlidePerPage() = runBlocking {
        val out = File(folder, "deck.pptx")
        writePptx(FakePages(count = 3), folder, out, quiet)
        keep(out)
        val parts = checkPackage(out)
        assertEquals(3, parts.keys.count { it.matches(Regex("ppt/slides/slide\\d\\.xml")) })
        assertTrue("cx=\"7556500\" cy=\"10693400\"" in parts.getValue("ppt/presentation.xml"))
        assertEquals(914_400L to 51_206_400L, slideSize(PageSize(10, 100_000)))
    }

    @Test fun picturesAreNamedByPage() = runBlocking {
        val files = exportImages(FakePages(count = 3), listOf(0, 2), ImageType.PNG, false, "Lease", File(folder, "images"), quiet)
        assertEquals(listOf("Lease page 1.png", "Lease page 3.png"), files.map { it.name })
        assertEquals(1239 to 1753, com.dogscan.app.scan.imaging.sizeOf(files[0]))
    }

    @Test fun longImageSize() {
        val a4 = PageSize(595, 842)
        val short = planLongImage(List(2) { a4 }).single()
        assertEquals(1240, short.width)
        assertEquals(1755 * 2 + 8, short.height)

        val narrower = planLongImage(List(30) { a4 }).single()
        assertTrue(narrower.width in 480..1239 && narrower.height <= 32_000)

        val split = planLongImage(List(100) { a4 })
        assertTrue(split.size > 1)
        assertTrue(split.all { it.width == 1240 && it.height <= 32_000 })
        assertEquals((0..99).toList(), split.flatMap { it.pages.toList() })

        val strip = planLongImage(listOf(PageSize(100, 10_000))).single()
        assertTrue(strip.height <= 32_000)
        assertTrue(planLongImage(List(5000) { a4 }).all { it.height <= 32_000 })
    }

    @Test fun longImageIsDrawn() = runBlocking {
        val file = writeLongImages(FakePages(count = 2), "Lease", File(folder, "long"), quiet).single()
        assertEquals("Lease.jpg", file.name)
        assertEquals(1240 to 3518, com.dogscan.app.scan.imaging.sizeOf(file))
    }

    @Test fun scanWithAStampIsStillRead() = runBlocking {
        val file = File(folder, "stamped.pdf")
        PDDocument().use { document ->
            val picture = Bitmap.createBitmap(60, 80, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.LTGRAY) }
            val page = PDPage(PDRectangle.A4)
            document.addPage(page)
            PDPageContentStream(document, page).use {
                it.drawImage(LosslessFactory.createFromImage(document, picture), 0f, 0f, page.mediaBox.width, page.mediaBox.height)
                it.line("Page 1", 280f, 30f)
            }
            document.save(file)
        }
        val reader = TextReader { listOf(TextLine("Everything that is written in the picture", 100f, 100f, 900f, 130f)) }
        val found = mutableListOf<PageContent>()
        readPages(file, FakePages(), reader, folder, false, quiet) { found += it }
        assertEquals("Everything that is written in the picture", found.single().text)
    }

    @Test fun textThatXmlCannotHoldIsLeftOut() {
        assertEquals("a&amp;b&lt;&gt;&quot;c😀", escapeXml("a\u0000&b\u000B<>\"c\uD800😀\uFFFF"))
    }

    /** For looking at the files by hand. */
    private fun keep(file: File) {
        file.copyTo(File("build/outputs/convert/${file.name}"), overwrite = true)
    }

    private fun shoot(name: String, waitFor: String? = null, content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalImageDispatcher provides Dispatchers.Unconfined) { DogScanTheme(content = content) }
        }
        if (waitFor != null) {
            compose.waitUntil(10_000) { compose.onAllNodesWithText(waitFor, true).fetchSemanticsNodes().isNotEmpty() }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tool_$name.png")
    }

    private fun source(pages: FakePages = FakePages()) = ToolSource("1", "Lease agreement", DocKind.PDF, report(), pages)

    private val work = object : ToolWork {
        override val folder = this@ConvertToolsTest.folder
        override val reader = noReader
        override val busy = false
        override fun run(job: suspend (Progress) -> ToolResult?) = Unit
        override fun say(text: Int) = Unit
    }

    @Test fun extractTextScreen() = shoot("extract_text", "Annual Report") { ExtractTextScreen(source(), work) {} }

    @Test fun toWordScreen() = shoot("to_word") { ToWordScreen(source(), work) {} }

    @Test fun toPowerPointScreen() = shoot("to_powerpoint") { ToPowerPointScreen(source(FakePages(slides = true)), work) {} }

    @Test fun toImagesScreen() = shoot("to_images") { ToImagesScreen(source(FakePages(count = 5)), work) {} }

    @Test fun longImageScreen() = shoot("long_image") { LongImageScreen(source(), work) {} }

    @Test fun printScreen() = shoot("print") { PrintScreen(source(), work) {} }
}
