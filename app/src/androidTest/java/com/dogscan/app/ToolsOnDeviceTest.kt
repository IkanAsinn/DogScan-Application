package com.dogscan.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Log
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dogscan.app.scan.export.ImageType
import com.dogscan.app.scan.export.MlKitTextReader
import com.dogscan.app.scan.export.PageSize
import com.dogscan.app.scan.export.writePdf
import com.dogscan.app.scan.imaging.saveJpeg
import com.dogscan.app.tools.Compression
import com.dogscan.app.tools.PageEdit
import com.dogscan.app.tools.Progress
import com.dogscan.app.tools.SignMark
import com.dogscan.app.tools.Watermark
import com.dogscan.app.tools.arrangePages
import com.dogscan.app.tools.compressPdf
import com.dogscan.app.tools.exportImages
import com.dogscan.app.tools.lockPdf
import com.dogscan.app.tools.mergePdfs
import com.dogscan.app.tools.textBitmap
import com.dogscan.app.tools.writeDocx
import com.dogscan.app.tools.writeLongImages
import com.dogscan.app.tools.writePptx
import com.dogscan.app.tools.writeSignatures
import com.dogscan.app.tools.writeWatermark
import com.dogscan.app.viewer.PageDocument
import com.dogscan.app.viewer.PdfPageDocument
import com.dogscan.app.viewer.renderPage
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import java.io.File
import java.util.Random
import java.util.zip.ZipFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The tools with the PDF renderer and the text recognition of a real device. The files stay in the folder of the app. */
@RunWith(AndroidJUnit4::class)
class ToolsOnDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val out = File(context.getExternalFilesDir(null), "tools").apply { mkdirs() }
    private val quiet = Progress { _, _ -> }

    @Before fun setUp() = PDFBoxResourceLoader.init(context)

    /** Page 1 is text, page 2 only a picture of text, page 3 is shown on its side. */
    private val source by lazy {
        File(out, "source.pdf").also { file ->
            PDDocument().use { document ->
                fun page(rotation: Int = 0, draw: PDPageContentStream.() -> Unit) {
                    val page = PDPage(PDRectangle.A4).also { it.rotation = rotation }
                    document.addPage(page)
                    PDPageContentStream(document, page).use(draw)
                }
                fun PDPageContentStream.line(text: String, y: Float, size: Float) {
                    beginText()
                    setFont(PDType1Font.HELVETICA, size)
                    newLineAtOffset(60f, y)
                    showText(text)
                    endText()
                }
                page {
                    line("First page", 760f, 26f)
                    for (i in 0..8) line("The rent is due on the first day of every month.", 700f - i * 18, 13f)
                }
                val scan = createBitmap(1240, 1754)
                Canvas(scan).apply {
                    drawColor(Color.WHITE)
                    val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 60f }
                    drawText("Written in a picture", 130f, 260f, ink)
                    drawText("paid by bank transfer", 130f, 420f, ink)
                }
                val picture = LosslessFactory.createFromImage(document, scan)
                page { drawImage(picture, 0f, 0f, PDRectangle.A4.width, PDRectangle.A4.height) }
                page(90) { line("Turned page", 400f, 30f) }
                document.save(file)
            }
        }
    }

    /** Opens [file] with the PDF renderer of Android and keeps a picture of [page]. */
    private fun shot(file: File, page: Int = 0): Bitmap = onPages(file) { pages ->
        pages.renderPage(page, 600).also {
            File(out, "${file.nameWithoutExtension}-$page.png").outputStream().use { stream ->
                it.compress(Bitmap.CompressFormat.PNG, 90, stream)
            }
        }
    }

    private fun <T> onPages(file: File, block: suspend (PageDocument) -> T): T = runBlocking {
        val pages = PdfPageDocument.open(file)
        try {
            block(pages)
        } finally {
            pages.close()
        }
    }

    private fun Bitmap.count(test: (Int) -> Boolean): Int {
        val pixels = IntArray(width * height)
        getPixels(pixels, 0, width, 0, 0, width, height)
        return pixels.count(test)
    }

    private val Int.isRed get() = Color.red(this) > Color.blue(this) + 40 && Color.red(this) > Color.green(this) + 40

    @Test fun marksShowOnEveryPage() {
        val marked = File(out, "watermark.pdf")
        writeWatermark(source, Watermark("DRAFT", Color.RED, opacity = .5f), marked, quiet)
        for (page in 0..2) assertTrue("Page $page", shot(marked, page).count { it.isRed } > 2000)

        val signature = File(out, "signature.png")
        signature.outputStream().use { textBitmap("Signed", Color.RED).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val signed = File(out, "signed.pdf")
        writeSignatures(source, listOf(SignMark("1", signature.path, 2, .8f, .2f, .3f)), signed, quiet)
        assertEquals(0, shot(signed).count { it.isRed })
        val page = shot(signed, 2)
        val corner = Bitmap.createBitmap(page, page.width / 2, 0, page.width / 2, page.height / 2)
        assertTrue(corner.count { it.isRed } > 200)
        assertEquals(page.count { it.isRed }, corner.count { it.isRed })
    }

    @Test fun pagesAreMovedJoinedAndLocked() {
        val arranged = File(out, "arranged.pdf")
        arrangePages(source, listOf(PageEdit(2, 270), PageEdit(0)), arranged)
        val joined = File(out, "joined.pdf")
        mergePdfs(listOf(arranged, source), joined)
        assertEquals(5, onPages(joined) { it.sizes.size })
        val first = shot(joined)
        assertTrue(first.height > first.width)

        val locked = File(out, "locked.pdf")
        lockPdf(source, "secret", locked)
        assertThrows(InvalidPasswordException::class.java) { PDDocument.load(locked) }
        PDDocument.load(locked, "secret").use { assertEquals(3, it.numberOfPages) }
    }

    @Test fun picturesGetSmaller() {
        val photo = File(out, "photo.jpg")
        val noise = Random(1)
        val bitmap = createBitmap(2400, 3200)
        bitmap.setPixels(IntArray(2400 * 3200) { Color.rgb(it % 2400 / 10, 120 + noise.nextInt(60), 90) }, 0, 2400, 0, 0, 2400, 3200)
        bitmap.saveJpeg(photo, 95)
        val large = File(out, "large.pdf")
        writePdf(sequenceOf(photo), PageSize.A4, large)
        val small = File(out, "small.pdf")
        assertTrue(compressPdf(large, small, Compression.SMALLEST))
        assertTrue("${large.length()} to ${small.length()}", small.length() < large.length() / 4)
        assertTrue(shot(small).count { Color.green(it) in 100..200 } > 100_000)
    }

    @Test fun pagesAreConverted() {
        val word = File(out, "word.docx")
        val start = System.nanoTime()
        onPages(source) { writeDocx(source, it, MlKitTextReader(), File(out, "work").apply { mkdirs() }, true, word, quiet) }
        Log.i("ToolsTest", "docx ${(System.nanoTime() - start) / 1_000_000} ms")
        val text = ZipFile(word).use { zip -> zip.getInputStream(zip.getEntry("word/document.xml")).readBytes().decodeToString() }
        for (words in listOf("First page", "first day of every month", "Written in a picture", "bank transfer", "Turned page")) {
            assertTrue("$words in $text", words in text)
        }
        onPages(source) { writePptx(it, File(out, "work").apply { mkdirs() }, File(out, "slides.pptx"), quiet) }
        val images = onPages(source) { exportImages(it, listOf(1, 2), ImageType.PNG, false, "Lease", File(out, "images"), quiet) }
        assertEquals(listOf("Lease page 2.png", "Lease page 3.png"), images.map { it.name })
        assertEquals(1, onPages(source) { writeLongImages(it, "Lease", File(out, "long"), quiet) }.size)
    }
}
