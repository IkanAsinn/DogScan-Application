package com.dogscan.app.scan

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.net.Uri
import com.dogscan.app.data.DocItem
import com.dogscan.app.data.DocKind
import com.dogscan.app.data.DocumentRepository
import com.dogscan.app.scan.imaging.Cut
import com.dogscan.app.scan.imaging.Finish
import com.dogscan.app.scan.imaging.Imaging
import com.dogscan.app.scan.imaging.saveJpeg
import com.dogscan.scan.Corner
import com.dogscan.scan.FoundPage
import com.dogscan.scan.Look
import com.dogscan.scan.Quad
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow

/** Pictures drawn for the tests: a letter on a desk, and the same letter flat. */
object Samples {
    val quad = Quad(Corner(110f, 130f), Corner(640f, 100f), Corner(700f, 900f), Corner(60f, 915f))
    private const val WARM = 0xFFEADFC6.toInt()

    fun photo(width: Int = 750, height: Int = 1000, shadow: Boolean = true): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(0xFF6B5A48.toInt())
        canvas.scale(width / 750f, height / 1000f)
        val path = Path().apply {
            moveTo(quad.topLeft.x, quad.topLeft.y)
            quad.corners.drop(1).forEach { lineTo(it.x, it.y) }
            close()
        }
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = WARM })
        canvas.save()
        canvas.translate(120f, 130f)
        lines(canvas, 520f, 760f)
        canvas.restore()
        if (shadow) canvas.drawCircle(560f, 760f, 260f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x70201508 })
        return bitmap
    }

    fun page(paper: Int = Color.WHITE, shadow: Boolean = false, title: String = "RESIDENTIAL LEASE"): Bitmap {
        val bitmap = Bitmap.createBitmap(707, 1000, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(paper)
        lines(canvas, 707f, 1000f, title)
        if (shadow) {
            val paint = Paint().apply {
                shader = LinearGradient(707f, 1000f, 100f, 200f, 0x90201508.toInt(), 0, Shader.TileMode.CLAMP)
            }
            canvas.drawRect(0f, 0f, 707f, 1000f, paint)
        }
        return bitmap
    }

    private fun lines(canvas: Canvas, width: Float, height: Float, title: String = "RESIDENTIAL LEASE") {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF16181D.toInt()
            textSize = width * .048f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        canvas.drawText(title, width / 2, height * .1f, paint)
        paint.textAlign = Paint.Align.LEFT
        paint.isFakeBoldText = false
        paint.textSize = width * .032f
        repeat(16) { canvas.drawText("This agreement is made between both parties", width * .11f, height * (.17f + it * .038f), paint) }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = width * .006f
        paint.color = 0xFF2546A0.toInt()
        canvas.drawCircle(width * .27f, height * .84f, width * .075f, paint)
    }
}

class FakeImaging(var found: FoundPage? = FoundPage(Samples.quad, .9f), var canMerge: Boolean = true) : Imaging {
    val cuts = mutableListOf<Cut>()
    val finishes = mutableListOf<Finish>()

    override fun findPage(photo: File) = found

    override fun findPageFast(frame: Bitmap) = found

    override fun cut(photo: File, cut: Cut, out: File) {
        cuts += cut
        Samples.page(0xFFEADFC6.toInt(), shadow = true).saveJpeg(out)
    }

    override fun finish(cut: File, finish: Finish, out: File, maxSide: Int) {
        finishes += finish
        Samples.page(title = if (finish.look == Look.BLACK_WHITE) "BLACK AND WHITE" else "RESIDENTIAL LEASE").saveJpeg(out)
    }

    override fun merge(flashOff: File, flashOn: File, out: File): Boolean {
        if (canMerge) Samples.photo(shadow = false).saveJpeg(out)
        return canMerge
    }
}

class FakeDocuments : DocumentRepository {
    override val recent = MutableStateFlow(emptyList<DocItem>())
    val opened = mutableListOf<Uri>()
    val indexed = mutableListOf<String>()

    override suspend fun open(uri: Uri, scanned: Boolean): DocItem {
        opened += uri
        return DocItem("1", "scan.pdf", uri.toString(), DocKind.PDF, 1, 1, scanned)
    }

    override fun find(id: String): DocItem? = null
    override suspend fun localFile(item: DocItem) = File(item.uri)
    override suspend fun thumbnail(item: DocItem): File? = null
    override suspend fun indexText(item: DocItem, text: String) {
        indexed += text
    }

    override suspend fun search(query: String) = emptyList<DocItem>()
    override suspend fun forget(item: DocItem) = Unit
}
