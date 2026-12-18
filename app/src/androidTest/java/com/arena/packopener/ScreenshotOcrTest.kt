package com.arena.packopener

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Real screenshots, processed through the same ML Kit pipeline as the service.
 * Status and currency are masked in test fixtures; card geometry is unchanged. */
@RunWith(AndroidJUnit4::class)
class ScreenshotOcrTest {
    private fun read(name: String, invertScores: Boolean = false): Pair<List<OcrItem>, Pair<Int, Int>> {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val decoded = assets.open(name).use { BitmapFactory.decodeStream(it) }
        val original = if (!invertScores) decoded else decoded.copy(Bitmap.Config.ARGB_8888, true).also { copy ->
            decoded.recycle()
            // Simulate a light-on-dark score without changing the card layout.
            val regions = listOf(floatArrayOf(.12f,.195f,.235f,.235f), floatArrayOf(.57f,.195f,.685f,.235f), floatArrayOf(.35f,.545f,.48f,.585f))
            for (r in regions) {
                val left = (r[0]*copy.width).toInt(); val top = (r[1]*copy.height).toInt()
                val right = (r[2]*copy.width).toInt(); val bottom = (r[3]*copy.height).toInt()
                for (y in top until bottom) for (x in left until right) copy.setPixel(x, y, copy.getPixel(x, y) xor 0x00ffffff)
            }
        }
        val width = 1080
        val height = (width.toFloat() * original.height / original.width).toInt()
        val image = Bitmap.createScaledBitmap(original, width, height, true)
        if (image !== original) original.recycle()
        val latch = CountDownLatch(1)
        var result: List<OcrItem>? = null
        OcrAnalyzer.analyzeForGame(image) { result = it; latch.countDown() }
        check(latch.await(60, TimeUnit.SECONDS)) { "OCR timeout for $name" }
        image.recycle()
        return (result ?: emptyList()) to (width to height)
    }

    private fun brain() = BotBrain { BotBrain.BotConfig(0, false, 0, 0, 0, true, false) }.apply { reset(1000) }

    @Test fun realScreenshots() {
        val errors = mutableListOf<String>()
        val samples = listOf(
            Triple("pick_baines.jpg", listOf(83, 85, 87), "BAINES"),
            Triple("pick_papin.jpg", listOf(85, 83, 89), "PAPIN"),
            Triple("pick_bremer.jpg", listOf(86, 85, 85), "BREMER"),
            Triple("pick_pato.jpg", listOf(85, 86, 83), "JURASEK"),
            Triple("pick_torres.jpg", listOf(89, 85, 85), "TORRES")
        )
        for ((file, expected, _) in samples) {
            val (items, size) = read(file)
            val cards = PickParser.parse(items, size.first, size.second)
            val scores = cards.map { it.rating }
            if (scores != expected) errors.add("$file: expected $expected, actual $scores; cards=$cards; OCR=" + items.joinToString { "${it.text}@${it.rect}" })
            val bot = brain()
            bot.decide(items, size.first, size.second, 2000)
            bot.decide(items, size.first, size.second, 3000)
            val d = bot.decide(items, size.first, size.second, 4000)
            if (d !is Decision.Tap || !d.label.startsWith("PICK")) errors.add("$file: no pick tap: $d")
            else {
                val highestIndex = expected.indexOf(expected.maxOrNull())
                if (!cards[highestIndex].box.contains(d.x.toInt(), d.y.toInt())) errors.add("$file: tapped the wrong card: $d")
            }
            if (file == "pick_bremer.jpg") {
                val search = BotBrain { BotBrain.BotConfig(0, false, 0, 0, 0, true, false, targetName = "Bremer", targetRating = 86) }.apply { reset(1000) }
                val found = search.decide(items, size.first, size.second, 2000)
                if (found !is Decision.TargetFound) errors.add("$file: expected Bremer search alert, got $found; cards=$cards")
            }
        }
        run {
            val (items, size) = read("pick_papin.jpg", invertScores = true)
            val scores = PickParser.parse(items, size.first, size.second).map { it.rating }
            if (scores != listOf(85, 83, 89)) errors.add("Simulated inverted score contrast: expected [85, 83, 89], got $scores")
        }
        for ((file, action) in listOf("pack_actions.jpg" to "SAVE ALL", "pack_skip.jpg" to "SKIP", "pack_next.jpg" to "NEXT PACK", "pick_next.jpg" to "NEXT PACK")) {
            val (items, size) = read(file)
            val d = brain().decide(items, size.first, size.second, 2000)
            if (d !is Decision.Tap || d.label != action) errors.add("$file: expected $action, actual $d; OCR=" + items.joinToString { "${it.text}@${it.rect}" })
            if (file == "pack_actions.jpg") {
                val pack = PickParser.parsePack(items, size.first, size.second)
                val scores = pack.map { it.rating }
                val expected = listOf(85, 77, 75, 72, 71, 68, 67, 66, 65)
                if (scores != expected) errors.add("$file: pack scores expected $expected, got $scores; cards=$pack")
                val search = BotBrain { BotBrain.BotConfig(0, false, 0, 0, 0, true, false, targetName = "Martinez", targetRating = 85) }.apply { reset(1000) }
                val found = search.decide(items, size.first, size.second, 2000)
                if (found !is Decision.TargetFound) errors.add("$file: expected Martinez search alert, got $found; cards=$pack")
            }
        }
        assertTrue(errors.joinToString("\n"), errors.isEmpty())
    }
}
