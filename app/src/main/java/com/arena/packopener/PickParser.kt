package com.arena.packopener

import android.graphics.Rect
import java.text.Normalizer

/** Analysis of the three-card triangle. Coordinates are relative to the full capture. */
object PickParser {
    data class ScoredCard(val name: String, val rating: Int?, val isNew: Boolean, val box: Rect)

    private val positions = setOf("ST", "LW", "RW", "CF", "CAM", "CM", "CDM", "LM", "RM", "CB", "LB", "RB", "LWB", "RWB", "GK", "POR")
    private val stats = setOf("PAC", "SHO", "PAS", "DRI", "DEF", "PHY", "DIV", "HAN", "KIC", "REF", "SPE", "POS")
    private val noise = positions + stats + setOf("NEW", "NUEVA", "NUEVO", "SELECT", "SELECCIONAR", "ELEGIR", "HERO", "HEROE", "ICON", "ICONO", "LEGEND", "LEYENDA", "TOTY", "TOTS", "SPECIAL", "ESPECIAL", "PLAYER", "PICK", "ELIGE", "CHOOSE", "CARTA", "CARD")

    private data class Region(val left: Float, val top: Float, val right: Float, val bottom: Float,
                              val ratingLeft: Float, val ratingRight: Float, val ratingBottom: Float)
    // Screen geometry measured from the in-game triangle, not the 3x3 pack results.
    private val regions = listOf(
        Region(.10f, .17f, .43f, .36f, .11f, .24f, .255f),
        Region(.55f, .17f, .88f, .36f, .56f, .69f, .255f),
        Region(.33f, .52f, .66f, .72f, .34f, .48f, .61f)
    )

    fun parse(items: List<OcrItem>, w: Int, h: Int): List<ScoredCard> = regions.mapNotNull { r ->
        val zone = items.filter { item ->
            val x = item.rect.exactCenterX() / w
            val y = item.rect.exactCenterY() / h
            x in r.left..r.right && y in r.top..r.bottom
        }
        val ratings = zone.filter { item ->
            val x = item.rect.exactCenterX() / w
            val y = item.rect.exactCenterY() / h
            x in r.ratingLeft..r.ratingRight && y <= r.ratingBottom
        }.mapNotNull { item -> rating(item.text)?.let { item to it } }
        val score = ratings.map { it.second }.distinct().singleOrNull()
        // Player names sit on the strip just above the statistics, not in
        // the statistics row (ML Kit can join PAC/SHO into a fake name).
        val nameTop = if (r.top < .3f) .275f else .62f
        val nameBottom = if (r.top < .3f) .315f else .67f
        val names = zone.filter { it.rect.exactCenterY() / h in nameTop..nameBottom }
            .map { cleanName(it.text) }.filter { it.length >= 3 }
        val name = names.maxByOrNull { it.length }?.take(28) ?: ""
        val hasPosition = zone.any { item -> item.text.uppercase().split(Regex("[^A-Z]+" )).any { it in positions } }
        val hasStats = zone.any { item -> item.text.uppercase().split(Regex("[^A-Z]+" )).any { it in stats } }
        // A bare number is not a card. In particular pack animations have stats
        // and overlays too; the caller requires evidence in all three regions.
        if ((score == null && name.isEmpty()) || (!hasPosition && !hasStats && name.isEmpty())) return@mapNotNull null
        ScoredCard(name, score, zone.any { it.text.uppercase().split(Regex("[^A-Z]+" )).any { word -> word in setOf("NEW", "NUEVA", "NUEVO") } },
            Rect((r.left*w).toInt(), (r.top*h).toInt(), (r.right*w).toInt(), (r.bottom*h).toInt()))
    }

