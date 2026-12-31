package com.dogscan.scan

import java.util.Random
import kotlin.math.hypot
import org.junit.AfterClass
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/** Pages drawn by the test itself, so no photo has to be committed. */
class SyntheticTest {
    private val corners = listOf(Point(250.0, 180.0), Point(960.0, 215.0), Point(930.0, 1370.0), Point(215.0, 1330.0))

    /** A white page with text-like lines on a dark table. */
    private fun tablePhoto(): Mat {
        val photo = Mat(1600, 1200, CvType.CV_8UC3, Scalar(45.0, 60.0, 80.0))
        Imgproc.fillConvexPoly(photo, MatOfPoint(*corners.toTypedArray()), Scalar(225.0, 228.0, 230.0))
        for (i in 0 until 25) {
            val y = 320.0 + i * 38
            Imgproc.line(photo, Point(330.0, y), Point(850.0, y + 25), Scalar(40.0, 40.0, 40.0), 6)
        }
        return photo
    }

    /** A flat page lit unevenly, with words and a pale red stamp. */
    private fun shadedPage(): Mat {
        val page = Mat(1400, 1000, CvType.CV_8UC3, Scalar(235.0, 235.0, 235.0))
        val words = Random(1)
        for (i in 0 until 22) {
            val text = (1..28).map { 'a' + words.nextInt(26) }.joinToString("")
            Imgproc.putText(page, text, Point(80.0, 120.0 + i * 45), Imgproc.FONT_HERSHEY_SIMPLEX, 1.1, Scalar(30.0, 30.0, 30.0), 2)
        }
        Imgproc.circle(page, Point(700.0, 1200.0), 90, Scalar(170.0, 170.0, 225.0), 14)
        return shade(page, 0.45f, 1f)
    }

    private fun shade(picture: Mat, from: Float, to: Float): Mat {
        val width = picture.cols()
        val row = ByteArray(width * 3)
        val out = picture.clone()
        for (y in 0 until picture.rows()) {
            out.get(y, 0, row)
            for (i in row.indices) row[i] = ((row[i].toInt() and 255) * (from + (to - from) * (i / 3) / width)).toInt().toByte()
            out.put(y, 0, row)
        }
        return out
    }

    private fun assertNear(quad: Quad, tolerance: Double) {
        quad.points().zip(corners).forEach { (found, truth) ->
            val off = hypot(found.x - truth.x, found.y - truth.y)
            assertTrue("corner off by $off px", off < tolerance)
        }
    }

    private fun assertUnchanged(input: Mat, copy: Mat) = assertEquals(0.0, Core.norm(input, copy, Core.NORM_INF), 0.0)

    @Test
    fun findsTheCornersOfAPageOnATable() {
        assumeModels()
        val photo = tablePhoto()
        val copy = photo.clone()
        val found = engine.findPage(photo)
        assertNotNull(found)
        assertTrue(found!!.confidence >= FoundPage.SURE)
        assertNear(found.quad, 6.0)
        val fast = engine.findPageFast(photo)
        assertNotNull(fast)
        assertNear(fast!!.quad, 130.0) // one pass without edge refinement is only a rough outline
        assertUnchanged(photo, copy)
    }

    @Test
    fun classicFallbackFindsTheSamePage() {
        val found = ClassicFinder.find(tablePhoto())
        assertNotNull(found)
        assertNear(quadOf(found!!.first), 6.0)
    }

    @Test
    fun cutsAndStraightensWithoutChangingTheInput() {
        assumeModels()
        val photo = tablePhoto()
        val copy = photo.clone()
        val quad = quadOf(corners)
        val plain = engine.cutPage(photo, quad, flatten = false, upright = false)
        assertEquals(1.414, plain.rows().toDouble() / plain.cols(), 0.01)
        // Without the flattening margin the page fills the picture: no table near the corners.
        assertTrue(plain.meanOf(Rect(5, 5, 20, 20))[0] > 180)
        val full = engine.cutPage(photo, quad)
        assertTrue(full.cols() > plain.cols())
        assertUnchanged(photo, copy)
        val whole = engine.cutPage(photo, Quad.whole(photo.cols(), photo.rows()), flatten = false, upright = false)
        assertUnchanged(photo, whole)
    }

