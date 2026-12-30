package com.dogscan.office

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CellNamesTest {
    @Test
    fun namesAndIndexesMatch() {
        assertEquals(listOf("A", "Z", "AA", "AZ", "BA", "XFD"), listOf(0, 25, 26, 51, 52, 16383).map(::columnName))
        for (column in 0..16383) assertEquals(column to 7, cellIndex(columnName(column) + 8))
        assertNull(cellIndex("A1:B2"))
    }

    @Test
    fun onlyTheMarkOfNumberLikeTextIsRemoved() {
        assertEquals(listOf("007", "2026-12-30", "'tis", "'90s", "'", "=A1"),
            listOf("'007", "'2026-12-30", "'tis", "'90s", "'", "=A1").map(::withoutTextMark))
    }
}
