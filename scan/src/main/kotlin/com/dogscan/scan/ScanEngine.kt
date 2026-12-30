package com.dogscan.scan

import java.io.Closeable
import java.io.File
import org.opencv.core.Mat

/**
 * Turns a photo of paper into a clean page. All pictures are 8-bit BGR. Functions never change their input
 * and return a new Mat that the caller releases. Safe to call from any one thread at a time.
 *
 * [models] is a folder with docaligner-lcnet100.onnx, doc_ori.onnx and uvdoc_grid.onnx.
 */
class ScanEngine(private val models: File) : Closeable {
    /** Slow and exact, for a taken photo. */
    fun findPage(photo: Mat): FoundPage? = TODO()

    /** One quick pass for camera frames. */
    fun findPageFast(frame: Mat): FoundPage? = TODO()

    /** Cuts the page out, straightens it, optionally turns it upright and flattens curved paper. */
    fun cutPage(photo: Mat, quad: Quad, flatten: Boolean = true, upright: Boolean = true): Mat = TODO()

    /** Removes shadows and tint. [strength] from 0 (as photographed) to 1. */
    fun evenLight(page: Mat, strength: Float = 1f): Mat = TODO()

    /** [even] is the result of [evenLight] for [page]. [keepInk] keeps stamps and signatures in color. */
    fun applyLook(even: Mat, page: Mat, look: Look, keepInk: Boolean = true): Mat = TODO()

    /** Joins a photo without flash and one with flash. Returns null when they cannot be matched. */
    fun mergeTwoShots(flashOff: Mat, flashOn: Mat): Mat? = TODO()

    override fun close() = Unit
}
