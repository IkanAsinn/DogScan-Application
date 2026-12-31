package com.dogscan.app.ui

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch

/** Follows the finger; the list is reordered as soon as the dragged page is over another one. */
class DragState(private val grid: LazyGridState) {
    var key by mutableStateOf<Any?>(null)
        private set
    private var finger by mutableStateOf(Offset.Zero)
    private var grab = Offset.Zero
    private var movedFrom = -1

    private fun item(key: Any?) = grid.layoutInfo.visibleItemsInfo.find { it.key == key }

    private fun itemAt(point: Offset) = grid.layoutInfo.visibleItemsInfo.find {
        Rect(it.offset.toOffset(), it.size.toSize()).contains(point)
    }

    fun start(position: Offset) {
        val padding = grid.layoutInfo.beforeContentPadding.toFloat()
        val point = position - Offset(padding, padding)
        val item = itemAt(point) ?: return
        key = item.key
        movedFrom = -1
        finger = point
        grab = point - item.offset.toOffset()
    }

    fun drag(amount: Offset, move: (Int, Int) -> Unit) {
        finger += amount
        val from = item(key)?.index ?: return
        // Several touch events can arrive before the grid shows the last move; that one must not run twice.
        if (from == movedFrom) return
        val to = itemAt(finger)?.index ?: return
        if (to == from) return
        // Keeps the scroll position when the first visible page is the one that moves.
        grid.requestScrollToItem(grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset)
        movedFrom = from
        move(from, to)
    }

    /** How far the picture is from the place the list gives it. */
    fun offset(): Offset = item(key)?.let { finger - grab - it.offset.toOffset() } ?: Offset.Zero

    fun stop() {
        key = null
    }
}

/** Holding an item and dragging it calls [onMove] each time it is over another one. */
@Composable
fun Modifier.dragToReorder(grid: LazyGridState, drag: DragState, onMove: (from: Int, to: Int) -> Unit): Modifier {
    val move by rememberUpdatedState(onMove)
    val scope = rememberCoroutineScope()
    return pointerInput(grid) {
        detectDragGesturesAfterLongPress(onDragStart = drag::start, onDragEnd = drag::stop, onDragCancel = drag::stop) { change, amount ->
            change.consume()
            drag.drag(amount, move)
            // Scrolls when the item is held near the top or bottom edge.
            val edge = 64.dp.toPx()
            val y = change.position.y
            val scroll = if (y < edge) y - edge else if (y > size.height - edge) y - (size.height - edge) else 0f
            if (scroll != 0f) scope.launch { grid.scrollBy(scroll / 4) }
        }
    }
}

/** The look of the item under the finger. */
fun Modifier.lifted(drag: DragState) = zIndex(1f).graphicsLayer {
    val at = drag.offset()
    translationX = at.x
    translationY = at.y
    scaleX = 1.05f
    scaleY = 1.05f
}
