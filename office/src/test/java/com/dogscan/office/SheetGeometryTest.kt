package com.dogscan.office

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SheetGeometryTest {
    @Test
    fun hiddenAndFilteredHaveNoSizeAndTheUsedPartEnds() {
        val edges = edges("100:3 50:1023", hidden = "0:1 1:2 0:1023", filtered = "0:3 1:4 0:1023", end = 390)

        assertArrayEquals(intArrayOf(100, 200, 200, 300, 300, 350, 400), edges)
        assertEquals(0, edges("", "", "", 100).size)
    }

    @Test(timeout = 5_000)
    fun manyFilteredRowsStayFast() {
        val rows = 1_000_000
        val filtered = (0 until rows).joinToString(" ") { "${it % 2}:$it" }

        val edges = edges("300:${rows - 1}", "0:${rows - 1}", filtered, Long.MAX_VALUE)

        assertEquals(rows, edges.size)
        assertEquals(rows / 2 * 300, edges.last())
    }

    @Test
    fun sheetsComeBackFromTheirFile() {
        val file = File.createTempFile("geometry", null)
        val rows = IntArray(300_000) { it * 7 }
        try {
            writeSheets(listOf(Sheet("Über 漢", intArrayOf(1, 2), rows), Sheet("Empty", IntArray(0), IntArray(0))), file)
            val (first, second) = readSheets(file)

            assertEquals("Über 漢", first.name)
            assertArrayEquals(intArrayOf(1, 2), first.columns)
            assertArrayEquals(rows, first.rows)
            assertTrue(second.columns.isEmpty() && second.rows.isEmpty())
        } finally {
            file.delete()
        }
    }
}
