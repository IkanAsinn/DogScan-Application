package com.dogscan.app.viewer

import android.graphics.RectF

/** Pages stacked from top to bottom with a small gap, in page units. */
class PageLayout(val sizes: List<PageSize>, private val gap: Int = 20) {
    val width = sizes.maxOfOrNull { it.width } ?: 1
    private val tops = IntArray(sizes.size).also {
        for (index in 1 until sizes.size) it[index] = it[index - 1] + sizes[index - 1].height + gap
    }
    val height = if (sizes.isEmpty()) 1 else tops.last() + sizes.last().height

    fun top(page: Int) = tops[page]
    fun left(page: Int) = (width - sizes[page].width) / 2f

    /** The page at [y], or the one just above it. */
    fun pageAt(y: Float): Int {
        val found = tops.binarySearch(y.toInt())
        return (if (found >= 0) found else -found - 2).coerceIn(0, (sizes.size - 1).coerceAtLeast(0))
    }

    /** [rect] on a page, in layout coordinates. */
    fun place(page: Int, rect: RectF) = RectF(rect).apply { offset(left(page), top(page).toFloat()) }
}
