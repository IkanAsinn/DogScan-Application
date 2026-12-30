package com.dogscan.app

import android.content.Context
import android.graphics.Bitmap
import android.media.ExifInterface
import android.net.Uri
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ApplicationProvider
import com.dogscan.app.data.DocItem
import com.dogscan.app.data.DocKind
import com.dogscan.app.data.LocalDocumentRepository
import com.dogscan.app.data.PdfCover
import com.dogscan.app.data.decodeImage
import java.io.ByteArrayInputStream
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode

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

    @Test fun `the same file asked for twice at once is complete both times`() = runBlocking {
        val uri = Uri.parse("content://files/report")
        val text = "content".repeat(5_000)
        shadowOf(context.contentResolver).registerInputStreamSupplier(uri) {
            object : ByteArrayInputStream(text.toByteArray()) {
                override fun read(target: ByteArray, offset: Int, length: Int): Int {
                    Thread.sleep(5)
                    return super.read(target, offset, length)
                }
            }
        }
        val repository = repository()
        val item = DocItem("1", "report.docx", uri.toString(), DocKind.WORD, 1, 1)

        val texts = List(6) { index ->
            async(Dispatchers.IO) {
                // Each one starts while the one before is still copying.
                delay(index * 10L)
                repository.localFile(item).readText()
            }
        }.awaitAll()

        assertTrue(texts.all { it == text })
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) fun `pictures are shown upright`() {
        val photo = File(context.cacheDir, "photo.jpg")
        photo.outputStream().use { createBitmap(40, 30).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        ExifInterface(photo.path).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            saveAttributes()
        }

        val shown = decodeImage(photo, 4096)!!

        assertEquals(30 to 40, shown.width to shown.height)
    }

    @Test fun `unlocked copies do not outlive the app`() {
        val copy = File(context.cacheDir, "protected/1.pdf").apply { parentFile!!.mkdirs(); writeText("secret") }

        AppContainer(context)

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
