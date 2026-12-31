package com.dogscan.app.tools

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.graphics.Path
import android.graphics.PointF
import android.text.format.Formatter
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import com.dogscan.app.R
import com.dogscan.app.scan.export.safeName
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogShapes
import com.tom_roush.pdfbox.contentstream.PDFGraphicsStreamEngine
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImage
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** [dpi] is for pictures as they are placed on their page; [side] limits those whose place is not known. */
enum class Compression(
    @param:StringRes val title: Int, val dpi: Int, val quality: Int, val side: Int,
) {
    HIGH(R.string.compress_high, 220, 85, 2600),
    BALANCED(R.string.compress_balanced, 150, 72, 1750),
    SMALLEST(R.string.compress_smallest, 100, 55, 1170),
}

/**
 * Writes [source] to [out] with smaller pictures. Text and drawings stay as they are. When that does not make the file
 * smaller, [out] is a copy of [source] and the result is false.
 */
fun compressPdf(source: File, out: File, level: Compression, progress: Progress = Progress { _, _ -> }): Boolean {
    PDDocument.load(source, MemoryUsageSetting.setupTempFileOnly()).use { document ->
        val pictures = LinkedHashMap<COSStream, PDResources>()
        val seen = mutableSetOf<COSStream>()
        document.pages.forEach { collect(it.resources, pictures, seen) }
        val placed = HashMap<COSStream, PointF>()
        // A page that cannot be read only leaves the place of its pictures unknown.
        document.pages.forEach { page -> runCatching { Placements(page, placed).processPage(page) } }
        var done = 0
        for ((stream, resources) in pictures) {
            try {
                shrink(stream, resources, placed[stream], level)
            } catch (e: Exception) {
                // This picture stays as it is.
            } catch (e: OutOfMemoryError) {
                // This one too.
            }
            progress.at(++done, pictures.size)
        }
        document.save(out)
    }
    if (out.length() < source.length()) return true
    source.copyTo(out, overwrite = true)
    return false
}

/** All pictures in [resources], also inside form XObjects, each once. */
private fun collect(resources: PDResources?, pictures: MutableMap<COSStream, PDResources>, seen: MutableSet<COSStream>) {
    if (resources == null) return
    for (name in resources.xObjectNames) {
        val objects = resources.cosObject.getCOSDictionary(COSName.XOBJECT)
        val stream = objects?.getDictionaryObject(name) as? COSStream ?: continue
        if (!seen.add(stream)) continue
        when (stream.getCOSName(COSName.SUBTYPE)) {
            COSName.IMAGE -> pictures[stream] = resources
            COSName.FORM -> {
                val inner = stream.getCOSDictionary(COSName.RESOURCES) ?: continue
                collect(PDResources(inner), pictures, seen)
            }
        }
    }
}

/** Notes for each picture the largest size, in points, at which the page shows it. */
private class Placements(page: PDPage, private val sizes: MutableMap<COSStream, PointF>) : PDFGraphicsStreamEngine(page) {
    private val origin = PointF()

    override fun drawImage(image: PDImage) {
        if (image !is PDImageXObject) return
        val matrix = graphicsState.currentTransformationMatrix
        val size = sizes.getOrPut(image.cosObject) { PointF() }
        size.set(max(size.x, matrix.scalingFactorX), max(size.y, matrix.scalingFactorY))
    }

    override fun appendRectangle(p0: PointF, p1: PointF, p2: PointF, p3: PointF) = Unit
    override fun clip(windingRule: Path.FillType) = Unit
    override fun moveTo(x: Float, y: Float) = Unit
    override fun lineTo(x: Float, y: Float) = Unit
    override fun curveTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) = Unit
    override fun getCurrentPoint() = origin
    override fun closePath() = Unit
    override fun endPath() = Unit
    override fun strokePath() = Unit
    override fun fillPath(windingRule: Path.FillType) = Unit
    override fun fillAndStrokePath(windingRule: Path.FillType) = Unit
    override fun shadingFill(shadingName: COSName) = Unit
}

