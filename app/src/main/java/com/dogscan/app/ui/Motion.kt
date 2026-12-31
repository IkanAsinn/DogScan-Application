package com.dogscan.app.ui

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.unveilIn
import androidx.compose.animation.veilOut
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigationevent.NavigationEvent

/**
 * How screens follow each other: a new one slides over the old one, and Back slides it off again. The screen below moves
 * a little and is darker while it is covered.
 */
object Motion {
    private const val MILLIS = 280
    private val Shade = Color.Black.copy(alpha = .4f)

    val open: EnterTransition get() = slideInHorizontally(tween(MILLIS)) { it }
    val cover: ExitTransition get() = slideOutHorizontally(tween(MILLIS)) { -it / 4 } + veilOut(tween(MILLIS), Shade)

    val uncover get() = uncover(1, FastOutSlowInEasing)
    val close get() = close(1, FastOutSlowInEasing)

    /** The same for the back gesture. The screen goes the way of the finger, and evenly, so that it stays with it. */
    fun uncover(edge: Int) = uncover(direction(edge), LinearEasing)
    fun close(edge: Int) = close(direction(edge), LinearEasing)

    private fun direction(edge: Int) = if (edge == NavigationEvent.EDGE_RIGHT) -1 else 1

    private fun uncover(direction: Int, easing: Easing): EnterTransition =
        slideInHorizontally(tween(MILLIS, easing = easing)) { -direction * it / 4 } + unveilIn(tween(MILLIS, easing = easing), Shade)

    private fun close(direction: Int, easing: Easing): ExitTransition =
        slideOutHorizontally(tween(MILLIS, easing = easing)) { direction * it }
}

/** A [NavHost] whose screens move as [Motion] says. */
@Composable
fun SlidingNavHost(nav: NavHostController, start: String, screens: NavGraphBuilder.() -> Unit) = NavHost(
    nav, start,
    enterTransition = { Motion.open }, exitTransition = { Motion.cover },
    popEnterTransition = { Motion.uncover }, popExitTransition = { Motion.close },
    predictivePopEnterTransition = { edge -> Motion.uncover(edge) }, predictivePopExitTransition = { edge -> Motion.close(edge) },
    builder = screens,
)
