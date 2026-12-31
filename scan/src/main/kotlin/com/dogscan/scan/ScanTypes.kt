package com.dogscan.scan

/** A position in pixels of the photo. */
data class Corner(val x: Float, val y: Float)

/** The four corners of the paper, clockwise from the top left as seen in the photo. */
data class Quad(val topLeft: Corner, val topRight: Corner, val bottomRight: Corner, val bottomLeft: Corner) {
    val corners get() = listOf(topLeft, topRight, bottomRight, bottomLeft)

    fun scaled(sx: Float, sy: Float = sx) = Quad(
        Corner(topLeft.x * sx, topLeft.y * sy), Corner(topRight.x * sx, topRight.y * sy),
        Corner(bottomRight.x * sx, bottomRight.y * sy), Corner(bottomLeft.x * sx, bottomLeft.y * sy),
    )

    companion object {
        fun whole(width: Int, height: Int) =
            Quad(Corner(0f, 0f), Corner(width.toFloat(), 0f), Corner(width.toFloat(), height.toFloat()), Corner(0f, height.toFloat()))
    }
}

/** [confidence] from 0 to 1. Below [SURE] the photo probably shows no complete page. */
data class FoundPage(val quad: Quad, val confidence: Float) {
    companion object { const val SURE = 0.5f }
}

/** [NONE] leaves the page as it was photographed. */
enum class Look { NONE, CLEAN, COLOR, GRAY, BLACK_WHITE }
