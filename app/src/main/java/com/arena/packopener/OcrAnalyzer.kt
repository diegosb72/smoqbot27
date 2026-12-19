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
    fun analyzeForGame(bitmap: Bitmap, requireNames: Boolean = false, onDone: (List<OcrItem>) -> Unit) {
        analyze(bitmap) { full ->
            val w = bitmap.width
            val h = bitmap.height
            // A single recognizable card can be enough to justify a closer
            // look; special designs must not need to match a template first.
            // Do not perform the extra scans on obvious pack/result screens.
            val quickCards = PickParser.parse(full, w, h)
            if (quickCards.size == 3 && quickCards.all { it.rating != null && (!requireNames || it.name.length >= 3) }) {
                // Most frames are already clear; avoid three extra OCR passes.
                onDone(full)
            } else if (quickCards.isEmpty() || obviousNonPick(full)) {
                onDone(full)
            } else {
                val regions = listOf(
                    floatArrayOf(.10f, .17f, .43f, .36f),
                    floatArrayOf(.55f, .17f, .88f, .36f),
                    floatArrayOf(.33f, .52f, .66f, .72f)
                )
                val combined = full.toMutableList()
                // If the card crop didn't yield a score, scan only its rating
                // corner with normal and contrast-normalized variants.
                val scoreRegions = listOf(
                    floatArrayOf(.12f, .195f, .235f, .235f),
                    floatArrayOf(.57f, .195f, .685f, .235f),
                    floatArrayOf(.35f, .545f, .48f, .585f)
                )
                fun scanScore(index: Int) {
                    if (index == scoreRegions.size) { onDone(combined); return }
                    val cardLeft = (regions[index][0] * w).toInt()
                    if (PickParser.parse(combined, w, h).any { it.box.left == cardLeft && it.rating != null }) {
                        scanScore(index + 1); return
                    }
                    val r = scoreRegions[index]
                    val left = (r[0] * w).toInt().coerceIn(0, w - 1)
                    val top = (r[1] * h).toInt().coerceIn(0, h - 1)
                    val right = (r[2] * w).toInt().coerceIn(left + 1, w)
                    val bottom = (r[3] * h).toInt().coerceIn(top + 1, h)
                    val crop = Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
                    val scale = 4
                    val enlarged = Bitmap.createScaledBitmap(crop, crop.width * scale, crop.height * scale, true)
                    if (crop !== enlarged) crop.recycle()
                    fun add(more: List<OcrItem>) {
                        combined.addAll(more.map { item -> OcrItem(item.text,
                            Rect(left + item.rect.left / scale, top + item.rect.top / scale,
                                left + item.rect.right / scale, top + item.rect.bottom / scale)) })
                    }
                    analyze(enlarged) { normal ->
                        add(normal)
                        val normalized = contrastNormalized(enlarged)
                        enlarged.recycle()
                        analyze(normalized) { contrast ->
                            add(contrast)
                            val readable = PickParser.parse(combined, w, h)
                                .any { it.box.left == cardLeft && it.rating != null }
                            if (readable) {
                                normalized.recycle()
                                scanScore(index + 1)
                            } else {
                                // Some designs have light numbers on a dark
                                // background; retry with the opposite polarity.
                                val inverse = invert(normalized)
                                normalized.recycle()
                                analyze(inverse) { inverseText ->
                                    add(inverseText)
                                    inverse.recycle()
                                    scanScore(index + 1)
                                }
                            }
                        }
                    }
                }
                fun scan(index: Int) {
                    if (index == regions.size) { scanScore(0); return }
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

    private fun obviousNonPick(items: List<OcrItem>): Boolean {
        val text = items.joinToString(" ") { it.text.uppercase() }
        return listOf("SKIP", "SALTAR", "OMITIR", "BONUS", "SAVE ALL", "SELL ALL",
            "SELL DUPLICATES", "GUARDAR TODO", "VENDER TODO", "MY CARDS", "MIS CARTAS",
            "NEXT PACK", "OPEN PACK", "BUY PACK").any { label ->
            Regex("(?<![A-Z])" + Regex.escape(label) + "(?![A-Z])").containsMatchIn(text)
        }
    }

    private fun invert(input: Bitmap): Bitmap {
        val width = input.width
        val height = input.height
        val pixels = IntArray(width * height)
        input.getPixels(pixels, 0, width, 0, 0, width, height)
        for (i in pixels.indices) pixels[i] = pixels[i] xor 0x00ffffff
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun contrastNormalized(input: Bitmap): Bitmap {
        val width = input.width
        val height = input.height
        val pixels = IntArray(width * height)
        input.getPixels(pixels, 0, width, 0, 0, width, height)
        val histogram = IntArray(256)
        val gray = IntArray(pixels.size)
        for (i in pixels.indices) {
            val p = pixels[i]
            val value = (77 * ((p shr 16) and 255) + 150 * ((p shr 8) and 255) + 29 * (p and 255)) shr 8
            gray[i] = value
            histogram[value]++
        }
        var weight = 0L
        var sum = 0L
        for (i in 0..255) sum += i.toLong() * histogram[i]
        var backgroundSum = 0L
        var best = -1.0
        var threshold = 128
        for (i in 0..255) {
            weight += histogram[i]
            if (weight == 0L || weight == pixels.size.toLong()) continue
            backgroundSum += i.toLong() * histogram[i]
            val mean1 = backgroundSum.toDouble() / weight
            val mean2 = (sum - backgroundSum).toDouble() / (pixels.size - weight)
            val variance = weight.toDouble() * (pixels.size - weight) * (mean1 - mean2) * (mean1 - mean2)
            if (variance > best) { best = variance; threshold = i }
        }
        for (i in pixels.indices) pixels[i] = if (gray[i] <= threshold) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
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
