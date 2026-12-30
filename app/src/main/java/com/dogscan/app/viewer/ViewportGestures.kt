package com.dogscan.app.viewer

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.semantics
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Pan with fling, pinch and double tap zoom, and taps. [origin] is where the viewport starts inside the element.
 */
@Composable
fun Modifier.viewportGestures(viewport: Viewport, origin: Offset = Offset.Zero, onTap: (Offset) -> Unit = {}): Modifier {
    val scope = rememberCoroutineScope()
    val tap by rememberUpdatedState(onTap)
    val start by rememberUpdatedState(origin)
    return semantics {
        // Lets screen readers scroll the drawn content.
        scrollBy { dx, dy -> viewport.scrollBy(dx, dy); true }
    }.pointerInput(viewport) {
        detectTapGestures(
            onDoubleTap = { at ->
                val zoomedIn = viewport.zoom > viewport.fitZoom * 1.2f
                viewport.zoomTo(viewport.fitZoom * if (zoomedIn) 1f else 2.5f, at.x - start.x, at.y - start.y)
                viewport.settle()
            },
            onTap = { tap(it) },
        )
    }.pointerInput(viewport) {
        var fling: Job? = null
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            fling?.cancel()
            val velocity = VelocityTracker()
            var travelled = Offset.Zero
            var scale = 1f
            var moving = false
            var fingers = 1
            do {
                val event = awaitPointerEvent()
                val pan = event.calculatePan()
                val zoom = event.calculateZoom()
                travelled += pan
                scale *= zoom
                fingers = maxOf(fingers, event.changes.count { it.pressed })
                moving = moving || travelled.getDistance() > viewConfiguration.touchSlop || abs(scale - 1f) > .03f
                if (moving) {
                    val centroid = event.calculateCentroid(useCurrent = false)
                    if (zoom != 1f && centroid.isSpecified) {
                        viewport.zoomTo(viewport.zoom * zoom, centroid.x - start.x, centroid.y - start.y)
                    }
                    viewport.scrollBy(-pan.x, -pan.y)
                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                }
                event.changes.firstOrNull { it.pressed }?.let { velocity.addPosition(it.uptimeMillis, it.position) }
            } while (event.changes.any { it.pressed })
            viewport.settle()
            if (moving && fingers == 1) {
                val speed = velocity.calculateVelocity()
                fling = scope.launch {
                    launch { decay(speed.x) { viewport.scrollBy(-it, 0f) } }
                    decay(speed.y) { viewport.scrollBy(0f, -it) }
                }
            }
        }
    }
}

private suspend fun decay(velocity: Float, move: (Float) -> Unit) {
    var last = 0f
    AnimationState(0f, velocity).animateDecay(exponentialDecay(frictionMultiplier = .8f)) {
        move(value - last)
        last = value
    }
}
