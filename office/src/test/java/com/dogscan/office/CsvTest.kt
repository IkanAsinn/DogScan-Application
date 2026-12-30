package com.dogscan.office

import java.io.File
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CsvTest {
    @get:Rule val temp = TemporaryFolder()

    private fun rows(text: String, separator: Char = ',') =
        buildList { readCsv(text.reader().buffered(), separator, ::add) }

    @Test
    fun quotedFieldsMayHoldAnything() {
        assertEquals(listOf(listOf("a", "b,c"), listOf("say \"hi\"", "two\nlines")), rows("a,\"b,c\"\r\n\"say \"\"hi\"\"\",\"two\nlines\""))
        assertEquals(listOf(listOf("a", "", ""), listOf(""), listOf("5\" pipe")), rows("a,,\n\n5\" pipe\n"))
        assertEquals(listOf(listOf("a"), listOf("b")), rows("a\rb"))
        assertTrue(rows("").isEmpty())
    }

    @Test
    fun theSeparatorIsFound() {
        fun found(text: String) = separatorOf(text.reader())
        assertEquals(',', found("a,b,c\n1,2,3\n"))
        assertEquals(';', found("name;price;tax\nbread;1,5;0,1\nmilk;1,2;0,1"))
        assertEquals('\t', found("a, b\tc\nd\te"))
        assertEquals(',', found("\"a;b\",c\n\"d;e;f\",g"))
        assertEquals(',', found("a,b\nc,d,e;f"))
        assertEquals(',', found("one column\nonly"))
    }

    private fun sheet(file: File): String {
        val book = csvToXlsx(file, File(temp.newFolder(), "book.xlsx"))
        ZipFile(book).use { zip ->
            for (entry in zip.entries()) DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(zip.getInputStream(entry))
            return zip.getInputStream(zip.getEntry("xl/worksheets/sheet1.xml")).reader().readText().substringAfter("<sheetData>")
        }
    }

    @Test
    fun numbersAreNumbersAndCodesStayText() {
        val xml = sheet(temp.newFile("a.csv").apply { writeText("1.50,007,-3,12345678901234567890,<b>&\u0001") })
        assertTrue(xml.startsWith("<row><c><v>1.50</v></c><c t=\"inlineStr\"><is><t xml:space=\"preserve\">007<"))
        assertTrue("<v>-3</v>" in xml && ">12345678901234567890</t>" in xml && ">&lt;b&gt;&amp;</t>" in xml)
    }

    @Test
    fun theEncodingAndExcelsSeparatorLineAreUnderstood() {
        val utf16 = temp.newFile("b.csv").apply { writeBytes("\uFEFFsep=|\ncafé|2".toByteArray(Charsets.UTF_16LE)) }
        assertEquals("<row><c t=\"inlineStr\"><is><t xml:space=\"preserve\">café</t></is></c><c><v>2</v></c></row>",
            sheet(utf16).substringBefore("</sheetData>"))
        val windows = temp.newFile("c.csv").apply { writeBytes("café;2".toByteArray(charset("windows-1252"))) }
        assertTrue(">café</t>" in sheet(windows))
        assertTrue(sheet(temp.newFile("empty.csv")).startsWith("</sheetData>"))
    }
}
