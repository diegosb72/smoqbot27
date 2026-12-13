package com.arena.packopener

import android.graphics.Rect
import android.util.Log

/**
 * Parser de la pantalla "elige 1 de 3 cartas" (triángulo: 2 arriba + 1 abajo),
 * calibrado con capturas reales del juego (720x1560), con zonas AMPLIADAS para
 * que las cartas con diseño especial (héroes, iconos, especiales — p.ej.
 * GUARÍN) también se lean aunque el número o el nombre cambien de sitio.
 *
 * Robustez anti-fallos (v2.2):
 *  - La valoración se busca con regex dentro de CUALQUIER texto de la zona:
 *    bloques fusionados tipo "GUARÍN 89" o "89 ST" también valen.
 *  - Si la zona base falla, se reintenta con una zona agrandada.
 *  - Devuelve 0..3 cartas: hacen falta 2+ para considerar pick (la pantalla de
 *    resultado con 1 sola carta nunca cuenta).
 */
object PickParser {

    private const val TAG = "PickParser"

    data class ScoredCard(
        val name: String,
        val rating: Int,
        val isNew: Boolean,
        val box: Rect
    )

    private val statWords = setOf(
        "PAC", "SHO", "PAS", "DRI", "DEF", "PHY",
        "DIV", "HAN", "KIC", "REF", "SPE", "POS"
    )

    private val noiseWords = setOf(
        "NEW", "NUEVA", "NUEVO", "SELECT", "SELECCIONAR", "ELEGIR",
        "ST", "LW", "RW", "CF", "CAM", "CM", "CDM", "LM", "RM",
        "CB", "LB", "RB", "LWB", "RWB", "GK", "POR",
        "HERO", "HEROE", "ICON", "ICONO", "LEGEND", "LEYENDA",
        "TOTY", "TOTS", "SPECIAL", "ESPECIAL", "PLAYER", "PICK",
        "ELIGE", "CHOOSE", "CARTA", "CARD"
    )

    fun parse(items: List<OcrItem>, w: Int, h: Int): List<ScoredCard> {
        if (items.isEmpty()) return emptyList()

        // Zonas base (calibradas) y zonas ampliadas de reintento. El corte
        // vertical sigue en 0.50 para no mezclar las dos cartas de arriba.
        val base = listOf(
            floatArrayOf(0.05f, 0.11f, 0.50f, 0.44f),   // arriba-izq
            floatArrayOf(0.50f, 0.11f, 0.95f, 0.44f),   // arriba-der
            floatArrayOf(0.18f, 0.44f, 0.82f, 0.80f)    // abajo-centro
        )
        val wide = listOf(
            floatArrayOf(0.02f, 0.05f, 0.50f, 0.44f),
            floatArrayOf(0.50f, 0.05f, 0.98f, 0.44f),
            floatArrayOf(0.12f, 0.44f, 0.88f, 0.86f)
        )

        return base.indices.mapNotNull { i ->
            val b = base[i]
            cardFromRoi(items, b[0] * w, b[1] * h, b[2] * w, b[3] * h)
                ?: wide[i].let { f ->
                    cardFromRoi(items, f[0] * w, f[1] * h, f[2] * w, f[3] * h)
                }
        }
    }

    private fun cardFromRoi(
        items: List<OcrItem>,
        x1: Float, y1: Float, x2: Float, y2: Float
    ): ScoredCard? {
        val zone = items.filter {
            val c = it.rect.exactCenterX()
            val cy = it.rect.exactCenterY()
            c in x1..x2 && cy in y1..y2
        }
        if (zone.isEmpty()) return null

        // Valoración: números sueltos en cualquier texto de la zona (bloques
        // fusionados tipo "GUARÍN 89" o "89 ST" cuentan). Se toma el que esté
        // MÁS ARRIBA en la carta (el número grande), siempre que valga 20..99.
        val ratingItem = zone
            .flatMap { z ->
                Regex("""\d{1,3}""").findAll(z.text)
                    .map { m -> m.value.toInt() to z.rect.top }
                    .toList()
            }
            .filter { (v, _) -> v in 20..99 }
            .minByOrNull { (_, top) -> top }
            ?.first ?: return null   // sin valoración no es una carta

        val isNew = zone.any {
            val t = it.text.uppercase()
            t.contains("NEW") || t.contains("NUEVA")
        }

        // Nombre: el texto largo de la zona, limpiado de números y ruido.
        val name = zone.map { cleanName(it.text) }
            .filter { it.length >= 3 }
            .maxByOrNull { it.length }
            ?.take(28) ?: ""

        val box = Rect(
            zone.minOf { it.rect.left },
            zone.minOf { it.rect.top },
            zone.maxOf { it.rect.right },
            zone.maxOf { it.rect.bottom }
        )
        val card = ScoredCard(name, ratingItem, isNew, box)
        Log.d(TAG, "card: $card")
        return card
    }

    private fun cleanName(raw: String): String {
        var t = raw.uppercase()
            .replace(Regex("""\d+"""), " ")
            .replace(Regex("""[^\p{L} ]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        t = t.split(" ").filter { w -> w !in noiseWords && w !in statWords }.joinToString(" ")
        return t.trim()
    }

    /**
     * Punto seguro de toque de una carta: centro horizontal, 35% del alto de la
     * carta (zona del nombre, por encima de estadísticas y de cualquier botón).
     */
    fun tapPoint(card: ScoredCard): Pair<Float, Float> {
        val cx = card.box.exactCenterX()
        val cy = card.box.top + card.box.height() * 0.35f
        return cx to cy
    }

    /** Buscar jugador (Subir captura / Quitar): NO tocar nada, avisar al usuario. */
    fun isSearchScreen(items: List<OcrItem>): Boolean {
        val all = items.joinToString(" ") { it.text.uppercase() }
        return all.contains("BUSCAR") || all.contains("SEARCH") ||
            all.contains("SUBIR") || all.contains("QUITAR")
    }

    /**
     * Criterio: 1) lista de prioridad del usuario; 2) NUEVA; 3) mayor valoración.
     */
    fun choose(cards: List<ScoredCard>, priorityNames: List<String>): ScoredCard? {
        if (cards.isEmpty()) return null

        val prioNorm = priorityNames.map { normalize(it) }.filter { it.length >= 3 }
        if (prioNorm.isNotEmpty()) {
            val byPriority = cards.filter { c ->
                val n = normalize(c.name)
                n.isNotEmpty() && prioNorm.any { p ->
                    n.contains(p) || p.contains(n)
                }
            }
            if (byPriority.isNotEmpty()) {
                return byPriority.maxBy { it.rating }
            }
        }

        val news = cards.filter { it.isNew }
        if (news.isNotEmpty()) return news.maxBy { it.rating }

        return cards.maxBy { it.rating }
    }

    private fun normalize(s: String): String {
        val base = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
        val stripped = Regex("""\p{InCombiningDiacriticalMarks}+""").replace(base, "")
        return stripped
            .replace("ı", "i").replace("ß", "ss")
            .replace(Regex("""[^a-z ]"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }
}
