package com.dogscan.app.scan

import android.content.Context
import android.media.ExifInterface
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.dogscan.app.data.Settings
import com.dogscan.app.scan.export.ExportOptions
import com.dogscan.app.scan.export.Exporter
import com.dogscan.app.scan.export.ImageType
import com.dogscan.app.scan.export.PageSize
import com.dogscan.app.scan.export.TextLine
import com.dogscan.app.scan.export.TextReader
import com.dogscan.app.scan.export.writePdf
import com.dogscan.app.scan.export.writeZip
import com.dogscan.app.scan.imaging.IdCardSheet
import com.dogscan.app.scan.imaging.MAX_PHOTO_PIXELS
import com.dogscan.app.scan.imaging.importPhoto
import com.dogscan.app.scan.imaging.saveJpeg
import com.dogscan.app.scan.imaging.sizeOf
import com.dogscan.app.scan.session.Half
import com.dogscan.app.scan.session.ScanMode
import com.dogscan.app.scan.session.SessionStore
import com.dogscan.scan.Look
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.util.zip.ZipFile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class FlowTest {
    @get:Rule val temp = TemporaryFolder()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val imaging = FakeImaging()
    private val documents = FakeDocuments()
    private val reader = TextReader { listOf(TextLine("Lease agreement ✓ 漢", 50f, 60f, 400f, 100f)) }

    @Before fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        PDFBoxResourceLoader.init(context)
    }

    @After fun tearDown() = Dispatchers.resetMain()

    private fun model(state: SavedStateHandle = SavedStateHandle(), worker: CoroutineDispatcher = Dispatchers.Unconfined) =
        ScanViewModel(state, SessionStore(File(temp.root, "scans")), imaging, Exporter(context, reader), documents, Settings(context), worker)

    private fun ScanViewModel.capture(mode: ScanMode) =
        captureFile().also { Samples.photo().saveJpeg(it) }.let { captured(it, mode) }

    private fun pictures(count: Int) = (0 until count).map { index ->
        File(temp.newFolder(), "page$index.jpg").also { Samples.page().saveJpeg(it) }
    }

    @Test fun singleCaptureFindsThePageAndAsksToCrop() {
        val vm = model()
        vm.capture(ScanMode.SINGLE)

        val page = vm.session.value.pages.single()
        assertEquals(Samples.quad, page.shots.single().quad)
        assertEquals(Step.Crop(page.id, fresh = true), vm.step)
    }

    @Test fun theWholePhotoIsUsedWhenNoPageIsSeen() {
        imaging.found = null
        val vm = model()
        vm.capture(ScanMode.BATCH)

        val shot = vm.session.value.pages.single().shots.single()
        assertEquals(750f, shot.quad!!.bottomRight.x)
        assertEquals(false, shot.flatten)
    }

    @Test fun bookGivesTwoPagesThatShareCornersAndRotation() {
        val vm = model()
        vm.capture(ScanMode.BOOK)

        val (left, right) = vm.session.value.pages
        assertEquals(listOf(Half.LEFT, Half.RIGHT), listOf(left.half, right.half))
        vm.setShot(left.shots[0].with(Samples.quad.scaled(.5f)))
        vm.rotate(left.id)
        assertEquals(Samples.quad.scaled(.5f), vm.session.value.pages[1].shots[0].quad)
        assertEquals(listOf(90, 90), vm.session.value.pages.map { it.rotation })
        assertTrue(imaging.cuts.map { it.half }.containsAll(Half.entries))
    }

    @Test fun idCardNeedsBothSidesAndMakesOnePage() {
        val vm = model()
        vm.capture(ScanMode.ID_CARD)
        assertTrue(vm.session.value.pages.isEmpty())
        assertNotNull(vm.frontPhoto)
        vm.capture(ScanMode.ID_CARD)

        assertEquals(2, vm.session.value.pages.single().shots.size)
        assertNull(vm.frontPhoto)
    }

    @Test fun aNewViewModelRestoresOrOffersTheScan() {
        val state = SavedStateHandle()
        model(state).capture(ScanMode.BATCH)

        // Same saved state: the process was killed. Fresh state: the app was closed.
        val restored = model(state)
        assertEquals(1, restored.session.value.pages.size)
        assertNull(restored.unfinished)
        val fresh = model()
        assertTrue(fresh.session.value.pages.isEmpty())
        assertEquals(1, fresh.unfinished!!.pages.size)
        fresh.continueUnfinished()
        assertEquals(1, fresh.session.value.pages.size)
        fresh.discard()
        assertNull(model().unfinished)
    }

    @Test fun aPhotoStillBeingTakenInIsNotLost() {
        val worker = StandardTestDispatcher()
        val vm = model(worker = worker)
        vm.capture(ScanMode.BATCH)
        assertTrue(vm.session.value.pages.isEmpty())
        assertTrue(vm.hasWork)

        vm.keepForLater()
        assertNull(vm.step)
        worker.scheduler.advanceUntilIdle()

        assertEquals(Step.Finish(null), vm.step)
        assertEquals(1, model().unfinished!!.pages.size)
    }

    @Test fun exportWaitsForPhotosStillBeingTakenIn() {
        val worker = StandardTestDispatcher()
        val vm = model(worker = worker)
        repeat(3) { vm.capture(ScanMode.BATCH) }
        val target = File(temp.root, "all.pdf")

        vm.save(Uri.fromFile(target))
        worker.scheduler.advanceUntilIdle()

        PDDocument.load(target).use { assertEquals(3, it.numberOfPages) }
    }

    @Test fun aDiscardedScanStaysGoneWhenAPhotoArrivesLater() {
        val vm = model()
        val (first, second) = pictures(2)

        val leaving = {
            vm.discard()
            first.inputStream()
        }
        vm.import(listOf(leaving, second::inputStream), ScanMode.BATCH)

        assertTrue(vm.session.value.pages.isEmpty())
        assertNull(model().unfinished)
    }

    @Test fun theFrontOfACardIsKeptForLater() {
        val vm = model()
        vm.capture(ScanMode.ID_CARD)
        assertTrue(vm.hasWork)

        vm.keepForLater()

        assertEquals(1, model().unfinished!!.pages.single().shots.size)
    }

    @Test fun choosingOffIsKeptAndRenderedWithoutAFilter() {
        val vm = model()
        vm.capture(ScanMode.BATCH)
        val id = vm.session.value.pages.single().id

        vm.setLook(id, Look.NONE, 1f, true)
        imaging.finishes.clear()
        runBlocking { vm.preview(id) }

        assertEquals(Look.NONE, model().unfinished!!.pages.single().look)
        assertEquals(listOf(Look.NONE), imaging.finishes.map { it.look })
    }

    @Test fun savingThePdfRecordsItAndDeletesTheScan() {
        val vm = model()
        vm.capture(ScanMode.BATCH)
        val target = File(temp.root, "out.pdf")

        vm.save(Uri.fromFile(target))

        assertTrue(target.length() > 0)
        assertEquals(listOf(Uri.fromFile(target)), documents.opened)
        assertTrue(documents.indexed.single().startsWith("Lease agreement"))
        assertTrue(vm.session.value.pages.isEmpty())
        assertNull(model().unfinished)
        assertTrue((vm.step as Step.Finish).saved!!.scanned)
    }

    @Test fun failedMergeKeepsTheFirstPhoto() {
        imaging.canMerge = false
        val vm = model()
        val (off, on) = List(2) { vm.captureFile().also { Samples.photo().saveJpeg(it) } }

        vm.takeTwoShots(off, on)
        assertTrue(vm.twoShots!!.failed)
        val first = vm.twoShots!!.off.name
        vm.useTwoShots()

        assertEquals(first, vm.session.value.pages.single().shots.single().photo)
    }

    @Test fun pdfHasA4PagesAndSearchableText() {
        val out = temp.newFile("a.pdf")
        val text = writePdf(pictures(3).asSequence(), PageSize.A4, out, reader)

        PDDocument.load(out).use { document ->
            assertEquals(3, document.numberOfPages)
            assertEquals(595f, document.getPage(0).mediaBox.width, 1f)
            assertEquals(842f, document.getPage(0).mediaBox.height, 1f)
            // Characters the font cannot write are left out.
            assertTrue(PDFTextStripper().getText(document).contains("Lease agreement"))
        }
        assertTrue(text.contains("Lease agreement"))
    }

    @Test fun pdfWithoutReaderHasNoTextAndCanMatchThePicture() {
        val out = temp.newFile("b.pdf")
        writePdf(pictures(1).asSequence(), PageSize.PICTURE, out)

        PDDocument.load(out).use { document ->
            assertEquals("", PDFTextStripper().getText(document).trim())
            val box = document.getPage(0).mediaBox
            assertEquals(707f / 1000f, box.width / box.height, .001f)
        }
    }

    @Test fun zipHoldsOneImagePerPage() {
        val pages = pictures(2)
        for (type in ImageType.entries) {
            val out = temp.newFile("${type.name}.zip")
            writeZip(pages.asSequence(), pages.size, "Scan", type, out)
            ZipFile(out).use { zip ->
                assertEquals(listOf("Scan 1.${type.extension}", "Scan 2.${type.extension}"), zip.entries().toList().map { it.name })
                assertTrue(zip.entries().toList().all { it.size > 0 })
            }
        }
    }

    @Test fun aShareLeavesTheOneBeforeAlone() {
        val exporter = Exporter(context, reader)
        val (first, second) = List(2) {
            exporter.document(ExportOptions("Scan"), pictures(1).asSequence(), 1, exporter.shareFolder()).first
        }
        assertEquals(File(context.cacheDir, "shared"), first.parentFile!!.parentFile)
        assertTrue(first.exists() && second.exists())

        first.parentFile!!.setLastModified(1)
        exporter.saveFolder()
        assertTrue(second.exists())
        exporter.shareFolder()
        assertFalse(first.exists())
        assertTrue(second.exists())
    }

    @Test fun importedPhotoIsStoredUpright() {
        val source = temp.newFile("exif.jpg")
        Samples.photo(400, 300).saveJpeg(source)
        ExifInterface(source.path).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            saveAttributes()
        }
        val out = temp.newFile("upright.jpg")

        importPhoto(source::inputStream, out)

        assertEquals(300 to 400, sizeOf(out))
    }

    @Test fun aPhotoJustOverTheLimitKeepsItsDetail() {
        val source = temp.newFile("large.jpg")
        Samples.photo(3600, 4800).saveJpeg(source)
        val out = temp.newFile("limited.jpg")

        importPhoto(source::inputStream, out)

        val (width, height) = sizeOf(out)
        assertEquals(.75f, width.toFloat() / height, .01f)
        assertTrue(width.toLong() * height in MAX_PHOTO_PIXELS * 9 / 10..MAX_PHOTO_PIXELS)
    }

    @Test fun cardsAreRealSizeOnA4() {
        val (front, back) = IdCardSheet.places()
        val pixelsPerMm = IdCardSheet.width / 210f
        assertEquals(297f, IdCardSheet.height / pixelsPerMm, .1f)
        for (card in listOf(front, back)) {
            assertEquals(85.6f, card.width() / pixelsPerMm, .1f)
            assertEquals(54f, card.height() / pixelsPerMm, .1f)
            assertEquals(IdCardSheet.width / 2f, card.centerX(), 1f)
        }
        assertTrue(back.top > front.bottom)
        assertTrue(back.bottom < IdCardSheet.height)
    }

    @Test fun cardSheetIsAWholeA4Page() {
        val cards = pictures(2)
        val out = temp.newFile("sheet.jpg")
        IdCardSheet.compose(cards, out)
        assertEquals(IdCardSheet.width to IdCardSheet.height, sizeOf(out))
    }
}
