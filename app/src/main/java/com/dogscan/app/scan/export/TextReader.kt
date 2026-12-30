package com.dogscan.app.scan.export

import android.graphics.BitmapFactory
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File

/** A line of text with its box in pixels of the picture. */
data class TextLine(val text: String, val left: Float, val top: Float, val right: Float, val bottom: Float)

/** Blocks; call off the main thread. */
fun interface TextReader {
    fun read(picture: File): List<TextLine>
}

/** Recognition with the model bundled in the app, nothing leaves the phone. */
class MlKitTextReader : TextReader {
    override fun read(picture: File): List<TextLine> {
        val bitmap = BitmapFactory.decodeFile(picture.path) ?: return emptyList()
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        return try {
            Tasks.await(recognizer.process(InputImage.fromBitmap(bitmap, 0))).textBlocks.flatMap { it.lines }.mapNotNull { line ->
                line.boundingBox?.let { TextLine(line.text, it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat()) }
            }
        } finally {
            recognizer.close()
            bitmap.recycle()
        }
    }
}
