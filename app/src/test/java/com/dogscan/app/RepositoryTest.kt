package com.dogscan.app

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ApplicationProvider
import com.dogscan.app.data.DocKind
import com.dogscan.app.data.LocalDocumentRepository
import com.dogscan.app.data.PdfCover
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RepositoryTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun repository() = LocalDocumentRepository(context, CoroutineScope(Dispatchers.Unconfined), PdfCover { _, width -> createBitmap(width, width) })

    private fun outside(name: String, text: String = "content") = File(context.cacheDir, name).apply { writeText(text) }

    @Test fun `copies a file it cannot keep and remembers it after a restart`() = runBlocking {
        val source = outside("report.docx")
        val item = repository().open(Uri.fromFile(source))
        source.delete()

        val again = repository()
        assertEquals(DocKind.WORD, item.kind)
        assertEquals(7, item.sizeBytes)
        assertEquals(listOf(item), again.recent.value)
        assertEquals("content", again.localFile(item).readText())
    }

    @Test fun `opening again moves to the top without a second entry`() = runBlocking {
        val repository = repository()
        val first = repository.open(Uri.fromFile(outside("a.pdf")))
        Thread.sleep(5)
        repository.open(Uri.fromFile(outside("b.pdf")))
        Thread.sleep(5)
        repository.open(Uri.parse(first.uri))

        assertEquals(listOf("a.pdf", "b.pdf"), repository.recent.value.map { it.name })
    }

    @Test fun `search finds names first, then text inside, ignoring case`() = runBlocking {
        val repository = repository()
        val inside = repository.open(Uri.fromFile(outside("notes.txt")))
        repository.indexText(inside, "The Budget for next year")
        Thread.sleep(5)
        repository.open(Uri.fromFile(outside("other.txt")))
        repository.open(Uri.fromFile(outside("budget.xlsx")))

        assertEquals(listOf("budget.xlsx", "notes.txt"), repository.search("BUDGET").map { it.name })
        assertEquals(3, repository.search(" ").size)
    }

    @Test fun `forget removes the copy but never the user's file or a scan`() = runBlocking {
        val repository = repository()
        val source = outside("keep.pdf")
        val copied = repository.open(Uri.fromFile(source))
        val copy = repository.localFile(copied)
        val scan = File(context.filesDir, "documents/scan.pdf").apply {
            parentFile!!.mkdirs()
            writeText("scan")
        }
        val scanned = repository.open(Uri.fromFile(scan), scanned = true)

        repository.forget(copied)
        repository.forget(scanned)

        assertTrue(repository.recent.value.isEmpty())
        assertTrue(source.exists())
        assertTrue(scan.exists())
        assertFalse(copy.exists())
    }

    @Test fun `makes a thumbnail for a PDF and keeps one saved by the viewer`() = runBlocking {
        val repository = repository()
        val pdf = repository.open(Uri.fromFile(outside("a.pdf")))
        val word = repository.open(Uri.fromFile(outside("a.docx")))

        assertNotNull(repository.thumbnail(pdf))
        assertNull(repository.thumbnail(word))
        repository.saveThumbnail(word, createBitmap(10, 10, Bitmap.Config.ARGB_8888))
        assertNotNull(repository.thumbnail(word))
    }
}
