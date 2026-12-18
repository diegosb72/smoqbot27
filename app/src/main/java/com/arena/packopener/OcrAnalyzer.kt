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

    /** Re-read likely pick cards enlarged, preserving their original coordinates.
     * Full-screen OCR remains authoritative for buttons; disagreements in a
     * card's score are treated as unreadable by PickParser. */
    fun analyzeForGame(bitmap: Bitmap, onDone: (List<OcrItem>) -> Unit) {
        analyze(bitmap) { full ->
            val w = bitmap.width
            val h = bitmap.height
            if (PickParser.parse(full, w, h).size < 2) {
                onDone(full)
            } else {
                val regions = listOf(
                    floatArrayOf(.10f, .17f, .43f, .36f),
                    floatArrayOf(.55f, .17f, .88f, .36f),
                    floatArrayOf(.33f, .52f, .66f, .72f)
                )
                val combined = full.toMutableList()
                fun scan(index: Int) {
                    if (index == regions.size) { onDone(combined); return }
                    val r = regions[index]
                    val left = (r[0] * w).toInt().coerceIn(0, w - 1)
                    val top = (r[1] * h).toInt().coerceIn(0, h - 1)
                    val right = (r[2] * w).toInt().coerceIn(left + 1, w)
                    val bottom = (r[3] * h).toInt().coerceIn(top + 1, h)
                    val crop = Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
                    val enlarged = Bitmap.createScaledBitmap(crop, crop.width * 2, crop.height * 2, true)
                    if (enlarged !== crop) crop.recycle()
                    analyze(enlarged) { more ->
                        combined.addAll(more.map { item ->
                            OcrItem(item.text, Rect(left + item.rect.left / 2, top + item.rect.top / 2,
                                left + item.rect.right / 2, top + item.rect.bottom / 2))
                        })
                        enlarged.recycle()
                        scan(index + 1)
                    }
                }
                scan(0)
            }
        }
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
