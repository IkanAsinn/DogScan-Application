package com.dogscan.app.tools

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import com.dogscan.app.R
import com.dogscan.app.scan.export.ImageType
import com.dogscan.app.scan.export.safeName
import com.dogscan.app.scan.imaging.saveJpeg
import com.dogscan.app.ui.SegmentedChoice
import com.dogscan.app.ui.ToolAction
import com.dogscan.app.viewer.PageDocument
import com.dogscan.app.viewer.PageSize
import com.dogscan.app.viewer.renderPage
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt
import kotlinx.coroutines.ensureActive

/** Draws the [selected] pages (numbers from 0) as picture files in [folder], named after [name] and the page number. */
suspend fun exportImages(
    pages: PageDocument, selected: List<Int>, type: ImageType, high: Boolean, name: String, folder: File, progress: Progress,
): List<File> {
    folder.deleteRecursively()
    folder.mkdirs()
    return selected.mapIndexed { index, page ->
        coroutineContext.ensureActive()
        progress.at(index, selected.size)
        val size = pages.sizes[page]
        val width = if (high) pixelWidth(size, 300, 5000) else pixelWidth(size, 150, 2500)
        val bitmap = pages.renderPage(page, width)
        val file = File(folder, "$name page ${page + 1}.${type.extension}")
        if (type == ImageType.JPG) bitmap.saveJpeg(file, 92)
        else file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        bitmap.recycle()
        file
    }
}

@Composable
fun ToImagesScreen(source: ToolSource, work: ToolWork, onBack: () -> Unit) {
    val count = source.pages.sizes.size
    var selected by rememberSaveable { mutableStateOf(IntArray(count) { it }) }
    var png by rememberSaveable { mutableStateOf(false) }
    var high by rememberSaveable { mutableStateOf(false) }
    val chosen = remember(selected) { selected.toSet() }
    val all = chosen.size == count
    ToolScaffold(
        stringResource(R.string.tool_to_images),
        pluralStringResource(R.plurals.convert_selected, chosen.size, chosen.size), onBack,
        stringResource(R.string.convert_action),
        onAction = {
            val pages = selected.sorted()
            val type = if (png) ImageType.PNG else ImageType.JPG
            val fine = high
            work.run { progress ->
                val name = safeName(source.name, "DogScan")
                val files = exportImages(source.pages, pages, type, fine, name, File(work.folder, "images"), progress)
                ToolResult.Pictures(files, type, numbers = pages.map { it + 1 })
            }
        },
        actionEnabled = chosen.isNotEmpty(),
        tools = {
            val label = if (all) R.string.convert_select_none else R.string.convert_select_all
            ToolAction(R.drawable.ic_check, stringResource(label), {
                selected = if (all) IntArray(0) else IntArray(count) { it }
            })
        },
    ) { modifier ->
        Column(modifier) {
            PagePicker(source.pages, chosen, { page ->
                selected = (if (page in chosen) chosen - page else chosen + page).toIntArray()
            }, Modifier.weight(1f))
            Panel(null) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SegmentedChoice(listOf("JPG", "PNG"), if (png) 1 else 0, { png = it == 1 }, Modifier.weight(2f))
                    SegmentedChoice(
                        listOf(stringResource(R.string.convert_standard), stringResource(R.string.convert_high)),
                        if (high) 1 else 0, { high = it == 1 }, Modifier.weight(3f),
                    )
                }
            }
        }
    }
}

private const val LONG_WIDTH = 1240
private const val READABLE_WIDTH = 480

/** Keeps a 1240 pixel wide picture below 80 MB of 16 bit pixels, and JPEG readers content. */
private const val LONG_HEIGHT = 32_000
private const val GAP = 8

/** One picture of a long image: which pages, how wide, and how tall each of them is in it. */
data class LongPart(val pages: IntRange, val width: Int, val heights: List<Int>) {
    val height get() = heights.sum() + GAP * (heights.size - 1)
}

