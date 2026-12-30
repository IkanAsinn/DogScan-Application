package com.dogscan.app.viewer

import android.graphics.RectF
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue

/**
 * Scroll and zoom over a content of fixed size. [zoom] is screen pixels per content unit, [x] and [y] are the scroll
 * position in screen pixels. Lives in the view model, so it survives rotation.
 */
class Viewport(private val contentWidth: Float, private val contentHeight: Float, private val centered: Boolean = true) {
    var zoom by mutableFloatStateOf(0f)
        private set
    var x by mutableFloatStateOf(0f)
        private set
    var y by mutableFloatStateOf(0f)
        private set
    var width by mutableFloatStateOf(0f)
        private set
    var height by mutableFloatStateOf(0f)
        private set

    /** The zoom the sharp tiles are drawn for. Follows [zoom] when a gesture ends. */
    var renderZoom by mutableFloatStateOf(0f)
        private set
    var previousZoom by mutableFloatStateOf(0f)
        private set

    private var padding = 0f
    private var minZoom = 0f
    private var maxZoom = Float.MAX_VALUE
    var fitZoom = 1f
        private set

    val ready get() = zoom > 0f

    /** Called with the size of the screen area. [startZoom] applies the first time only. */
    fun resize(width: Float, height: Float, padding: Float, fitZoom: Float, minZoom: Float, maxZoom: Float, startZoom: Float = fitZoom) {
        if (width <= 0f || height <= 0f || width == this.width && height == this.height) return
        val relative = if (ready) zoom / this.fitZoom else 0f
        val top = if (ready) y / zoom else 0f
        this.width = width
        this.height = height
        this.padding = padding
        this.fitZoom = fitZoom
        this.minZoom = minZoom
        this.maxZoom = maxZoom
        if (relative == 0f) {
            zoom = startZoom.coerceIn(minZoom, maxZoom)
            scrollTo(-padding, -padding)
        } else {
            zoom = (relative * fitZoom).coerceIn(minZoom, maxZoom)
            scrollTo(x, top * zoom)
        }
        settle()
    }

    fun scrollTo(newX: Float, newY: Float) {
        val contentX = contentWidth * zoom
        x = if (contentX + 2 * padding <= width) {
            if (centered) (contentX - width) / 2 else -padding
        } else newX.coerceIn(-padding, contentX + padding - width)
        y = newY.coerceIn(-padding, maxOf(-padding, contentHeight * zoom + padding - height))
    }

    fun scrollBy(dx: Float, dy: Float) = scrollTo(x + dx, y + dy)

    /** Zooms while the content point under ([focusX], [focusY]) stays where it is. */
    fun zoomTo(target: Float, focusX: Float = width / 2, focusY: Float = height / 2) {
        if (!ready) return
        val contentX = (x + focusX) / zoom
        val contentY = (y + focusY) / zoom
        zoom = target.coerceIn(minZoom, maxZoom)
        scrollTo(contentX * zoom - focusX, contentY * zoom - focusY)
    }

    fun settle() {
        if (renderZoom == zoom) return
        previousZoom = renderZoom
        renderZoom = zoom
    }

    /** Scrolls so that [rect], in content units, is on screen. */
    fun reveal(rect: RectF) {
        if (!ready) return
        val visible = rect.left * zoom >= x && rect.right * zoom <= x + width &&
            rect.top * zoom >= y && rect.bottom * zoom <= y + height
        if (!visible) scrollTo(rect.centerX() * zoom - width / 2, rect.centerY() * zoom - height / 2)
    }
}
