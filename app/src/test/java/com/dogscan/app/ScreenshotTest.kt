package com.dogscan.app

import android.content.Context
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.dogscan.app.data.Appearance
import com.dogscan.app.data.DocItem
import com.dogscan.app.data.DocKind
import com.dogscan.app.data.Folder
import com.dogscan.app.data.FolderEntry
import com.dogscan.app.data.Settings
import com.dogscan.app.data.kindOf
import com.dogscan.app.library.AboutScreen
import com.dogscan.app.library.FilesActions
import com.dogscan.app.library.FilesTab
import com.dogscan.app.library.HomeActions
import com.dogscan.app.library.HomeState
import com.dogscan.app.library.HomeTab
import com.dogscan.app.library.LibraryScaffold
import com.dogscan.app.library.Listing
import com.dogscan.app.library.SettingsTab
import com.dogscan.app.library.Tab
import com.dogscan.app.tools.ToolsTab
import com.dogscan.app.ui.DogScanTheme
import com.dogscan.app.viewer.Content
import com.dogscan.app.viewer.ViewerContent
import com.dogscan.app.viewer.ViewerDeps
import com.dogscan.app.viewer.ViewerViewModel
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-xhdpi")
class ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val cache = File(ApplicationProvider.getApplicationContext<Context>().cacheDir, "shots").apply { mkdirs() }
    private val source = File(cache, "source.bin").apply { writeText("source") }

    private fun show(content: @Composable () -> Unit) = rule.setContent { DogScanTheme(content = content) }

    /** Drawing asks for tiles, so a first capture is followed by the real one. */
    private fun capture(name: String) {
        repeat(3) {
            rule.waitForIdle()
            rule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
        }
    }

    private fun home(items: List<DocItem>) = show {
        LibraryScaffold(Tab.HOME, {}, {}) { space ->
            HomeTab(HomeState(items, "", null, items.isNotEmpty()), HomeActions(), { null }, space)
        }
    }

    @Test fun home() {
        home(sampleItems)
        capture("home")
    }

    @Test fun homeEmpty() {
        home(emptyList())
        capture("home_empty")
    }

    @Test @Config(fontScale = 2f) fun homeLargeFont() {
        home(sampleItems)
        capture("home_large_font")
    }

    @Test fun files() {
        show {
            LibraryScaffold(Tab.FILES, {}, {}) { space ->
                FilesTab(listOf(Folder("content://a", "Documents"), Folder("content://b", "Download")), null, Listing.Loading, FilesActions(), space)
            }
        }
        capture("files")
    }

    @Test fun folder() {
        val uri = Uri.EMPTY
        show {
            LibraryScaffold(Tab.FILES, {}, {}) { space ->
                FilesTab(
                    emptyList(), "Documents",
                    Listing.Entries(listOf(
                        FolderEntry(uri, "1", "Reports", true, DocKind.OTHER, 0),
                        FolderEntry(uri, "2", "Minutes.docx", false, DocKind.WORD, 10),
                        FolderEntry(uri, "3", "Invoice.pdf", false, DocKind.PDF, 10),
                    )),
                    FilesActions(), space,
                )
            }
        }
        capture("folder")
    }

    @Test fun tools() {
        show { LibraryScaffold(Tab.TOOLS, {}, {}) { space -> ToolsTab({}, space) } }
        capture("tools")
    }

    @Test fun settings() {
        val settings = Settings(ApplicationProvider.getApplicationContext())
        show { LibraryScaffold(Tab.SETTINGS, {}, {}) { space -> SettingsTab(settings, {}, space) } }
        capture("settings")
    }

    @Test fun about() {
        show { AboutScreen {} }
        capture("about")
    }

    @Test @Config(qualifiers = "+night") fun homeNight() {
        home(sampleItems)
        capture("home_night")
    }

    @Test fun appearanceIsKept() {
        val settings = Settings(ApplicationProvider.getApplicationContext())
        show { LibraryScaffold(Tab.SETTINGS, {}, {}) { space -> SettingsTab(settings, {}, space) } }
        rule.onNodeWithText("Dark").performClick()
        assertEquals(Appearance.DARK, Settings(ApplicationProvider.getApplicationContext()).appearance)
    }

    @Test @Config(qualifiers = "+night") fun excelNight() {
        viewer("Budget 2027.xlsx")
        capture("excel_night")
    }

    private fun viewer(name: String, office: FakeOffice = FakeOffice(), slides: Boolean = false): ViewerViewModel {
        val kind = kindOf(name)
        val repository = FakeRepository(source, listOf(item(name, kind)))
        val deps = ViewerDeps(
            repository, office, cache, CoroutineScope(Dispatchers.Unconfined),
            openPdf = { FakePages(slides) }, io = Dispatchers.Unconfined,
        )
        val model = ViewerViewModel(name, deps)
        show { ViewerContent(model, {}, {}, {}) }
        return model
    }

    @Test fun pdf() {
        viewer("Lease agreement.pdf")
        capture("pdf")
    }

    @Test fun word() {
        viewer("Training proposal.docx")
        capture("word")
    }

    @Test fun wordReading() {
        viewer("Training proposal.docx")
        rule.onNodeWithContentDescription("More options").performClick()
        rule.onNodeWithText("Reading view").performClick()
        capture("word_reading")
    }

    @Test fun excel() {
        val model = viewer("Budget 2027.xlsx")
        capture("excel_first")
        val sheets = (model.content as Content.Sheets).state
        runBlocking { sheets.select(4500, 2700) }
        capture("excel")
    }

    @Test fun excelFrozen() {
        val model = viewer("Budget 2027.xlsx")
        capture("excel_first")
        val sheets = (model.content as Content.Sheets).state
        runBlocking { sheets.select(2000, 900) }
        sheets.toggleFreeze()
        sheets.viewport.scrollBy(0f, 400f)
        capture("excel_frozen")
    }

    @Test fun excelOtherSheet() {
        viewer("Budget 2027.xlsx")
        capture("excel_first")
        rule.onNodeWithText("Details").performClick()
        capture("excel_second_sheet")
    }

    @Test fun powerPoint() {
        writeSamplePptx(source)
        val model = viewer("Quarterly review.pptx", slides = true)
        model.slide = 1
        capture("powerpoint")
    }

    @Test fun slideshow() {
        val model = viewer("Quarterly review.pptx", slides = true)
        model.playing = true
        capture("slideshow")
    }

    @Test fun password() {
        viewer("Secret.docx", FakeOffice().apply { password = "x" })
        rule.waitForIdle()
        rule.onNodeWithText("Password needed").assertExists()
        rule.onNodeWithText("Open").assertIsNotEnabled()
    }
}
