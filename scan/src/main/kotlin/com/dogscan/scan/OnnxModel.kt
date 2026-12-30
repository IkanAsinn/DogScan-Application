package com.dogscan.scan

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.Closeable
import java.io.File
import java.nio.FloatBuffer

internal class Tensor(val data: FloatArray, val shape: LongArray)

/** A one-input, one-output model. The session is created on first use because loading takes a while. */
internal class OnnxModel(private val file: File) : Closeable {
    private var session: OrtSession? = null

    fun run(input: FloatArray, vararg shape: Long): Tensor {
        val env = OrtEnvironment.getEnvironment().apply { setTelemetry(false) }
        val session = session ?: OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(THREADS)
            env.createSession(file.path, options)
        }.also { session = it }
        OnnxTensor.createTensor(env, FloatBuffer.wrap(input), shape).use { tensor ->
            session.run(mapOf(session.inputNames.first() to tensor)).use { results ->
                val output = results.get(0) as OnnxTensor
                val buffer = output.floatBuffer
                return Tensor(FloatArray(buffer.remaining()).also { buffer.get(it) }, output.info.shape)
            }
        }
    }

    override fun close() {
        session?.close()
        session = null
    }

    private companion object {
        const val THREADS = 4
    }
}

/** Turns interleaved pixel values (HWC) into the planar layout (CHW) the models expect. */
internal inline fun planar(pixels: FloatArray, value: (Float, Int) -> Float): FloatArray {
    val count = pixels.size / 3
    val out = FloatArray(pixels.size)
    for (i in 0 until count) {
        for (c in 0 until 3) out[c * count + i] = value(pixels[i * 3 + c], c)
    }
    return out
}
