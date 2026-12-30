package com.dogscan.app.scan.imaging

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import java.io.File
import kotlin.math.roundToInt

/** Both sides of a card on one A4 sheet at real size (ISO ID-1, 85.6 x 54 mm). */
object IdCardSheet {
    private const val DPI = 300
    private fun px(mm: Float) = (mm / 25.4f * DPI).roundToInt()

    val width = px(210f)
    val height = px(297f)
    private val cardWidth = px(85.6f)
    private val cardHeight = px(54f)

    /** Front above back, centered on the upper part of the sheet. */
    fun places(): List<RectF> = List(2) { index ->
        val left = (width - cardWidth) / 2f
        val top = px(50f + index * 74f).toFloat()
        RectF(left, top, left + cardWidth, top + cardHeight)
    }

    fun compose(cards: List<File>, out: File, maxSide: Int = Int.MAX_VALUE) {
        val scale = minOf(1f, maxSide.toFloat() / height)
        val sheet = Bitmap.createBitmap((width * scale).roundToInt(), (height * scale).roundToInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet).apply {
            drawColor(Color.WHITE)
            scale(scale, scale)
        }
        cards.zip(places()).forEach { (file, place) ->
            var card = decodeSampled(file, cardWidth * 2) ?: return@forEach
            // Cards are landscape, a side photographed upright is turned.
            if (card.height > card.width) card = card.turned(90)
            canvas.drawBitmap(card, null, place, Paint(Paint.FILTER_BITMAP_FLAG))
            card.recycle()
        }
        sheet.saveJpeg(out)
        sheet.recycle()
    }
}
