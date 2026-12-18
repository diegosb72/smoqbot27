package com.arena.packopener

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

data class OcrItem(val text: String, val rect: Rect)

/**
 * OCR con ML Kit (100% offline, modelo incluido en el APK).
 * Devuelve cada línea de texto con su rectángulo en coordenadas del bitmap.
 */
object OcrAnalyzer {

    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    fun analyze(bitmap: Bitmap, onDone: (List<OcrItem>) -> Unit) {
        try {
            recognizer.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener { result ->
                    val items = ArrayList<OcrItem>()
                    for (block in result.textBlocks) {
                        for (line in block.lines) {
                            val t = line.text.trim()
                            if (t.isNotEmpty()) {
                                items.add(OcrItem(t.uppercase(), line.boundingBox ?: Rect(0, 0, 1, 1)))
                                // ML Kit can join a score with other text in a line;
                                // keep word boxes as well for precise card scoring.
                                for (element in line.elements) {
                                    val box = element.boundingBox ?: continue
                                    val word = element.text.trim()
                                    if (word.isNotEmpty()) items.add(OcrItem(word.uppercase(), box))
                                }
                            }
                        }
                    }
                    onDone(items)
                }
                .addOnFailureListener { onDone(emptyList()) }
        } catch (t: Throwable) {
            onDone(emptyList())
        }
    }
}