    @Test
    fun evensTheLight() {
        val page = shadedPage()
        val copy = page.clone()
        val even = engine.evenLight(page)
        val margins = listOf(Rect(10, 600, 50, 200), Rect(940, 600, 50, 200), Rect(400, 1330, 200, 60))
        margins.forEach { assertTrue(even.meanOf(it)[0] > 244) }
        val none = engine.evenLight(page, 0f)
        assertUnchanged(page, none)
        val half = engine.evenLight(page, 0.5f)
        val dark = margins.first()
        assertEquals((page.meanOf(dark)[0] + even.meanOf(dark)[0]) / 2, half.meanOf(dark)[0], 3.0)
        assertUnchanged(page, copy)
    }

    @Test
    fun appliesLooksAndKeepsStampsInColor() {
        val page = shadedPage()
        val even = engine.evenLight(page)
        val pageCopy = page.clone()
        val evenCopy = even.clone()
        val paper = Rect(400, 1330, 200, 60)
        val ring = Rect(695, 1107, 10, 6)
        for (look in Look.entries) {
            val out = engine.applyLook(even, page, look)
            assertEquals(CvType.CV_8UC3, out.type())
            if (look == Look.NONE) continue
            assertTrue("$look paper", out.meanOf(paper)[0] > 247)
            val (blue, _, red) = out.meanOf(ring)
            if (look == Look.GRAY) assertEquals(red, blue, 0.5) else assertTrue("$look stamp", red - blue > 25)
        }
        val plain = engine.applyLook(even, page, Look.BLACK_WHITE, keepInk = false)
        val values = plain.reshape(1)
        val between = Mat()
        Core.inRange(values, Scalar(1.0), Scalar(254.0), between)
        assertEquals(0, Core.countNonZero(between))
        assertUnchanged(page, pageCopy)
        assertUnchanged(even, evenCopy)
    }

    /** A brown photo with a dark and a pale corner, on a page of which the left half lies in a shadow. */
    private val photoArea = Rect(120, 860, 330, 380)

    private fun pageWithPhoto(): Mat {
        val page = Mat(1400, 1000, CvType.CV_8UC3, Scalar(235.0, 235.0, 235.0))
        for (i in 0 until 14) Imgproc.line(page, Point(80.0, 120.0 + i * 45), Point(900.0, 120.0 + i * 45), Scalar(30.0, 30.0, 30.0), 8)
        Imgproc.rectangle(page, photoArea, Scalar(50.0, 95.0, 150.0), -1)
        Imgproc.rectangle(page, Rect(150, 1000, 140, 160), Scalar(35.0, 40.0, 45.0), -1)
        Imgproc.circle(page, Point(370.0, 1130.0), 60, Scalar(40.0, 130.0, 220.0), -1)
        return shade(page, 0.55f, 1f)
    }

    @Test
    fun keepsPrintedPhotosNatural() {
        val page = pageWithPhoto()
        val even = engine.evenLight(page)
        for (look in listOf(Look.CLEAN, Look.COLOR)) {
            val out = engine.applyLook(even, page, look)
            assertTrue("$look paper", out.meanOf(Rect(550, 900, 300, 300))[0] > 247)
            // The colors printed there, give or take the contrast of the filter.
            assertArrayEquals("$look brown", doubleArrayOf(50.0, 95.0, 150.0), out.meanOf(Rect(180, 880, 200, 60)).copyOf(3), 24.0)
            assertArrayEquals("$look dark", doubleArrayOf(35.0, 40.0, 45.0), out.meanOf(Rect(170, 1030, 100, 100)).copyOf(3), 24.0)
        }
        // A soft or hard shadow alone is no picture.
        val shadow = shadedPage()
        Imgproc.rectangle(shadow, Rect(0, 700, 500, 700), Scalar(90.0, 90.0, 90.0), -1)
        assertNull(scoped { with(Lighting) { pictureAreas(closedPaper(resized(shadow, 0.5))) } })
    }

