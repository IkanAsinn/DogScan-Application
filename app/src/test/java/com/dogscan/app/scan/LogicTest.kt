package com.dogscan.app.scan

import com.dogscan.app.scan.camera.AutoCapture
import com.dogscan.app.scan.camera.frameToView
import com.dogscan.app.scan.camera.isUnevenlyLit
import com.dogscan.app.scan.camera.smooth
import com.dogscan.app.scan.export.safeName
import com.dogscan.app.scan.screens.moveHandle
import com.dogscan.app.scan.session.Page
import com.dogscan.app.scan.session.ScanSession
import com.dogscan.app.scan.session.SessionStore
import com.dogscan.app.scan.session.Shot
import com.dogscan.scan.Corner
import com.dogscan.scan.FoundPage
import com.dogscan.scan.Look
import com.dogscan.scan.Quad
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private fun page(id: String, photo: String = "$id.jpg") = Page(id, listOf(Shot(photo)))

private fun square(offset: Float = 0f) = Quad(
    Corner(.2f + offset, .2f), Corner(.8f + offset, .2f), Corner(.8f + offset, .8f), Corner(.2f + offset, .8f),
)

class SessionTest {
    @get:Rule val temp = TemporaryFolder()

    private fun SessionStore.photo(session: String, name: String) = File(folder(session), name).writeText("x")

    @Test fun savedSessionIsRestored() {
        val store = SessionStore(temp.root)
        val changed = page("a").copy(rotation = 90, look = Look.GRAY, strength = .4f, keepInk = false)
            .withShot(0, Shot("a.jpg").with(square()))
        val session = ScanSession("s", listOf(changed, page("b")))
        store.photo("s", "a.jpg")
        store.photo("s", "b.jpg")
        store.save(session)

        assertEquals(session, SessionStore(temp.root).load("s"))
        assertEquals(session, store.unfinished())
        assertEquals(square(), store.load("s")!!.pages[0].shots[0].quad)
    }

    @Test fun pagesWithoutPhotoAndEmptySessionsAreDropped() {
        val store = SessionStore(temp.root)
        store.save(ScanSession("s", listOf(page("gone"))))
        store.save(ScanSession("empty"))

        assertNull(store.unfinished())
        assertFalse(File(temp.root, "empty").exists())
    }

    @Test fun pagesMoveAndComeBack() {
        val session = ScanSession("s", listOf(page("a"), page("b"), page("c")))
        assertEquals(listOf("b", "c", "a"), session.move(0, 2).pages.map { it.id })
        assertEquals(listOf("c", "a", "b"), session.move(2, 0).pages.map { it.id })
        assertEquals(session, session.move(0, 7))
        assertEquals(session, session.remove("b").insert(1, session.pages[1]))
    }
}

class AutoCaptureTest {
    private val auto = AutoCapture()
    private fun sure(offset: Float = 0f) = FoundPage(square(offset), .9f)

    @Test fun firesAfterASteadySecondAndOnlyOnce() {
        assertFalse(auto.feed(sure(), 0))
        assertFalse(auto.feed(sure(.01f), 900))
        assertTrue(auto.feed(sure(), 1000))
        assertFalse(auto.feed(sure(), 2500))
        assertFalse(auto.feed(sure(.01f), 5000))
    }

    @Test fun movingOrUnsureRestartsTheWait() {
        auto.feed(sure(), 0)
        assertFalse(auto.feed(sure(.1f), 800))
        assertFalse(auto.feed(sure(.1f), 1500))
        assertTrue(auto.feed(sure(.1f), 1800))
        auto.captured(null)
        auto.feed(sure(), 3000)
        assertFalse(auto.feed(FoundPage(square(), .2f), 3500))
        assertFalse(auto.feed(sure(), 4100))
    }

    @Test fun firesAgainWhenTheViewChanges() {
        auto.feed(sure(), 0)
        assertTrue(auto.feed(sure(), 1000))
        // A short dropout is noise, a longer one means the page left.
        auto.feed(null, 1100)
        auto.feed(sure(), 1200)
        assertFalse(auto.feed(sure(), 2500))
        auto.feed(null, 3000)
        auto.feed(null, 3600)
        auto.feed(sure(), 3700)
        assertTrue(auto.feed(sure(), 4700))
        assertFalse(auto.feed(sure(.18f), 5000))
        assertTrue(auto.feed(sure(.18f), 6000))
    }
}

class CameraMathTest {
    @Test fun frameFillsTheViewAroundTheMiddle() {
        // A 3:4 frame in a 390x500 view is scaled to 390x520 and cut by 10 at top and bottom.
        assertEquals(Corner(0f, -10f), frameToView(Corner(0f, 0f), 480, 640, 390f, 500f))
        assertEquals(Corner(390f, 510f), frameToView(Corner(1f, 1f), 480, 640, 390f, 500f))
        // A wide view cuts the sides of a tall frame instead.
        assertEquals(Corner(200f, 100f), frameToView(Corner(.5f, .5f), 640, 480, 400f, 200f))
    }

    @Test fun smoothingEasesSmallMovesAndFollowsJumps() {
        assertEquals(.209f, smooth(square(), square(.02f)).topLeft.x, 1e-4f)
        assertEquals(square(.3f), smooth(square(), square(.3f)))
    }

    @Test fun shadowOverHalfThePageIsUneven() {
        val whole = Quad(Corner(0f, 0f), Corner(1f, 0f), Corner(1f, 1f), Corner(0f, 1f))
        val even = IntArray(100 * 100) { 0xFFDDDDDD.toInt() }
        val shadowed = IntArray(100 * 100) { if (it % 100 < 50) 0xFF707070.toInt() else 0xFFDDDDDD.toInt() }
        assertFalse(isUnevenlyLit(even, 100, 100, whole))
        assertTrue(isUnevenlyLit(shadowed, 100, 100, whole))
    }

    @Test fun edgeHandleMovesBothCornersAndStaysInThePhoto() {
        val quad = moveHandle(square().scaled(100f), 4, 500f, -5f, 100, 100)
        assertEquals(Corner(100f, 15f), quad.topLeft)
        assertEquals(Corner(100f, 15f), quad.topRight)
        assertEquals(square().scaled(100f).bottomLeft, quad.bottomLeft)
    }

    @Test fun fileNamesAreMadeSafe() {
        assertEquals("a b c", safeName(" a/b:c. ", "x"))
        assertEquals("x", safeName("///", "x"))
    }
}
