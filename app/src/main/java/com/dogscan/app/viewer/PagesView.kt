package com.dogscan.app.viewer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

private val Highlight = Color(0x66FFD12E)
private val CurrentHighlight = Color(0x99FF8A00)

/** Margin around the pages, as in the design. */
val PageMargin = 16.dp

/** All pages below each other with pan, fling and zoom. Only what is on screen gets rendered. */
@Composable
fun PagesView(content: Content.Pages, tiles: TileCache, search: Search, description: String, modifier: Modifier = Modifier) {
    val view = content.viewport
    val layout = content.layout
    val margin = with(LocalDensity.current) { PageMargin.toPx() }
    Canvas(
        modifier.fillMaxSize().clipToBounds()
            .onSizeChanged {
                val fit = (it.width - 2 * margin) / layout.width
                if (fit <= 0f) return@onSizeChanged
                val whole = (it.height - 2 * margin) / layout.sizes.maxOf { size -> size.height }
                view.resize(it.width.toFloat(), it.height.toFloat(), margin, fit, minOf(fit, whole), fit * 8)
            }
            .viewportGestures(view)
            .semantics { contentDescription = description },
    ) {
        if (!view.ready) return@Canvas
        tiles.version // Redraws when tiles arrive.
        val missing = mutableListOf<Tile>()
        val screen = Rect(0f, 0f, size.width, size.height)
        val first = layout.pageAt(view.y / view.zoom)
        val last = layout.pageAt((view.y + size.height) / view.zoom)
        for (page in first..last) {
            val pageSize = layout.sizes[page]
            val origin = Offset(layout.left(page) * view.zoom - view.x, layout.top(page) * view.zoom - view.y)
            val extent = Size(pageSize.width * view.zoom, pageSize.height * view.zoom)
            drawRect(Color(0x1F14181F), origin + Offset(0f, 1.dp.toPx()), Size(extent.width + 1.dp.toPx(), extent.height + 1.dp.toPx()))
            drawRect(Color.White, origin, extent)
            drawBlock(
                tiles,
                BlockPlacement(page, pageSize.width, pageSize.height, origin, view.zoom, view.renderZoom, view.previousZoom, preview = true),
                screen, missing,
            )
        }
        // Highlights go on top of every page tile.
        search.hits.forEachIndexed { index, hit ->
            if (hit.page !in first..last) return@forEachIndexed
            for (rect in hit.rects) {
                val placed = layout.place(hit.page, rect)
                drawRect(
                    if (index == search.current) CurrentHighlight else Highlight,
                    Offset(placed.left * view.zoom - view.x, placed.top * view.zoom - view.y),
                    Size(placed.width() * view.zoom, placed.height() * view.zoom),
                )
            }
        }
        tiles.request(missing)
    }
}