    /** Nine small cards in the pack-results grid. Missing OCR stays unknown. */
    fun parsePack(items: List<OcrItem>, w: Int, h: Int): List<ScoredCard> {
        val columns = listOf(.055f to .31f, .37f to .63f, .69f to .95f)
        val rows = listOf(.21f to .34f, .385f to .515f, .56f to .69f)
        return rows.flatMap { (top, bottom) -> columns.map { (left, right) ->
            val zone = items.filter { it.rect.exactCenterX() / w in left..right && it.rect.exactCenterY() / h in top..bottom }
            val scores = zone.filter { it.rect.exactCenterX() / w < left + .11f && it.rect.exactCenterY() / h < top + .05f }
                .mapNotNull { rating(it.text) }.distinct()
            // Names are on the bottom strip, not the position or NEW badge.
            val name = zone.filter { it.rect.exactCenterY() / h > bottom - .045f }
                .map { cleanName(it.text) }.filter { it.length >= 3 }.maxByOrNull { it.length } ?: ""
            ScoredCard(name, scores.singleOrNull(), false,
                Rect((left*w).toInt(), (top*h).toInt(), (right*w).toInt(), (bottom*h).toInt()))
        } }
    }

    /** A possible match should pause, including an unread media, rather than risk choosing it. */
    fun possibleTarget(card: ScoredCard, name: String, rating: Int): Boolean {
        if (card.rating != null && card.rating != rating) return false
        val candidate = normalize(card.name)
        val target = normalize(name)
        if (candidate.length < 3 || target.length < 3) return false
        return (" $candidate ").contains(" $target ") ||
            (candidate.length >= 5 && target.length >= 5 && editDistanceAtMostOne(candidate, target))
    }

    private fun editDistanceAtMostOne(a: String, b: String): Boolean {
        if (kotlin.math.abs(a.length - b.length) > 1) return false
        var i = 0; var j = 0; var differences = 0
        while (i < a.length && j < b.length) {
            if (a[i] == b[j]) { i++; j++ } else {
                if (++differences > 1) return false
                if (a.length >= b.length) i++
                if (b.length >= a.length) j++
            }
        }
        return differences + (a.length - i) + (b.length - j) <= 1
    }

    private fun rating(text: String): Int? {
        // Only an isolated 2-character score (optionally followed by a position).
        // Never extract numbers from long counters, player stats, or names.
        val match = Regex("^\\s*([0-9OISB]{2})(?:\\s+(?:ST|LW|RW|CF|CAM|CM|CDM|LM|RM|CB|LB|RB|GK|POR))?\\s*$").matchEntire(text.uppercase()) ?: return null
        return match.groupValues[1].map { when (it) { 'O' -> '0'; 'I' -> '1'; 'S' -> '5'; 'B' -> '8'; else -> it } }.joinToString("").toIntOrNull()?.takeIf { it in 40..99 }
    }

    private fun cleanName(raw: String): String = raw.uppercase()
        .replace(Regex("[^\\p{L} ]"), " ")
        .split(Regex("\\s+"))
        .filter { it.length >= 2 && it !in noise }
        .joinToString(" ").trim()

    fun tapPoint(card: ScoredCard): Pair<Float, Float> = card.box.exactCenterX() to card.box.exactCenterY()

    fun isSearchScreen(items: List<OcrItem>): Boolean {
        val all = items.joinToString(" ") { it.text.uppercase() }
        return all.contains("BUSCAR") || all.contains("SEARCH") || all.contains("SUBIR") || all.contains("QUITAR")
    }

    /** Do not choose from a partial read: the unread card could be the best one. */
    fun choose(cards: List<ScoredCard>, priorityNames: List<String>): ScoredCard? {
        if (cards.size != 3 || cards.any { it.rating == null }) return null
        val priorities = priorityNames.map { normalize(it) }.filter { it.length >= 3 }
        val priorityCards = cards.filter { c ->
            val name = normalize(c.name)
            name.length >= 3 && priorities.any { p -> name.contains(p) || p.contains(name) }
        }
        val candidates = priorityCards.ifEmpty { cards.filter { it.isNew }.ifEmpty { cards } }
        return candidates.maxByOrNull { it.rating!! }
    }

    private fun normalize(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
        .replace("ı", "i").replace("ß", "ss")
        .replace(Regex("[^a-z ]"), "").replace(Regex("\\s+"), " ").trim()
}
