package com.dogscan.app.scan.session

import com.dogscan.scan.Corner
import com.dogscan.scan.Look
import com.dogscan.scan.Quad
import java.util.UUID
import kotlinx.serialization.Serializable

enum class ScanMode { SINGLE, BATCH, BOOK, ID_CARD, SLIDES, WHITEBOARD }

enum class Half { LEFT, RIGHT }

/**
 * One original photo of a page. [corners] holds x, y of the four corners in pixels of the upright photo,
 * or null while the page has not been looked for yet. [flatten] is off when the whole photo is used.
 * [flat] marks a screen or a board, which is never bent like paper.
 */
@Serializable
data class Shot(val photo: String, val corners: List<Float>? = null, val flatten: Boolean = true, val flat: Boolean = false) {
    val quad: Quad?
        get() = corners?.let { c -> Quad(Corner(c[0], c[1]), Corner(c[2], c[3]), Corner(c[4], c[5]), Corner(c[6], c[7])) }

    fun with(quad: Quad, flatten: Boolean = !flat) =
        copy(corners = quad.corners.flatMap { listOf(it.x, it.y) }, flatten = flatten)
}

/** Everything needed to render a page again from its originals. An ID card page has two shots. */
@Serializable
data class Page(
    val id: String,
    val shots: List<Shot>,
    val rotation: Int = 0,
    val half: Half? = null,
    val look: Look = Look.CLEAN,
    val strength: Float = 1f,
    val keepInk: Boolean = true,
) {
    val isIdCard get() = shots.size > 1

    fun withShot(index: Int, shot: Shot) = copy(shots = shots.mapIndexed { i, old -> if (i == index) shot else old })
}

@Serializable
data class ScanSession(val id: String, val pages: List<Page> = emptyList()) {
    fun add(vararg added: Page) = copy(pages = pages + added)

    fun update(pageId: String, change: (Page) -> Page) = copy(pages = pages.map { if (it.id == pageId) change(it) else it })

    fun remove(pageId: String) = copy(pages = pages.filterNot { it.id == pageId })

    fun insert(index: Int, page: Page) = copy(pages = pages.toMutableList().apply { add(index.coerceIn(0, size), page) })

    fun move(from: Int, to: Int): ScanSession =
        if (from !in pages.indices || to !in pages.indices) this
        else copy(pages = pages.toMutableList().apply { add(to, removeAt(from)) })
}

fun newId(): String = UUID.randomUUID().toString().take(12)
