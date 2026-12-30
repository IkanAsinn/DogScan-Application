package com.dogscan.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.dogscan.app.data.DocKind
import com.dogscan.app.data.kindOf
import com.dogscan.app.data.mimeTypeOf
import com.dogscan.app.viewer.Content
import com.dogscan.app.viewer.PageLayout
import com.dogscan.app.viewer.PageSize
import com.dogscan.app.viewer.PdfText
import com.dogscan.app.viewer.ViewerDeps
import com.dogscan.app.viewer.ViewerViewModel
import com.dogscan.app.viewer.Viewport
import com.dogscan.app.viewer.columnName
import com.dogscan.app.viewer.indexAt
import com.dogscan.app.viewer.readPptxNotes
import com.dogscan.app.viewer.readingHtml
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
class ViewerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun `kind comes from the extension, then from the MIME type`() {
        assertEquals(DocKind.WORD, kindOf("A.DOCX"))
        assertEquals(DocKind.EXCEL, kindOf("data.csv", "text/plain"))
        assertEquals(DocKind.PDF, kindOf("download", "application/pdf"))
        assertEquals(DocKind.IMAGE, kindOf("photo", "image/x-new"))
        assertEquals(DocKind.OTHER, kindOf("archive.zip"))
        assertEquals("application/vnd.ms-excel", mimeTypeOf("old.xls"))
    }

    @Test fun `notes follow the show order, skip hidden slides and slide numbers`() {
        val file = File(context.cacheDir, "deck.pptx").also(::writeSamplePptx)

        assertEquals(listOf("", "Explain the scanning steps first.\nThen show a page.", ""), readPptxNotes(file))
    }

    @Test fun `finds words in a PDF with their place on the page`() = runBlocking {
        PDFBoxResourceLoader.init(context)
        val file = File(context.cacheDir, "text.pdf")
        PDDocument().use { document ->
            val page = PDPage()
            document.addPage(page)
            PDPageContentStream(document, page).use {
                it.beginText()
                it.setFont(PDType1Font.HELVETICA, 12f)
                it.newLineAtOffset(72f, 700f)
                it.showText("Lease agreement for the Office")
                it.endText()
            }
            document.save(file)
        }
        val text = PdfText(file)
        val words = text.page(0)

        val match = words.find("office").single().single()
        // 700 points from the bottom of a 792 point page.
        assertTrue(match.top < 92f && match.bottom > 92f && match.left > 150f)
        assertEquals(3, words.find("f").size)
        assertTrue(words.find("tenant").isEmpty())
        assertTrue(text.outline().isEmpty())
        text.close()
    }

    @Test fun `sheet positions map to columns, skipping hidden ones`() {
        val edges = intArrayOf(100, 100, 250)

        assertEquals(0, edges.indexAt(0))
        assertEquals(2, edges.indexAt(100))
        assertNull(edges.indexAt(250))
        assertEquals("Z", columnName(25))
        assertEquals("AA", columnName(26))
    }

    @Test fun `viewport stays inside its content and keeps the zoom point`() {
        val view = Viewport(1000f, 4000f)
        view.resize(500f, 800f, 0f, fitZoom = .5f, minZoom = .5f, maxZoom = 4f)
        view.zoomTo(1f, 250f, 400f)

        assertEquals(250f, view.x, .01f)
        assertEquals(400f, view.y, .01f)
        view.scrollBy(10_000f, -10_000f)
        assertEquals(500f, view.x, .01f)
        assertEquals(0f, view.y, .01f)
    }

    @Test fun `page layout finds the page at a height`() {
        val layout = PageLayout(listOf(PageSize(100, 200), PageSize(100, 200)), gap = 10)

        assertEquals(0, layout.pageAt(205f))
        assertEquals(1, layout.pageAt(210f))
        assertEquals(1, layout.pageAt(9999f))
    }

    @Test fun `reading style goes last in the head`() {
        val html = readingHtml("<html><HEAD><style>p{}</style></HEAD><body/></html>")

        assertTrue(html.indexOf("p{}") < html.indexOf("font-size:17px"))
        assertTrue(html.indexOf("font-size:17px") < html.indexOf("</HEAD>"))
    }

    private fun model(office: FakeOffice, repository: FakeRepository): ViewerViewModel {
        val deps = ViewerDeps(
            repository, office, context.cacheDir, CoroutineScope(Dispatchers.Unconfined),
            openPdf = { FakePages() }, io = Dispatchers.Unconfined,
        )
        return ViewerViewModel("a.docx", deps).also { ShadowLooper.idleMainLooper() }
    }

    private fun repository(text: String) = FakeRepository(
        File(context.cacheDir, "a.docx").apply { writeText(text) }, listOf(item("a.docx", DocKind.WORD)),
    )

    @Test fun `converts once per content`() {
        val office = FakeOffice()
        model(office, repository("first"))
        model(office, repository("first"))
        assertEquals(1, office.conversions)

        model(office, repository("second"))
        assertEquals(2, office.conversions)
    }

    @Test fun `asks for the password until it is right`() {
        val model = model(FakeOffice().apply { password = "right" }, repository("secret"))
        assertEquals(Content.Password(false), model.content)

        model.load("wrong")
        ShadowLooper.idleMainLooper()
        assertEquals(Content.Password(true), model.content)

        model.load("right")
        ShadowLooper.idleMainLooper()
        assertTrue(model.content is Content.Pages)
    }

    @Test fun `a missing file is reported`() {
        val model = model(FakeOffice(), repository("x").apply { missing = true })

        assertEquals(Content.Failed(R.string.error_missing), model.content)
    }
}
