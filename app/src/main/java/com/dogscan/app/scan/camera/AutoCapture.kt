package com.dogscan.app.scan.camera

import com.dogscan.scan.Corner
import com.dogscan.scan.FoundPage
import com.dogscan.scan.Quad
import kotlin.math.hypot

/** Largest distance between matching corners. Quads here use coordinates from 0 to 1. */
fun Quad.distanceTo(other: Quad) =
    corners.zip(other.corners).maxOf { (a, b) -> hypot(a.x - b.x, a.y - b.y) }

/** Calms the live outline. A jump to another place is followed at once. */
fun smooth(previous: Quad?, next: Quad, weight: Float = .45f): Quad {
    if (previous == null || previous.distanceTo(next) > .12f) return next
    fun mix(a: Corner, b: Corner) =
        Corner(a.x + (b.x - a.x) * weight, a.y + (b.y - a.y) * weight)
    return Quad(
        mix(previous.topLeft, next.topLeft), mix(previous.topRight, next.topRight),
        mix(previous.bottomRight, next.bottomRight), mix(previous.bottomLeft, next.bottomLeft),
    )
}

/**
 * Says when to take the picture: the page is sure and still for [holdMs]. After a capture it waits until
 * the view changes (the page leaves or moves far) so one page is not taken twice.
 */
class AutoCapture(private val holdMs: Long = 1000) {
    private var anchor: Quad? = null
    private var since = 0L
    private var taken: Quad? = null
    private var lostSince: Long? = null

    fun feed(found: FoundPage?, timeMs: Long): Boolean {
        if (found == null || found.confidence < FoundPage.SURE) {
            anchor = null
            val lost = lostSince ?: timeMs.also { lostSince = it }
            if (timeMs - lost >= GONE_MS) taken = null
            return false
        }
        lostSince = null
        val quad = found.quad
        taken?.let {
            if (quad.distanceTo(it) < MOVED_FAR) return false
            taken = null
        }
        val start = anchor
        if (start == null || quad.distanceTo(start) > STILL) {
            anchor = quad
            since = timeMs
            return false
        }
        if (timeMs - since < holdMs) return false
        captured(quad)
        return true
    }

    /** Also called for a picture taken by hand. */
    fun captured(quad: Quad?) {
        taken = quad
        anchor = null
    }

    private companion object {
        const val STILL = .03f
        const val MOVED_FAR = .15f
        const val GONE_MS = 500L
    }
}