    @Test
    fun turningTheFilterOffChangesNothing() {
        val page = shadedPage()
        assertUnchanged(page, engine.applyLook(page, page, Look.NONE))
    }

    @Test
    fun cutsOffEdgesThePhotoDoesNotShow() {
        // The right side of the page lies outside the photo; its last columns are dark, so repeating them would show.
        val photo = Mat(1400, 1000, CvType.CV_8UC3, Scalar(230.0, 230.0, 230.0))
        for (y in 0 until 1400 step 40) Imgproc.rectangle(photo, Rect(985, y, 15, 20), Scalar(0.0, 0.0, 200.0), -1)
        val quad = quadOf(listOf(Point(0.0, 0.0), Point(1060.0, 0.0), Point(1060.0, 1400.0), Point(0.0, 1400.0)))
        val sheet = straighten(photo, quad, 0f)
        val page = sheet.finished()
        val cut = sheet.picture.cols() * (1 - 1000.0 / 1060)
        assertEquals(sheet.picture.cols() - cut, page.cols().toDouble(), 4.0)
        assertEquals(sheet.picture.rows().toDouble(), page.rows().toDouble(), 2.0)

        // A bent corner that is missing is painted like the paper around it.
        val inside = Mat(photo.size(), CvType.CV_8U, Scalar(255.0))
        Imgproc.fillConvexPoly(inside, MatOfPoint(Point(0.0, 0.0), Point(90.0, 0.0), Point(0.0, 90.0)), Scalar(0.0))
        val torn = Mat(photo.size(), CvType.CV_8UC3, Scalar(230.0, 230.0, 230.0))
        Imgproc.fillConvexPoly(torn, MatOfPoint(Point(0.0, 0.0), Point(90.0, 0.0), Point(0.0, 90.0)), Scalar(20.0, 90.0, 200.0))
        val whole = Sheet(torn, inside).finished()
        assertEquals(1000, whole.cols())
        assertArrayEquals(doubleArrayOf(230.0, 230.0, 230.0), whole.meanOf(Rect(0, 0, 40, 40)).copyOf(3), 4.0)
    }

    @Test
    fun mergesTwoShots() {
        val truth = shadedPage()
        val off = shade(truth, 0.6f, 1f)
        val shift = Imgproc.getRotationMatrix2D(Point(500.0, 700.0), 0.5, 1.0)
        shift.put(0, 2, shift.get(0, 2)[0] + 9)
        val flash = Mat()
        Imgproc.warpAffine(truth, flash, shift, Size(1000.0, 1400.0), Imgproc.INTER_LINEAR, Core.BORDER_REPLICATE)
        Imgproc.circle(flash, Point(500.0, 500.0), 110, Scalar(255.0, 255.0, 255.0), -1)
        val offCopy = off.clone()
        val flashCopy = flash.clone()

        val merged = engine.mergeTwoShots(off, flash)
        assertNotNull(merged)
        val glare = Rect(420, 420, 160, 160)
        val expected = engine.evenLight(off)
        assertTrue(meanDifference(merged!!.submat(glare), expected.submat(glare)) < 6)
        assertUnchanged(off, offCopy)
        assertUnchanged(flash, flashCopy)

        assertNull(engine.mergeTwoShots(off, Mat(1400, 1000, CvType.CV_8UC3, Scalar(90.0, 90.0, 90.0))))
    }

    private fun assumeModels() = assumeTrue("models missing", modelFolder.resolve("docaligner-lcnet100.onnx").exists())

    companion object {
        init {
            Native.load()
        }

        private val engine by lazy { ScanEngine(modelFolder) }

        @AfterClass
        @JvmStatic
        fun close() = engine.close()
    }
}
