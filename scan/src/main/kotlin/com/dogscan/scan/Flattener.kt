package com.dogscan.scan

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc

/** UVDoc (MIT). The model predicts a coarse grid; the warp itself runs on the full-size page. */
internal class Flattener(private val model: OnnxModel) {
    fun flatten(page: Mat): Mat = scoped {
        val rgb = colorConverted(resized(page, WIDTH, HEIGHT, Imgproc.INTER_AREA), Imgproc.COLOR_BGR2RGB)
        val input = converted(rgb, CvType.CV_32F).toFloats()
        val grid = model.run(planar(input) { v, _ -> v / 255f }, 1, 3, HEIGHT.toLong(), WIDTH.toLong())
        val gridHeight = grid.shape[2].toInt()
        val gridWidth = grid.shape[3].toInt()

        /** One full-size remap table from one plane of the grid, which runs from -1 to 1. */
        fun map(plane: Int, size: Int): Mat {
            val coarse = Mat(gridHeight, gridWidth, CvType.CV_32F).own()
            val from = plane * gridWidth * gridHeight
            coarse.put(0, 0, grid.data.copyOfRange(from, from + gridWidth * gridHeight))
            val full = resized(coarse, page.cols(), page.rows())
            val half = (size - 1) / 2.0
            full.convertTo(full, CvType.CV_32F, half, half)
            return full
        }
        val x = map(0, page.cols())
        val y = map(1, page.rows())
        Mat().also { Imgproc.remap(page, it, x, y, Imgproc.INTER_CUBIC, Core.BORDER_REPLICATE) }
    }

    private companion object {
        const val WIDTH = 488
        const val HEIGHT = 712
    }
}
