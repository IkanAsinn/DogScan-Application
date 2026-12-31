package com.dogscan.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dogscan.app.scan.export.MlKitTextReader
import com.dogscan.app.scan.export.PageSize
import com.dogscan.app.scan.export.writePdf
import com.dogscan.app.scan.imaging.Cut
import com.dogscan.app.scan.imaging.Finish
import com.dogscan.app.scan.imaging.OpenCvImaging
import com.dogscan.app.viewer.PdfPageDocument
import com.dogscan.app.viewer.PdfText
import com.dogscan.app.viewer.renderPage
import com.dogscan.scan.Look
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import java.io.File
import kotlin.math.hypot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The real models, OpenCV, text recognition and PDF code on a device, with a photo the test draws itself. */
@RunWith(AndroidJUnit4::class)
class ScanOnDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val out = File(context.getExternalFilesDir(null), "out").apply { mkdirs() }
    private val corners = floatArrayOf(300f, 260f, 2050f, 330f, 1980f, 2820f, 230f, 2740f)
    private val words = listOf("Residential lease", "This agreement is made between", "the owner and the tenant of", "the house on Garden Street",
        "The rent is due on the first", "day of every month and is", "paid by bank transfer", "Both parties keep a copy")

    private fun <T> timed(name: String, block: () -> T): T {
        val start = System.nanoTime()
        return block().also { Log.i("ScanTest", "$name ${(System.nanoTime() - start) / 1_000_000} ms") }
    }

    /** A page of text on a dark table, seen at an angle, with a shadow over its left side. */
    private fun photo(): File {
        val page = Bitmap.createBitmap(1240, 1754, Bitmap.Config.ARGB_8888)
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(30, 30, 35); textSize = 58f }
        Canvas(page).apply {
            drawColor(Color.rgb(236, 233, 226))
            words.forEachIndexed { i, text -> drawText(text, 130f, 240f + i * 160f, ink) }
        }
        val photo = Bitmap.createBitmap(2300, 3066, Bitmap.Config.ARGB_8888)
        Canvas(photo).apply {
            drawColor(Color.rgb(82, 60, 44))
            val matrix = Matrix()
            matrix.setPolyToPoly(floatArrayOf(0f, 0f, 1240f, 0f, 1240f, 1754f, 0f, 1754f), 0, corners, 0, 4)
            drawBitmap(page, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
            val shadow = LinearGradient(0f, 0f, 1800f, 0f, Color.argb(130, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            drawPaint(Paint().apply { shader = shadow })
        }
        return File(out, "photo.jpg").also { file -> file.outputStream().use { photo.compress(Bitmap.CompressFormat.JPEG, 92, it) } }
    }

    @Test
    fun photoBecomesSearchablePdf() {
        val imaging = OpenCvImaging.get(context)
        val photo = photo()
        val found = timed("find page") { imaging.findPage(photo) }
        assertNotNull(found)
        found!!.quad.corners.forEachIndexed { i, corner ->
            val off = hypot(corner.x - corners[i * 2], corner.y - corners[i * 2 + 1])
            assertTrue("Corner $i is $off px off", off < 30)
        }
        val live = Bitmap.createScaledBitmap(BitmapFactory.decodeFile(photo.path), 480, 640, true)
        assertNotNull(imaging.findPageFast(live))
        timed("live outline, 5 frames") { repeat(5) { imaging.findPageFast(live) } }

        val cut = File(out, "cut.jpg")
        timed("cut and flatten") { imaging.cut(photo, Cut(found.quad, flatten = true), cut) }
        val looks = Look.entries.map { look ->
            File(out, "${look.name.lowercase()}.jpg").also { file ->
                timed("finish $look") { imaging.finish(cut, Finish(look, 1f, true), file) }
            }
        }
        val clean = BitmapFactory.decodeFile(looks[Look.CLEAN.ordinal].path)
        for (x in listOf(.06f, .5f, .94f)) {
            val paper = clean.getPixel((clean.width * x).toInt(), (clean.height * .9f).toInt())
            assertTrue("Paper is not white at $x", Color.red(paper) > 240 && Color.green(paper) > 240 && Color.blue(paper) > 240)
        }

        PDFBoxResourceLoader.init(context)
        val pdf = File(out, "scan.pdf")
        val text = timed("pdf with text") { writePdf(looks.drop(Look.CLEAN.ordinal).take(2).asSequence(), PageSize.A4, pdf, MlKitTextReader()) }
        words.forEach { assertTrue("Not recognized: $it in $text", it.lowercase() in text.lowercase()) }
        runBlocking {
            val document = PdfPageDocument.open(pdf)
            assertEquals(2, document.sizes.size)
            document.renderPage(0, 600).let { page -> File(out, "pdf.png").outputStream().use { page.compress(Bitmap.CompressFormat.PNG, 90, it) } }
            document.close()
            val hits = PdfText(pdf).page(0).find("Garden Street")
            assertEquals(1, hits.size)
        }
    }
}
