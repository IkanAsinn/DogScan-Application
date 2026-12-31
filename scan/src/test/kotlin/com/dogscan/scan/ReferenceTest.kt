package com.dogscan.scan

import java.io.File
import kotlin.math.hypot
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgcodecs.Imgcodecs
import org.opencv.imgproc.Imgproc

/**
 * Compares with results of the Python spike on real photos. The folder holds, per photo, `name.txt`
 * (key=value: photo path, quad, stage times) and quarter-size `name.clean.png` / `name.bw.png`.
 * Results of this run are written to its `kotlin` subfolder.
 */
class ReferenceTest {
    private val timings = linkedMapOf<String, MutableList<Pair<Long, Long>>>()

    private fun <T> timed(stage: String, python: Map<String, String>, block: () -> T): T {
        val start = System.nanoTime()
        val result = block()
        val ms = (System.nanoTime() - start) / 1_000_000
        timings.getOrPut(stage) { ArrayList() }.add(ms to (python["ms.$stage"]?.toLong() ?: -1))
        return result
    }

    @Test
    fun matchesThePythonEngine() {
        val folder = System.getProperty("dogscan.reference")?.let(::File)
        assumeTrue("no reference folder", folder?.isDirectory == true)
        Native.load()
        val output = File(folder, "kotlin").also { it.mkdirs() }
        val failures = ArrayList<String>()
        val finderModel = OnnxModel(File(modelFolder, "docaligner-lcnet100.onnx"))
        val uprightModel = OnnxModel(File(modelFolder, "doc_ori.onnx"))
        val flattenModel = OnnxModel(File(modelFolder, "uvdoc_grid.onnx"))
        val finder = PageFinder(finderModel)
        val upright = Upright(uprightModel)
        val flattener = Flattener(flattenModel)

        println("threads: opencv ${Core.getNumThreads()}, cpus ${Runtime.getRuntime().availableProcessors()}")
        println("%-14s %9s %9s %7s %7s %9s".format("photo", "corners%", "fast%", "clean", "bw", "total ms"))
        ScanEngine(modelFolder).use { engine ->
            for (file in folder!!.listFiles { f -> f.extension == "txt" }!!.sorted()) {
                val name = file.nameWithoutExtension
                val python = file.readLines().associate { it.substringBefore('=') to it.substringAfter('=') }
                val photo = Imgcodecs.imread(python.getValue("photo"))
                val expected = python.getValue("quad").split(' ').map { it.toDouble() }
                val diagonal = hypot(photo.cols().toDouble(), photo.rows().toDouble())
                fun cornerError(quad: Quad) = quad.points().mapIndexed { i, p ->
                    hypot(p.x - expected[2 * i], p.y - expected[2 * i + 1])
                }.average() / diagonal * 100

                val start = System.nanoTime()
                val found = timed("find", python) { finder.find(photo) }
                assertNotNull(name, found)
                var sheet = timed("straighten", python) { straighten(photo, found!!.quad, 0.06f) }
                sheet = timed("upright", python) { upright.turn(sheet) } ?: sheet
                sheet = timed("flatten", python) { flattener.flatten(sheet) }
                sheet = timed("level", python) { levelLines(sheet) } ?: sheet
                val page = timed("edges", python) { sheet.finished() }
                val even = timed("even", python) { engine.evenLight(page) }
                val clean = timed("clean", python) { engine.applyLook(even, page, Look.CLEAN) }
                val bw = timed("bw", python) { engine.applyLook(even, page, Look.BLACK_WHITE) }
                val total = (System.nanoTime() - start) / 1_000_000
                timed("keep", python) { engine.applyLook(even, page, Look.CLEAN) }.release()
                timed("fast", python) { finder.findFast(photo) }
                val fast = finder.findFast(photo)

                fun compare(picture: Mat, look: String): Double {
                    val reference = Imgcodecs.imread(File(folder, "$name.$look.png").path)
                    val small = Mat()
                    Imgproc.resize(picture, small, Size(), 0.25, 0.25, Imgproc.INTER_AREA)
                    Imgcodecs.imwrite(File(output, "$name.$look.png").path, small)
                    // A corner off by a pixel changes the size slightly.
                    if (small.size() != reference.size()) Imgproc.resize(small, small, reference.size())
                    return meanDifference(small, reference)
                }
                val corners = cornerError(found!!.quad)
                val cleanError = compare(clean, "clean")
                val bwError = compare(bw, "bw")
                println(
                    "%-14s %9.3f %9.3f %7.2f %7.2f %9d".format(
                        name, corners, fast?.let { cornerError(it.quad) } ?: -1.0, cleanError, bwError, total,
                    ),
                )
                if (corners > 0.5 || cleanError > 6 || bwError > 6) failures.add(name)
                listOf(photo, page, even, clean, bw).forEach { it.release() }
            }
        }
        listOf(finderModel, uprightModel, flattenModel).forEach { it.close() }

        val pair = File(folder, "pair.off.jpg")
        if (pair.exists()) {
            val off = Imgcodecs.imread(pair.path)
            val on = Imgcodecs.imread(File(folder, "pair.on.jpg").path)
            ScanEngine(modelFolder).use { engine ->
                val merged = timed("pair", emptyMap()) { engine.mergeTwoShots(off, on) }
                assertNotNull("pair", merged)
                val small = Mat()
                Imgproc.resize(merged, small, Size(), 0.25, 0.25, Imgproc.INTER_AREA)
                Imgcodecs.imwrite(File(output, "pair.merged.png").path, small)
                val error = meanDifference(small, Imgcodecs.imread(File(folder, "pair.merged.png").path))
                println("two shots: difference %.2f".format(error))
                if (error > 6) failures.add("pair")
            }
        }

        println("%-12s %10s %10s   (median ms)".format("stage", "kotlin", "python"))
        for ((stage, values) in timings) {
            val kotlin = values.map { it.first }.sorted()[values.size / 2]
            val python = values.map { it.second }.sorted()[values.size / 2]
            println("%-12s %10d %10s".format(stage, kotlin, if (python < 0) "-" else python.toString()))
        }
        assertTrue("differs from Python: $failures", failures.isEmpty())
    }
}