/**
 * One picture 1240 pixels wide, narrower when it would get too tall. When its text would get too small to read that way,
 * several pictures.
 */
fun planLongImage(sizes: List<PageSize>): List<LongPart> {
    fun heights(pages: IntRange, width: Int) =
        pages.map { (width.toDouble() * sizes[it].height / sizes[it].width).roundToInt().coerceAtLeast(1) }

    /** The widest at which these pages are not too tall. */
    fun fit(pages: IntRange): LongPart {
        var part = LongPart(pages, LONG_WIDTH, heights(pages, LONG_WIDTH))
        while (part.height > LONG_HEIGHT && part.width > 1) {
            val gaps = GAP * (part.heights.size - 1)
            val scaled = (part.width.toLong() * (LONG_HEIGHT - gaps) / (part.height - gaps)).toInt()
            val width = scaled.coerceAtMost(part.width - 1).coerceAtLeast(1)
            part = LongPart(pages, width, heights(pages, width))
        }
        return part
    }

    // Beyond this many pages even the narrowest readable picture is too tall.
    if (sizes.size * GAP < LONG_HEIGHT) {
        val whole = fit(sizes.indices)
        if (whole.width >= READABLE_WIDTH) return listOf(whole)
    }
    val parts = mutableListOf<LongPart>()
    var first = 0
    var height = 0
    heights(sizes.indices, LONG_WIDTH).forEachIndexed { index, tall ->
        if (index > first && height + GAP + tall > LONG_HEIGHT) {
            parts += fit(first until index)
            first = index
            height = 0
        }
        height += (if (index > first) GAP else 0) + tall
    }
    parts += fit(first until sizes.size)
    return parts
}

/** Draws the pages below each other into JPEG files in [folder]. */
suspend fun writeLongImages(pages: PageDocument, name: String, folder: File, progress: Progress): List<File> {
    folder.deleteRecursively()
    folder.mkdirs()
    val parts = planLongImage(pages.sizes)
    return parts.mapIndexed { number, part ->
        val long = createBitmap(part.width, part.height, Bitmap.Config.RGB_565)
        val canvas = Canvas(long)
        canvas.drawColor(Color.rgb(200, 205, 212))
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        var top = 0
        part.pages.forEachIndexed { index, page ->
            coroutineContext.ensureActive()
            progress.at(page, pages.sizes.size)
            val bitmap = pages.render(
                page, android.graphics.RectF(0f, 0f, pages.sizes[page].width.toFloat(), pages.sizes[page].height.toFloat()),
                part.width, part.heights[index],
            )
            canvas.drawBitmap(bitmap, 0f, top.toFloat(), paint)
            bitmap.recycle()
            top += part.heights[index] + GAP
        }
        val file = File(folder, if (parts.size == 1) "$name.jpg" else "$name ${number + 1}.jpg")
        long.saveJpeg(file, 90)
        long.recycle()
        file
    }
}

@Composable
fun LongImageScreen(source: ToolSource, work: ToolWork, onBack: () -> Unit) {
    val count = source.pages.sizes.size
    val parts = remember(source) { planLongImage(source.pages.sizes) }
    ToolScaffold(
        stringResource(R.string.tool_long_image), source.name, onBack, stringResource(R.string.convert_action),
        onAction = {
            work.run { progress ->
                val name = safeName(source.name, "DogScan")
                ToolResult.Pictures(writeLongImages(source.pages, name, File(work.folder, "long"), progress), ImageType.JPG)
            }
        },
    ) { modifier ->
        Column(modifier) {
            FirstPages(source, Modifier.weight(1f), limit = count, gap = 2.dp)
            Panel(
                if (parts.size == 1) {
                    pluralStringResource(R.plurals.convert_long_note, count, count, parts[0].width, parts[0].height)
                } else {
                    stringResource(R.string.convert_long_split, parts.size)
                },
            )
        }
    }
}
