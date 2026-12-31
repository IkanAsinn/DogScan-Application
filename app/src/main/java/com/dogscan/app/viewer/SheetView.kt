package com.dogscan.app.viewer

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dogscan.app.R
import com.dogscan.app.ui.DogColors
import kotlinx.coroutines.launch

private val HeaderFill get() = if (DogColors.night) Color(0xFF20262E) else Color(0xFFF0F2F4)
private val HeaderLine get() = if (DogColors.night) Color(0xFF39424D) else Color(0xFFD3D8DD)
private val SelectedFill get() = if (DogColors.night) Color(0xFF254634) else Color(0xFFCFE6D8)
private val SelectedText get() = if (DogColors.night) Color(0xFFA9E3C1) else Color(0xFF0F5130)
/** On the cells, which are white in both. */
private val Green = Color(0xFF1B6B41)

private val ColumnHeaderHeight = 28.dp
private val RowHeaderWidth = 36.dp

/** A PC shows 15 twips per pixel; one such pixel is one dp at 100 %. */
private const val TWIPS_PER_PIXEL = 15f

@Composable
fun SheetView(state: SheetState, tiles: TileCache, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().background(DogColors.Surface)) {
        CellBar(state.selection)
        val sheet = state.sheet
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (sheet.width == 0 || sheet.height == 0) {
                Text(stringResource(R.string.empty_sheet), Modifier.align(Alignment.Center), color = DogColors.Muted)
            // A new grid per sheet, so that each sheet's viewport gets its size.
            } else key(state.index) { SheetGrid(state, tiles) }
        }
        SheetTabs(state)
    }
}

@Composable
private fun CellBar(selection: Selection?) {
    val description = stringResource(R.string.cell_description, selection?.address.orEmpty(), selection?.content.orEmpty())
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).heightIn(min = 44.dp).semantics { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(selection?.address.orEmpty(), Modifier.widthIn(min = 56.dp).padding(horizontal = 6.dp), fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center, maxLines = 1)
        VerticalDivider(Modifier.fillMaxHeight(), color = DogColors.Line)
        SelectionContainer(Modifier.weight(1f)) {
            Text(selection?.content.orEmpty(), Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                fontSize = 15.sp, maxLines = 1)
        }
    }
    HorizontalDivider(color = DogColors.Line)
}

