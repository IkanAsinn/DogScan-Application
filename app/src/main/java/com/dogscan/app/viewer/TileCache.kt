package com.dogscan.app.viewer

import android.graphics.Bitmap
import android.graphics.RectF
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

private const val TILE = 512
private const val PREVIEW = 480

/** A zoom of 0 marks the low resolution picture of a whole block. */
data class TileKey(val block: Int, val zoom: Float, val column: Int, val row: Int)

class Tile(val key: TileKey, val area: RectF, val width: Int, val height: Int)

/**
 * Renders the tiles that are on screen, one at a time, and keeps a bounded number of them. A block is one page or
 * one sheet. Bitmaps are left to the garbage collector, a frame may still be drawing an evicted one.
 */
class TileCache(
    scope: CoroutineScope,
    private val render: suspend (Tile) -> Bitmap,
    maxBytes: Int = (Runtime.getRuntime().maxMemory() / 5).coerceAtMost(96L shl 20).toInt(),
) {
    private val cache = object : LruCache<TileKey, ImageBitmap>(maxBytes) {
        override fun sizeOf(key: TileKey, value: ImageBitmap) = value.width * value.height * 4
    }
    private val failed = mutableSetOf<TileKey>()
    private var wanted = emptyList<Tile>()
    private val signal = Channel<Unit>(Channel.CONFLATED)

    /** Changes whenever a tile arrives, so that reading it redraws. */
    var version by mutableIntStateOf(0)
        private set

    init {
        scope.launch {
            for (ignored in signal) {
                // Each tile once per request: a cache too small for the screen must not loop.
                val done = mutableSetOf<TileKey>()
                while (true) {
                    val next = wanted.firstOrNull { it.key !in done && it.key !in failed && cache[it.key] == null } ?: break
                    done += next.key
                    try {
                        cache.put(next.key, render(next).asImageBitmap())
                        version++
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failed += next.key
                    }
                }
            }
        }
    }

    operator fun get(key: TileKey): ImageBitmap? = cache[key]

    /** Forgets everything, also which tiles could not be drawn. For when the document was opened again. */
    fun clear() {
        cache.evictAll()
        failed.clear()
        wanted = emptyList()
        version++
    }

    fun request(tiles: List<Tile>) {
        wanted = tiles
        signal.trySend(Unit)
    }
}

/** Where and how sharp a block is drawn: its top left corner at [origin], [zoom] screen pixels per unit. */
class BlockPlacement(
    val block: Int, val width: Int, val height: Int, val origin: Offset, val zoom: Float,
    val renderZoom: Float, val previousZoom: Float, val preview: Boolean,
)

/** Draws the tiles of one block inside [clip] and adds the missing ones to [missing]. */
fun DrawScope.drawBlock(cache: TileCache, placement: BlockPlacement, clip: Rect, missing: MutableList<Tile>) = with(placement) {
    val visible = Rect(
        maxOf(0f, (clip.left - origin.x) / zoom), maxOf(0f, (clip.top - origin.y) / zoom),
        minOf(width.toFloat(), (clip.right - origin.x) / zoom), minOf(height.toFloat(), (clip.bottom - origin.y) / zoom),
    )
    if (visible.width <= 0f || visible.height <= 0f || renderZoom <= 0f) return@with

    fun draw(image: ImageBitmap, area: RectF) {
        val left = (origin.x + area.left * zoom).roundToInt()
        val top = (origin.y + area.top * zoom).roundToInt()
        val right = (origin.x + area.right * zoom).roundToInt()
        val bottom = (origin.y + area.bottom * zoom).roundToInt()
        drawImage(image, dstOffset = IntOffset(left, top), dstSize = IntSize(right - left, bottom - top))
    }

    /** Tiles on a grid of whole units, so that neighbours meet exactly. */
    fun tiles(level: Float, action: (Tile) -> Unit) {
        val step = ceil(TILE / level).toInt()
        for (row in floor(visible.top / step).toInt() until ceil(visible.bottom / step).toInt()) {
            for (column in floor(visible.left / step).toInt() until ceil(visible.right / step).toInt()) {
                val area = RectF(
                    column * step.toFloat(), row * step.toFloat(),
                    minOf(width, (column + 1) * step).toFloat(), minOf(height, (row + 1) * step).toFloat(),
                )
                action(Tile(TileKey(block, level, column, row), area,
                    ceil(area.width() * level).toInt().coerceAtLeast(1), ceil(area.height() * level).toInt().coerceAtLeast(1)))
            }
        }
    }

    clipRect(clip.left, clip.top, clip.right, clip.bottom) {
        if (preview) {
            val key = TileKey(block, 0f, 0, 0)
            val area = RectF(0f, 0f, width.toFloat(), height.toFloat())
            val image = cache[key]
            if (image != null) draw(image, area)
            else {
                val scale = PREVIEW.toFloat() / maxOf(width, height)
                missing += Tile(key, area, (width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1))
            }
        }
        if (previousZoom > 0f && previousZoom != renderZoom) tiles(previousZoom) { tile ->
            cache[tile.key]?.let { draw(it, tile.area) }
        }
        tiles(renderZoom) { tile ->
            val image = cache[tile.key]
            if (image != null) draw(image, tile.area)
            // Far into a pinch out, tiles at the old sharpness would be far too many.
            else if (zoom >= renderZoom * .5f) missing += tile
        }
    }
}
