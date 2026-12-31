package com.dogscan.app.tools

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import com.dogscan.app.R
import com.dogscan.app.ui.IconAction
import com.dogscan.app.viewer.PageDocument
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A picture laid on a page as the viewer shows it: its center and size in page units from the top left corner,
 * turned counterclockwise by [angle] degrees.
 */
data class Placed(val x: Float, val y: Float, val width: Float, val height: Float, val angle: Float = 0f) {
    private val cos get() = abs(cos(Math.toRadians(angle.toDouble()))).toFloat()
    private val sin get() = abs(sin(Math.toRadians(angle.toDouble()))).toFloat()

    /** The size of the upright box around the turned picture. */
    val boundsWidth get() = width * cos + height * sin
    val boundsHeight get() = width * sin + height * cos

    /** Moved, and made smaller if needed, so that all of it is on the page. */
    fun inside(pageWidth: Float, pageHeight: Float): Placed {
        val scale = minOf(1f, pageWidth / boundsWidth, pageHeight / boundsHeight)
        val halfWidth = boundsWidth * scale / 2
        val halfHeight = boundsHeight * scale / 2
        return copy(
            x = x.coerceIn(halfWidth, maxOf(halfWidth, pageWidth - halfWidth)),
            y = y.coerceIn(halfHeight, maxOf(halfHeight, pageHeight - halfHeight)),
            width = width * scale, height = height * scale,
        )
    }
}

/** The visible box of a PDF page and the clockwise turn with which it is shown. */
class PageFrame(val left: Float, val bottom: Float, val width: Float, val height: Float, rotation: Int) {
    val rotation = (rotation % 360 + 360) % 360
    private val sideways = this.rotation % 180 != 0
    val viewWidth get() = if (sideways) height else width
    val viewHeight get() = if (sideways) width else height

    constructor(page: PDPage) : this(
        page.cropBox.lowerLeftX, page.cropBox.lowerLeftY, page.cropBox.width, page.cropBox.height, page.rotation,
    )

    /** A point of the shown page in the coordinates of the PDF. */
    fun toPdf(x: Float, y: Float): Pair<Float, Float> = when (rotation) {
        90 -> left + y to bottom + x
        180 -> left + width - x to bottom + y
        270 -> left + width - y to bottom + height - x
        else -> left + x to bottom + height - y
    }

    /** The matrix (a, b, c, d, e, f) that draws an image at [placed]. */
    fun matrix(placed: Placed): FloatArray {
        val radians = Math.toRadians(placed.angle.toDouble())
        val cos = cos(radians).toFloat()
        val sin = sin(radians).toFloat()
        // A corner of the image; u goes right and v goes up, both from 0 to 1.
        fun corner(u: Int, v: Int): Pair<Float, Float> {
            val dx = (u - .5f) * placed.width
            val up = (v - .5f) * placed.height
            return toPdf(placed.x + dx * cos - up * sin, placed.y - (dx * sin + up * cos))
        }
        val (e, f) = corner(0, 0)
        val (rightX, rightY) = corner(1, 0)
        val (topX, topY) = corner(0, 1)
        return floatArrayOf(rightX - e, rightY - f, topX - e, topY - f, e, f)
    }
}

/** A picture, named by [image], at a place on one page. */
data class PageStamp(val image: String, val place: Placed)

/**
 * Writes [source] to [out] with the [stamps] of each page, which get the page number and the size of the shown page.
 * Every picture of [load] is stored once, however often it is used.
 */
fun stampPdf(
    source: File, out: File, progress: Progress, opacity: Float, load: (String) -> Bitmap,
    stamps: (page: Int, width: Float, height: Float) -> List<PageStamp>,
) {
    PDDocument.load(source, MemoryUsageSetting.setupTempFileOnly()).use { document ->
        val images = HashMap<String, PDImageXObject>()
        val state = PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = opacity }
        val count = document.numberOfPages
        for (index in 0 until count) {
            val page = document.getPage(index)
            val frame = PageFrame(page)
            val marks = stamps(index, frame.viewWidth, frame.viewHeight)
            if (marks.isNotEmpty()) {
                PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true, true).use { content ->
                    if (opacity < 1f) content.setGraphicsStateParameters(state)
                    for (mark in marks) {
                        val image = images.getOrPut(mark.image) {
                            val bitmap = load(mark.image)
                            LosslessFactory.createFromImage(document, bitmap).also { bitmap.recycle() }
                        }
                        val m = frame.matrix(mark.place)
                        content.drawImage(image, Matrix(m[0], m[1], m[2], m[3], m[4], m[5]))
                    }
                }
            }
            progress.at(index + 1, count)
        }
        document.save(out)
    }
}

/** One line of text in any script, drawn by Android on a transparent picture that is just big enough. */
fun textBitmap(text: String, color: Int): Bitmap {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        this.color = color
        textSize = 200f
        isFakeBoldText = true
    }
    paint.textSize *= min(1f, 2000f / maxOf(1f, paint.measureText(text)))
    val bounds = Rect().also { paint.getTextBounds(text, 0, text.length, it) }
    val metrics = paint.fontMetrics
    val left = min(0f, bounds.left.toFloat()) - 4
    val right = maxOf(paint.measureText(text), bounds.right.toFloat()) + 4
    val top = min(metrics.ascent, bounds.top.toFloat())
    val bottom = maxOf(metrics.descent, bounds.bottom.toFloat())
    val bitmap = createBitmap(ceil(right - left).toInt().coerceAtLeast(1), ceil(bottom - top).toInt().coerceAtLeast(1))
    Canvas(bitmap).drawText(text, -left, -top, paint)
    return bitmap
}

/**
 * The page as large as it fits, with a switcher when there are more pages. [overlay] is drawn over the whole area and gets
 * where the page is in it, in pixels, and the pixels per page unit.
 */
@Composable
fun PagePreview(
    pages: PageDocument, page: Int, onPage: (Int) -> Unit, modifier: Modifier = Modifier,
    overlay: @Composable (origin: IntOffset, scale: Float, width: Int, height: Int) -> Unit,
) = Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
    val count = pages.sizes.size
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val size = pages.sizes[page]
        // The side margin keeps marks and their handles away from the back gesture at the screen edges.
        val margin = with(LocalDensity.current) { 28.dp.toPx() }
        val scale = min(
            (constraints.maxWidth - 2 * margin) / size.width, (constraints.maxHeight - margin / 2) / size.height,
        ).coerceAtLeast(.01f)
        val width = (size.width * scale).roundToInt().coerceAtLeast(1)
        val height = (size.height * scale).roundToInt().coerceAtLeast(1)
        val origin = IntOffset((constraints.maxWidth - width) / 2, (constraints.maxHeight - height) / 2)
        with(LocalDensity.current) {
            PagePicture(
                pages, page, width, stringResource(R.string.scan_page_number, page + 1),
                Modifier.offset { origin }.size(width.toDp(), height.toDp()),
            )
        }
        overlay(origin, scale, width, height)
    }
    if (count > 1) Row(
        Modifier.padding(bottom = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconAction(
            R.drawable.ic_chevron_right, stringResource(R.string.marks_previous_page), { onPage(page - 1) },
            Modifier.rotate(180f), enabled = page > 0,
        )
        Text("${page + 1}/$count", style = MaterialTheme.typography.labelLarge)
        IconAction(
            R.drawable.ic_chevron_right, stringResource(R.string.marks_next_page), { onPage(page + 1) },
            enabled = page < count - 1,
        )
    }
}
