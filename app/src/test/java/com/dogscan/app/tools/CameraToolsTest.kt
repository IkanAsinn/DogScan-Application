package com.dogscan.app.tools

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.ExifInterface
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ApplicationProvider
import com.dogscan.app.R
import com.dogscan.app.scan.export.TextReader
import com.dogscan.app.scan.screens.LocalImageDispatcher
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogScanTheme
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.File
import java.nio.ByteBuffer
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-xhdpi")
class CameraToolsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val temp = TemporaryFolder()

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    /** A head and shoulders before a wall. */
    private fun portrait(width: Int = 900, height: Int = 1200): Bitmap = createBitmap(width, height).also {
        val canvas = Canvas(it)
        canvas.drawColor(0xFFB7C4D1.toInt())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = 0xFF2E3A4E.toInt()
        canvas.drawOval(width * .12f, height * .72f, width * .88f, height * 1.3f, paint)
        paint.color = 0xFFC99A7C.toInt()
        canvas.drawOval(width * .27f, height * .17f, width * .73f, height * .7f, paint)
        paint.color = 0xFF2A1F1A.toInt()
        canvas.drawArc(width * .27f, height * .14f, width * .73f, height * .5f, 180f, 180f, true, paint)
    }

    private fun jpeg(bitmap: Bitmap, name: String = "photo.jpg") = File(temp.root, name).also { file ->
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
    }

    private fun size(file: File) = BitmapFactory.decodeFile(file.path).let { it.width to it.height }

    @Test fun stampLandsInTheChosenCorner() {
        for (corner in StampCorner.entries) {
            val picture = createBitmap(800, 600).apply { eraseColor(Color.GRAY) }
            drawStamp(Canvas(picture), 800, 600, Stamp(listOf("31 Dec 2026 14:05", "Bandung"), Color.WHITE, corner, StampSize.M))
            var sumX = 0L
            var sumY = 0L
            var changed = 0
            for (y in 0 until 600) for (x in 0 until 800) if (picture.getPixel(x, y) != Color.GRAY) {
                sumX += x
                sumY += y
                changed++
            }
            assertTrue("$corner drew nothing", changed > 100)
            assertEquals("$corner across", corner.left, sumX / changed < 400)
            assertEquals("$corner down", corner.top, sumY / changed < 300)
        }
    }

    @Test fun stampedPhotoKeepsItsResolution() {
        val photo = jpeg(portrait(1234, 800))
        val out = File(temp.root, "out.jpg")
        stampPhoto(photo, Stamp(listOf("a very long line ".repeat(8)), Color.WHITE, StampCorner.TOP_LEFT, StampSize.L), out)
        assertEquals(1234 to 800, size(out))
    }

    @Test fun dateFormats() {
        val time = LocalDateTime.of(2026, 12, 31, 14, 5).toInstant(ZoneOffset.UTC).toEpochMilli()
        assertEquals(
            listOf("31 Dec 2026 14:05", "2026-12-31 14:05", "31/12/2026", "14:05  31 Dec 2026"),
            StampFormat.entries.map { it.text(time, ZoneOffset.UTC) },
        )
    }

    @Test fun dateComesFromThePhoto() {
        val photo = jpeg(portrait(300, 400))
        ExifInterface(photo.path).apply {
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2020:02:29 08:30:00")
            saveAttributes()
        }
        val imported = importPicture({ photo.inputStream() }, temp.newFolder(), 1L)
        val expected = LocalDateTime.of(2020, 2, 29, 8, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals(expected, imported.taken)
        assertEquals(1L, importPicture({ jpeg(portrait(30, 40), "bare.jpg").inputStream() }, temp.newFolder(), 1L).taken)
    }

    @Test fun cropStaysInsideThePhoto() {
        val centred = cut(3000, 4000, .75f, Crop())
        assertEquals(Cut(1500f, 2000f, 3000f, 4000f), centred)

        val wide = cut(4000, 3000, .75f, Crop(x = 1f, zoom = 2f))
        assertEquals(1125f, wide.width, .5f)
        assertEquals(4000 - wide.width / 2, wide.x, .5f)

        // Tilted, the corners of the frame still lie on the photo.
        val tilted = cut(3000, 4000, .75f, Crop(x = 0f, y = 0f, straighten = 10f))
        val angle = Math.toRadians(10.0)
        val halfAcross = (tilted.width * Math.cos(angle) + tilted.height * Math.sin(angle)) / 2
        val halfDown = (tilted.width * Math.sin(angle) + tilted.height * Math.cos(angle)) / 2
        assertEquals(halfAcross.toFloat(), tilted.x, .5f)
        assertEquals(halfDown.toFloat(), tilted.y, .5f)

        val dragged = moved(Crop(zoom = 2f), 3000, 4000, .75f, 300f, 10_000f, 0f, 1f)
        assertEquals(.25f, dragged.x, .001f)
    }

    @Test fun croppedPhotoHasAtLeastThePrintSize() {
        val small = cropPhoto(jpeg(portrait(150, 200)), PhotoSize.CM_3X4, Crop())
        assertEquals(354 to 472, small.width to small.height)
        val large = cropPhoto(jpeg(portrait(3000, 4000), "big.jpg"), PhotoSize.PASSPORT, Crop(turns = 1, straighten = -6f))
        assertEquals(PhotoSize.PASSPORT.width * 2, large.width)
        assertEquals(PhotoSize.PASSPORT.ratio, large.width.toFloat() / large.height, .01f)
    }

    @Test fun sheetsHoldAsManyCopiesAsFit() {
        fun count(paper: Paper, size: PhotoSize) = sheetLayout(paper, size).cells.size
        assertEquals(18, count(Paper.R4, PhotoSize.CM_2X3))
        assertEquals(9, count(Paper.R4, PhotoSize.CM_3X4))
        assertEquals(4, count(Paper.R4, PhotoSize.CM_4X6))
        assertEquals(42, count(Paper.A4, PhotoSize.CM_3X4))
        for (paper in Paper.entries) for (size in PhotoSize.entries) {
            val layout = sheetLayout(paper, size)
            val margin = 58
            assertTrue(layout.cells.all { it.left >= margin && it.top >= margin })
            assertTrue(layout.cells.all { it.right <= layout.width - margin && it.bottom <= layout.height - margin })
            assertTrue(layout.cells.all { it.width() == size.width && it.height() == size.height })
        }
    }

    @Test fun sheetPdfHasTheSizeOfThePaper() {
        PDFBoxResourceLoader.init(context)
        val file = makeIdPhoto(jpeg(portrait()), PhotoSize.CM_3X4, Crop(), Paper.R4, true, temp.newFolder())
        assertEquals("ID photo 3x4 cm sheet 4R.pdf", file.name)
        PDDocument.load(file).use {
            assertEquals(1, it.numberOfPages)
            val box = it.getPage(0).mediaBox
            assertEquals(102 * 72 / 25.4f, box.width, .1f)
            assertEquals(152 * 72 / 25.4f, box.height, .1f)
        }
    }

    @Test fun singlePhotoCarriesItsPrintSize() {
        val file = makeIdPhoto(jpeg(portrait(150, 200)), PhotoSize.CM_3X4, Crop(), null, false, temp.newFolder())
        val head = file.inputStream().use { it.readNBytes(18) }
        assertEquals(1, head[13].toInt())
        assertEquals(300, (head[14].toInt() and 255) * 256 + (head[15].toInt() and 255))
        assertEquals(354 to 472, size(file))
    }

    private fun code(text: String, format: BarcodeFormat, width: Int, height: Int): Bitmap {
        val bits = MultiFormatWriter().encode(text, format, width, height)
        return createBitmap(bits.width, bits.height).also {
            for (y in 0 until bits.height) {
                for (x in 0 until bits.width) it.setPixel(x, y, if (bits[x, y]) Color.BLACK else Color.WHITE)
            }
        }
    }

    private fun turned(picture: Bitmap, degrees: Float): Bitmap = Bitmap.createBitmap(
        picture, 0, 0, picture.width, picture.height, android.graphics.Matrix().apply { postRotate(degrees) }, false,
    )

    @Test fun readsQrAndBarCodesAlsoTurned() {
        val qr = code("https://example.org/a?b=1", BarcodeFormat.QR_CODE, 300, 300)
        val ean = code("4006381333931", BarcodeFormat.EAN_13, 300, 120)
        for (degrees in listOf(0f, 90f, 180f, 270f)) {
            assertEquals("https://example.org/a?b=1", decodeCode(turned(qr, degrees))?.text)
            assertEquals(FoundCode("4006381333931", BarcodeFormat.EAN_13), decodeCode(turned(ean, degrees)))
        }
        assertNull(decodeCode(createBitmap(200, 200).apply { eraseColor(Color.WHITE) }))
    }

    @Test fun readsACameraPlaneWithPaddedRows() {
        val qr = code("padded", BarcodeFormat.QR_CODE, 200, 200)
        val stride = qr.width + 56
        val plane = ByteBuffer.allocate(stride * qr.height)
        // Light on dark, as on some screens.
        for (y in 0 until qr.height) for (x in 0 until qr.width) {
            plane.put(y * stride + x, if (qr.getPixel(x, y) == Color.BLACK) 220.toByte() else 20)
        }
        val luma = lumaPlane(plane, qr.width, qr.height, stride, 1)
        assertEquals("padded", decodeCode(luma, qr.width, qr.height, hard = false)?.text)
    }

    @Test fun understandsWhatCodesSay() {
        val wifi = parseCode("WIFI:T:WPA;S:Home\\;net;P:pa\\:ss\\\\;;", BarcodeFormat.QR_CODE)
        assertEquals(CodeKind.WIFI, wifi.kind)
        assertEquals("Home;net" to "pa:ss\\", wifi.network to wifi.password)
        assertNull(wifi.address)

        fun parsed(text: String) = parseCode(text, BarcodeFormat.QR_CODE)
        assertEquals("HTTPS://Example.org/x", parsed("HTTPS://Example.org/x").address)
        assertEquals("https://www.example.org", parsed("www.example.org").address)
        assertEquals("tel:+62812345", parsed("tel:+62 812345").address)
        assertEquals("mailto:a@b.co", parsed("MATMSG:TO:a@b.co;SUB:Hi;;").address)
        assertEquals(CodeKind.CONTACT, parsed("BEGIN:VCARD\nFN:Ana\nEND:VCARD").kind)
        assertEquals("FN:Ana", parsed("BEGIN:VCARD\nFN:Ana\nEND:VCARD").text)
        // Nothing else can be opened.
        for (text in listOf("javascript:alert(1)", "file:///etc/hosts", "intent://x#Intent;end", "go to https://a.b now")) {
            assertEquals(text, CodeKind.TEXT, parsed(text).kind)
            assertNull(parsed(text).address)
        }
        assertEquals(CodeKind.PRODUCT, parseCode("4006381333931", BarcodeFormat.EAN_13).kind)
    }

    private val work = object : ToolWork {
        override val folder get() = temp.root
        override val reader get(): TextReader = error("not used")
        override val busy = false
        override fun run(job: suspend (Progress) -> ToolResult?) = Unit
        override fun say(text: Int) = Unit
    }
    private val source = PictureSource({}, {}, false)

    private fun shot(name: String, content: @Composable () -> Unit) {
        rule.setContent {
            CompositionLocalProvider(LocalImageDispatcher provides Dispatchers.Unconfined) { DogScanTheme(content = content) }
        }
        repeat(3) {
            rule.waitForIdle()
            rule.onRoot().captureRoboImage("build/outputs/roborazzi/tool_$name.png")
        }
    }

    private val taken = LocalDateTime.of(2026, 12, 31, 14, 5).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test fun timestampScreen() {
        val photos = listOf(jpeg(portrait(), "a.jpg"), jpeg(portrait(1200, 900), "b.jpg"))
        val pictures = photos.map { Picture(it.path, taken) }
        shot("timestamp") { TimestampEditor(work, pictures, source) {} }
    }

    @Test fun timestampStart() = shot("timestamp_start") {
        PictureStart("Timestamp", R.drawable.ic_clock, context.getString(R.string.timestamp_start), source) {}
    }

    @Test fun idPhotoScreen() {
        val picture = Picture(jpeg(portrait()).path, taken)
        shot("id_photo") { IdPhotoEditor(work, picture, Crop(zoom = 1.2f), {}, source) {} }
    }

    private fun scanner(name: String, found: CodeContent?) = shot(name) {
        CodeLayout(CodeAccess.GRANTED, true, false, found, CodeActions()) { Box(it.background(DogColors.DarkPanel)) }
    }

    @Test fun scanCodeScreen() = scanner("scan_code", null)

    @Test fun scanCodeLink() =
        scanner("scan_code_link", parseCode("https://example.org/forms/register?id=2026", BarcodeFormat.QR_CODE))

    @Test fun scanCodeWifi() =
        scanner("scan_code_wifi", parseCode("WIFI:T:WPA;S:Office 2nd floor;P:s3cret-pass;;", BarcodeFormat.QR_CODE))
}