private fun shrink(stream: COSStream, resources: PDResources, placed: PointF?, level: Compression) {
    val width = stream.getInt(COSName.WIDTH)
    val height = stream.getInt(COSName.HEIGHT)
    // Masks, transparency and black-and-white pictures would be damaged by JPEG.
    val bits = stream.getInt(COSName.BITS_PER_COMPONENT)
    if (width <= 0 || height <= 0 || stream.getBoolean(COSName.IMAGE_MASK, false) || bits == 1) return
    if (stream.containsKey(COSName.SMASK) || stream.containsKey(COSName.MASK) || stream.containsKey(COSName.DECODE)) return
    if (stream.getInt(COSName.getPDFName("SMaskInData"), 0) != 0) return
    val components = components(stream.getDictionaryObject(COSName.COLORSPACE), resources) ?: return

    val scale = min(
        1f,
        if (placed != null && placed.x > 0 && placed.y > 0) {
            max(placed.x / width, placed.y / height) * level.dpi / 72
        } else {
            level.side.toFloat() / max(width, height)
        },
    )
    val targetWidth = (width * scale).roundToInt().coerceAtLeast(1)
    val targetHeight = (height * scale).roundToInt().coerceAtLeast(1)

    val filters = PDStream(stream).filters.map { it.name }
    if (COSName.JPX_DECODE.name in filters) return
    val decoded = if (filters.lastOrNull() == COSName.DCT_DECODE.name) {
        // Decoded here, not by PdfBox, so that large photos are read at a smaller size.
        val bytes = PDStream(stream).createInputStream(listOf(COSName.DCT_DECODE.name)).use { it.readBytes() }
        var sample = 1
        while (width / (sample * 2) >= targetWidth && height / (sample * 2) >= targetHeight) sample *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    } else {
        if (bits != 8) return
        readSamples(stream, width, height, components, max(1, min(width / targetWidth, height / targetHeight)))
    } ?: return

    val sized = if (decoded.width == targetWidth && decoded.height == targetHeight) decoded
    else decoded.scale(targetWidth, targetHeight)
    val jpeg = ByteArrayOutputStream()
    val written = sized.compress(Bitmap.CompressFormat.JPEG, level.quality, jpeg)
    for (bitmap in setOf(decoded, sized)) bitmap.recycle()
    if (!written || jpeg.size() >= stream.length) return

    // Changed in place, so that every page and form that uses the picture gets the small one.
    stream.createRawOutputStream().use { jpeg.writeTo(it) }
    stream.setItem(COSName.FILTER, COSName.DCT_DECODE)
    stream.removeItem(COSName.DECODE_PARMS)
    stream.setInt(COSName.WIDTH, targetWidth)
    stream.setInt(COSName.HEIGHT, targetHeight)
    stream.setInt(COSName.BITS_PER_COMPONENT, 8)
    // A JPEG made here always has three colors; a profile for three colors still fits them.
    if (components == 1) stream.setItem(COSName.COLORSPACE, COSName.DEVICERGB)
}

/**
 * 1 for gray, 3 for RGB, null for anything JPEG should not take over. Read from the file itself, because PdfBox on
 * Android takes every color space it does not know for RGB.
 */
private fun components(space: COSBase?, resources: PDResources): Int? {
    var found = space
    if (found is COSName && found != COSName.DEVICERGB && found != COSName.DEVICEGRAY) {
        found = (resources.cosObject.getDictionaryObject(COSName.COLORSPACE) as? COSDictionary)?.getDictionaryObject(found)
    }
    val array = found as? COSArray
    return when {
        found == COSName.DEVICERGB -> 3
        found == COSName.DEVICEGRAY -> 1
        array == null || array.size() < 2 -> null
        array.getObject(0) == COSName.getPDFName("CalRGB") -> 3
        array.getObject(0) == COSName.getPDFName("CalGray") -> 1
        array.getObject(0) == COSName.ICCBASED ->
            (array.getObject(1) as? COSStream)?.getInt(COSName.N)?.takeIf { it == 1 || it == 3 }
        else -> null
    }
}

/** Every [step]th pixel of every [step]th row of an 8-bit picture, read row by row. */
private fun readSamples(stream: COSStream, width: Int, height: Int, components: Int, step: Int): Bitmap {
    val result = createBitmap(width / step, height / step)
    val row = ByteArray(width * components)
    val pixels = IntArray(result.width)
    DataInputStream(stream.createInputStream()).use { input ->
        for (y in 0 until result.height * step) {
            input.readFully(row)
            if (y % step != 0) continue
            for (x in pixels.indices) {
                val at = x * step * components
                val red = row[at].toInt() and 0xFF
                pixels[x] = if (components == 1) AndroidColor.rgb(red, red, red)
                else AndroidColor.rgb(red, row[at + 1].toInt() and 0xFF, row[at + 2].toInt() and 0xFF)
            }
            result.setPixels(pixels, 0, result.width, 0, y / step, result.width, 1)
        }
    }
    return result
}

@Composable
fun CompressScreen(source: ToolSource, work: ToolWork, onBack: () -> Unit) {
    var level by rememberSaveable { mutableStateOf(Compression.BALANCED) }
    val context = LocalContext.current
    val size = Formatter.formatShortFileSize(context, source.pdf.length())
    val fileName = stringResource(R.string.compress_name, source.name)
    ToolScaffold(
        stringResource(R.string.tool_compress), source.name, onBack, stringResource(R.string.compress_action),
        {
            val chosen = level
            work.run { progress ->
                val out = File(work.folder, "${safeName(fileName, "Compressed")}.pdf")
                val before = source.pdf.length()
                val note = if (compressPdf(source.pdf, out, chosen, progress)) context.getString(
                    R.string.compress_note, Formatter.formatShortFileSize(context, before),
                    Formatter.formatShortFileSize(context, out.length()), (100 - out.length() * 100 / before).toInt(),
                ) else context.getString(R.string.compress_same)
                ToolResult.Document(out, note)
            }
        },
    ) { modifier ->
        Column(modifier) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                PagePicture(source.pages, 0, 600, stringResource(R.string.scan_page_number, 1))
            }
            Column(
                Modifier.fillMaxWidth().background(DogColors.Surface).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(R.string.compress_now, size), style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Compression.entries.forEach { choice ->
                        val on = choice == level
                        Column(
                            Modifier.weight(1f).heightIn(min = 56.dp).clip(DogShapes.Main)
                                .border(if (on) 1.5.dp else 1.dp, if (on) DogColors.Ink else DogColors.Border, DogShapes.Main)
                                .selectable(on, role = Role.RadioButton) { level = choice }.padding(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                stringResource(choice.title),
                                style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
                            )
                            Text(
                                stringResource(R.string.compress_dpi, choice.dpi), color = DogColors.Muted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
    }
}
