package com.dogscan.scan

import java.io.File
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Rect

internal object Native {
    init {
        nu.pattern.OpenCV.loadLocally()
    }

    fun load() = Unit
}

internal val modelFolder = File(System.getProperty("dogscan.models") ?: "../app/src/main/assets/models")

internal fun meanDifference(a: Mat, b: Mat): Double {
    val difference = Mat()
    Core.absdiff(a, b, difference)
    val mean = Core.mean(difference)
    difference.release()
    return mean.`val`.take(a.channels()).average()
}

internal fun Mat.meanOf(area: Rect): DoubleArray {
    val part = submat(area)
    return Core.mean(part).`val`.also { part.release() }
}
