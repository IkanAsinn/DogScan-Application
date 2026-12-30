package com.dogscan.app.scan.imaging

import android.graphics.Bitmap
import com.dogscan.app.scan.session.Half
import com.dogscan.scan.FoundPage
import com.dogscan.scan.Look
import com.dogscan.scan.Quad
import java.io.File

/** Settings of [Imaging.cut]. Rotation is applied before the half is taken, so halves stay left and right. */
data class Cut(val quad: Quad, val flatten: Boolean, val rotation: Int = 0, val half: Half? = null)

data class Finish(val look: Look, val strength: Float, val keepInk: Boolean)

/** The scan engine as the screens need it: picture files in, picture files out. All calls block. */
interface Imaging {
    fun findPage(photo: File): FoundPage?

    /** Quick look at one camera frame. */
    fun findPageFast(frame: Bitmap): FoundPage?

    fun cut(photo: File, cut: Cut, out: File)

    /** Evens the light and applies the look. [maxSide] shrinks the picture first, for previews. */
    fun finish(cut: File, finish: Finish, out: File, maxSide: Int = Int.MAX_VALUE)

    /** Returns false when the two photos cannot be matched. */
    fun merge(flashOff: File, flashOn: File, out: File): Boolean
}