@Composable
private fun SheetGrid(state: SheetState, tiles: TileCache) {
    val sheet = state.sheet
    val view = state.viewport
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val headerHeight = with(density) { ColumnHeaderHeight.toPx() }
    // Wide enough for the largest row number.
    val headerWidth = with(density) { maxOf(RowHeaderWidth.toPx(), (sheet.rows.size.toString().length * 8 + 12).dp.toPx()) }
    val text = with(density) { 12.sp.toPx().coerceAtMost(18.dp.toPx()) }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = text
        textAlign = Paint.Align.CENTER
    }
    val description = stringResource(R.string.sheet_description, sheet.name)
    // Shows the first cell's content before anything is tapped.
    LaunchedEffect(state, state.index) { if (state.selection == null) state.select(0, 0) }

    Canvas(
        Modifier.fillMaxSize().clipToBounds()
            .onSizeChanged {
                val width = it.width - headerWidth
                val height = it.height - headerHeight
                val actual = density.density / TWIPS_PER_PIXEL
                val fit = width / sheet.width
                view.resize(width, height, 0f, actual, minOf(fit, actual * .5f), actual * 4,
                    startZoom = fit.coerceIn(actual * .7f, actual * 1.25f))
            }
            .viewportGestures(view, Offset(headerWidth, headerHeight)) { at ->
                if (at.x < headerWidth || at.y < headerHeight) return@viewportGestures
                val pinned = state.freeze
                val x = at.x - headerWidth
                val y = at.y - headerHeight
                val sheetX = if (x < sheet.columns.start(pinned.columns) * view.zoom) x else x + view.x
                val sheetY = if (y < sheet.rows.start(pinned.rows) * view.zoom) y else y + view.y
                scope.launch { state.select((sheetX / view.zoom).toInt(), (sheetY / view.zoom).toInt()) }
            }
            .semantics { contentDescription = description },
    ) {
        if (!view.ready) return@Canvas
        tiles.version // Redraws when tiles arrive.
        val zoom = view.zoom
        val pinned = state.freeze
        val selected = state.selection
        val splitX = sheet.columns.start(pinned.columns) * zoom
        val splitY = sheet.rows.start(pinned.rows) * zoom
        val missing = mutableListOf<Tile>()

        translate(headerWidth, headerHeight) {
            val right = size.width
            val bottom = size.height
            // Each pane: its place on screen, and whether it scrolls sideways and up or down.
            fun pane(clip: Rect, scrollX: Float, scrollY: Float) {
                if (clip.width <= 0f || clip.height <= 0f) return
                val origin = Offset(-scrollX, -scrollY)
                drawBlock(
                    tiles,
                    BlockPlacement(state.index, sheet.width, sheet.height, origin, zoom, view.renderZoom, view.previousZoom, preview = false),
                    clip, missing,
                )
                if (selected != null) clipRect(clip.left, clip.top, clip.right, clip.bottom) {
                    val left = sheet.columns.start(selected.column) * zoom
                    val top = sheet.rows.start(selected.row) * zoom
                    drawRect(
                        Green, origin + Offset(left, top),
                        Size(sheet.columns[selected.column] * zoom - left, sheet.rows[selected.row] * zoom - top),
                        style = Stroke(2.dp.toPx()),
                    )
                }
            }
            clipRect(0f, 0f, right - headerWidth, bottom - headerHeight) {
                val width = right - headerWidth
                val height = bottom - headerHeight
                pane(Rect(splitX, splitY, width, height), view.x, view.y)
                pane(Rect(splitX, 0f, width, splitY), view.x, 0f)
                pane(Rect(0f, splitY, splitX, height), 0f, view.y)
                pane(Rect(0f, 0f, splitX, splitY), 0f, 0f)
                if (pinned.columns > 0) drawLine(Green, Offset(splitX, 0f), Offset(splitX, height), 1.5.dp.toPx())
                if (pinned.rows > 0) drawLine(Green, Offset(0f, splitY), Offset(width, splitY), 1.5.dp.toPx())
            }
        }

        fun header(area: Rect, label: String, active: Boolean) {
            drawRect(if (active) SelectedFill else HeaderFill, area.topLeft, area.size)
            drawRect(HeaderLine, area.topLeft, area.size, style = Stroke(1.dp.toPx()))
            paint.color = (if (active) SelectedText else DogColors.Muted).toArgb()
            paint.typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            if (area.width >= paint.measureText(label) && area.height >= paint.textSize) drawIntoCanvas {
                it.nativeCanvas.drawText(label, area.center.x, area.center.y - (paint.ascent() + paint.descent()) / 2, paint)
            }
        }

        fun headers(edges: IntArray, pinnedCount: Int, split: Float, scroll: Float, start: Float, end: Float, draw: (Int, Float, Float) -> Unit) {
            for (index in 0 until minOf(pinnedCount, edges.size)) {
                draw(index, start + edges.start(index) * zoom, start + edges[index] * zoom)
            }
            var index = maxOf(pinnedCount, edges.indexAt(((split + scroll) / zoom).toInt()) ?: edges.size)
            while (index < edges.size && start + edges.start(index) * zoom - scroll < end) {
                draw(index, start + edges.start(index) * zoom - scroll, start + edges[index] * zoom - scroll)
                index++
            }
        }

        fun columnHeader(index: Int, from: Float, to: Float) {
            if (to > from) header(Rect(from, 0f, to, headerHeight), columnName(index), index == selected?.column)
        }
        fun rowHeader(index: Int, from: Float, to: Float) {
            if (to > from) header(Rect(0f, from, headerWidth, to), (index + 1).toString(), index == selected?.row)
        }
        drawRect(HeaderFill, Offset.Zero, Size(size.width, headerHeight))
        drawRect(HeaderFill, Offset.Zero, Size(headerWidth, size.height))
        fun inStrip(left: Float, top: Float, block: DrawScope.() -> Unit) {
            if (left < size.width && top < size.height) clipRect(left, top, size.width, size.height, block = block)
        }
        headers(sheet.columns, pinned.columns, splitX, view.x, headerWidth, size.width) { index, from, to ->
            inStrip(if (index < pinned.columns) headerWidth else headerWidth + splitX, 0f) { columnHeader(index, from, to) }
        }
        headers(sheet.rows, pinned.rows, splitY, view.y, headerHeight, size.height) { index, from, to ->
            inStrip(0f, if (index < pinned.rows) headerHeight else headerHeight + splitY) { rowHeader(index, from, to) }
        }
        header(Rect(0f, 0f, headerWidth, headerHeight), "", false)
        tiles.request(missing)
    }
}

@Composable
private fun SheetTabs(state: SheetState) = Column(Modifier.fillMaxWidth().background(HeaderFill)) {
    HorizontalDivider(color = DogColors.Line)
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
        state.document.sheets.forEachIndexed { index, sheet ->
            val on = index == state.index
            Box(
                Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp, max = 240.dp)
                    .selectable(on, role = Role.Tab) { state.index = index }
                    .drawBehind {
                        if (on) drawRect(SelectedText, Offset(0f, this.size.height - 3.dp.toPx()), Size(this.size.width, 3.dp.toPx()))
                    }
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(sheet.name, color = if (on) SelectedText else DogColors.Muted,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
