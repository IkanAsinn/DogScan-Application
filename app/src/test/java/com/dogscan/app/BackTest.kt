package com.dogscan.app

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.dogscan.app.library.AboutScreen
import com.dogscan.app.library.HomeActions
import com.dogscan.app.library.HomeState
import com.dogscan.app.library.HomeTab
import com.dogscan.app.library.LibraryScaffold
import com.dogscan.app.library.Tab
import com.dogscan.app.ui.DogScanTheme
import com.dogscan.app.ui.SlidingNavHost
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What is on screen while the user swipes back. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-xhdpi")
class BackTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private lateinit var nav: NavHostController
    private var homeBacks = 0

    private fun start() {
        rule.setContent {
            nav = rememberNavController()
            DogScanTheme {
                SlidingNavHost(nav, "home") {
                    composable("home") {
                        // Like the camera and the tabs, which do something of their own on Back.
                        BackHandler { homeBacks++ }
                        LibraryScaffold(Tab.HOME, {}, {}) { space ->
                            HomeTab(HomeState(sampleItems, "", null, true), HomeActions(), { null }, space)
                        }
                    }
                    composable("about") { AboutScreen {} }
                }
            }
        }
        rule.runOnIdle { nav.navigate("about") }
        rule.waitForIdle()
    }

    private fun swipe(progress: Float, edge: Int) {
        val back = rule.activity.onBackPressedDispatcher
        rule.runOnIdle {
            back.dispatchOnBackStarted(BackEventCompat(0f, 400f, 0f, edge))
            back.dispatchOnBackProgressed(BackEventCompat(0f, 400f, progress, edge))
        }
        rule.waitForIdle()
    }

    private fun title() = rule.onNodeWithText("About & licenses").getBoundsInRoot()

    @Test fun screenFollowsTheFinger() {
        start()
        val rest = title()

        swipe(.5f, BackEventCompat.EDGE_LEFT)
        assertEquals(195f, (title().left - rest.left).value, 2f)
        assertEquals("the size stays", (rest.bottom - rest.top).value, (title().bottom - title().top).value, .5f)
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/back_from_left.png")

        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        assertEquals("home", nav.currentDestination?.route)
        assertEquals("the gesture belongs to the screen on top", 0, homeBacks)
        rule.onNodeWithText("About & licenses").assertDoesNotExist()
    }

    @Test fun backButton() {
        start()
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        assertEquals("home", nav.currentDestination?.route)
        assertEquals(0, homeBacks)

        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals(1, homeBacks)
    }

    @Test fun swipeFromTheRightAndCancel() {
        start()
        val rest = title()

        swipe(.3f, BackEventCompat.EDGE_RIGHT)
        assertTrue(title().left < rest.left - 100.dp)
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/back_from_right.png")

        rule.runOnIdle { rule.activity.onBackPressedDispatcher.dispatchOnBackCancelled() }
        rule.waitForIdle()
        assertEquals("about", nav.currentDestination?.route)
        assertEquals(rest.left.value, title().left.value, .5f)
    }
}
