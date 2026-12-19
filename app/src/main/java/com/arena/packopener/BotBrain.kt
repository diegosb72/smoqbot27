package com.arena.packopener

import android.graphics.PointF
import android.graphics.Rect
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class Hit(val rect: Rect, val label: String)

sealed class Decision {
    data class Tap(val x: Float, val y: Float, val label: String) : Decision()
    object None : Decision()
    data class Notify(val text: String) : Decision()
    data class TargetFound(val text: String) : Decision()
    data class Stop(val reason: String) : Decision()
}

/**
 * Decide qué tocar en cada instante a partir del texto reconocido en pantalla.
 *
 * Los botones se localizan POR SU TEXTO, nunca por posición fija:
 * da igual que "OK" y "GO TO CARDS" se cambien de sitio (como pasa en el popup
 * de bonus), siempre se pulsa el que dice lo que queremos.
 *
 * Orden de prioridad:
 *  1. SKIP / SALTAR        -> saltar animación (+ toque extra programado en su zona)
 *  2. Popup bonus          -> pulsar OK (nunca GO TO CARDS / MY CARDS)
 *  3. Pantalla resultados  -> acción configurable (SAVE ALL / SELL DUPLICATES / SELL ALL)
 *  4. NEXT PACK            -> siguiente sobre
 *  5. Modo continuo        -> OPEN / BUY / CONFIRM (comprar y abrir sobres)
 *  6. Ventana post-SKIP/OK -> toque de avance en la zona del SKIP (sin botones)
 */
class BotBrain(private val cfg: () -> BotConfig) {

    data class BotConfig(
        val finalAction: Int,
        val continuous: Boolean,
        val coinReserve: Long,
        val maxPacks: Int,
        val maxMinutes: Int,
        val autoPick: Boolean = false,
        val pickSafeMode: Boolean = true,
        val priorityNames: List<String> = emptyList(),
        val targetName: String = "",
        val targetRating: Int = 0
    )

    var packsDone = 0
        private set

    var coins: Long? = null
        private set

    private var lastTapAt = 0L
    private var lastProgressAt = 0L
    private var startedAt = 0L

    // toques de avance tras SKIP / OK
    private var skipTapAt = 0L
    private var okTapAt = 0L
    private var advanceTries = 0
    private var skipZone: Rect? = null

    // último toque de PICK (para no volver a tocar la misma carta)
    private var lastPickAt = 0L
    private var pickSignature: String? = null
    private var pickFrames = 0
    private var pickSelected = false
    private var targetLock: String? = null
    private var packSignature: String? = null
    private var packFrames = 0

    fun reset(now: Long) {
        packsDone = 0
        coins = null
        lastTapAt = 0L
        lastProgressAt = now
        startedAt = now
        skipTapAt = 0L
        okTapAt = 0L
        advanceTries = 0
        skipZone = null
        lastPickAt = 0L
        pickSignature = null
        pickFrames = 0
        pickSelected = false
        targetLock = null
        packSignature = null
        packFrames = 0
    }

    fun resumed(now: Long) {
        lastProgressAt = now
        pickFrames = 0
        packFrames = 0
    }

    /** Lee el contador de monedas (número grande en la parte superior de la pantalla). */
    fun feedCoins(items: List<OcrItem>, screenH: Int) {
        val rxComma = Regex("^[0-9]{1,3}(,[0-9]{3})+$")
        val rxPlain = Regex("^[0-9]{6,}$")
        val v = items.asSequence()
            .filter { it.rect.centerY() < screenH * 0.22f }
            .map { it.text.trim() }
            .filter { rxComma.matches(it) || rxPlain.matches(it) }
            .mapNotNull { it.replace(",", "").toLongOrNull() }
            .maxOrNull()
        if (v != null) coins = v
    }

    fun decide(items: List<OcrItem>, w: Int, h: Int, now: Long): Decision {
        val c = cfg()
        if (startedAt == 0L) startedAt = now

        // ---------- 0) pantalla "buscar jugador" -> PARAR sin tocar nada ----------
        if (PickParser.isSearchScreen(items)) {
            return Decision.Stop("Pantalla «buscar jugador» — parado sin seleccionar")
        }

        // A found target remains protected even if the user resumes while the
        // same screen is still visible. Only a recognizable next screen clears it.
        if (targetLock != null) {
            val next = if (targetLock == "pick")
                find(items, listOf("NEXT PACK", "MY CARDS", "MIS CARTAS"), false, w, h)
            else
                find(items, listOf("NEXT PACK", "OPEN PACK", "BUY PACK", "SKIP", "SALTAR"), false, w, h)
            if (next == null) return Decision.Notify("Jugador encontrado: selecciona o continúa manualmente")
            targetLock = null
            lastProgressAt = now
        }

        // ---------- condiciones de parada ("tú decides cuándo parar") ----------
        if (c.maxPacks > 0 && packsDone >= c.maxPacks) {
            return Decision.Stop("Máximo de sobres alcanzado ($packsDone)")
        }
        if (c.maxMinutes > 0 && now - startedAt > c.maxMinutes * 60_000L) {
            return Decision.Stop("Tiempo máximo de sesión alcanzado")
        }
        if (c.continuous && c.coinReserve > 0) {
            val co = coins
            if (co != null && co < c.coinReserve) {
                return Decision.Stop("Reserva de monedas alcanzada ($co)")
            }
        }
        if (lastProgressAt > 0 && now - lastProgressAt > 120_000) {
            return Decision.Stop("Sin actividad reconocida durante 120 s")
        }

        // anti doble toque
        if (now - lastTapAt < 700) return Decision.None

        // Explicit game controls always win over card-shaped OCR text. In
        // particular the bonus popup and a pack's 3x3 results are not picks.
        val ordinaryScreen = find(items, listOf("SKIP", "SALTAR", "OMITIR", "BONUS", "MY CARDS", "GO TO CARDS", "MIS CARTAS", "IR A CARTAS", "NEXT PACK", "SIGUIENTE", "SAVE ALL", "GUARDAR TODO", "SELL ALL", "VENDER TODO", "SELL DUPLICATES", "VENDER DUPLICADOS", "OPEN PACK", "BUY PACK", "COMPRAR", "ABRIR"), false, w, h) != null
        val cards = if (ordinaryScreen) emptyList() else PickParser.parse(items, w, h)
        if (cards.size == 3) {
            skipTapAt = 0L
            okTapAt = 0L
            if (c.targetName.isNotBlank() && c.targetRating in 40..99) {
                val target = cards.firstOrNull { PickParser.possibleTarget(it, c.targetName, c.targetRating) }
                if (target != null) {
                    targetLock = "pick"
                    return Decision.TargetFound("Posible jugador encontrado: ${c.targetName} ${c.targetRating}. Elige tú la carta.")
                }
                if (cards.any { it.name.length < 3 || it.rating == null }) {
                    pickSignature = null
                    pickFrames = 0
                    return Decision.Notify("Búsqueda activa: esperando nombres y medias de las tres cartas")
                }
            }
            if (pickSelected) {
                // Never tap again while the same selection screen remains visible.
                return Decision.None
            }
            if (!c.autoPick) return Decision.Notify("Player Pick detectado: activa AutoPick para elegir")
            val chosen = PickParser.choose(cards, c.priorityNames)
            if (chosen == null) {
                pickSignature = null
                pickFrames = 0
                return Decision.Notify("No se leen las tres medias; esperando una lectura mejor")
            }
            val signature = cards.joinToString("|") { "${it.rating}:${it.isNew}:" + if (c.targetName.isNotBlank()) it.name else "" } + ":" + cards.indexOf(chosen)
            if (signature == pickSignature) pickFrames++ else {
                pickSignature = signature
                pickFrames = 1
            }
            if (pickFrames < 3) return Decision.None
            val desc = "${chosen.name.ifEmpty { "carta" }} (${chosen.rating}" +
                (if (chosen.isNew) ", NUEVA" else "") + ")"
            if (c.pickSafeMode) return Decision.Notify("Player Pick (solo aviso): $desc")
            val (x, y) = PickParser.tapPoint(chosen)
            lastPickAt = now
            pickSelected = true
            return tap(Hit(Rect(x.toInt()-20, y.toInt()-20, x.toInt()+20, y.toInt()+20), "PICK $desc"), now)
        }
        // Let the selection animation finish before allowing another pick.
        if (!pickSelected || ordinaryScreen) {
            pickSelected = false
            pickSignature = null
            pickFrames = 0
        }

        // ---------- 1) saltar animaciones ----------
        find(items, listOf("SKIP", "SALTAR", "OMITIR"), strict = false, w, h)?.let {
            skipTapAt = now
            skipZone = it.rect
            return tap(it, now)
        }

        // ---------- 2) popup bonus -> pulsar OK (nunca GO TO CARDS / MY CARDS) ----------
        val bonusVisible = find(items, listOf("BONUS"), false, w, h) != null
        val myCardsVisible = find(
            items,
            listOf("MY CARDS", "GO TO CARDS", "MIS CARTAS", "IR A CARTAS"),
            false, w, h
        ) != null
        if (bonusVisible || myCardsVisible) {
            find(
                items,
                listOf("OK", "CONTINUE", "CONTINUAR", "ACEPTAR", "ACCEPT", "CLAIM", "RECLAMAR"),
                strict = true,
                w, h
            )?.let {
                okTapAt = now
                return tap(it, now)
            }
        }

        // ---------- 3) pantalla de resultados ----------
        val sellAll = find(items, listOf("SELL ALL", "VENDER TODO"), false, w, h)
        val sellDup = find(items, listOf("SELL DUPLICATES", "VENDER DUPLICADOS"), false, w, h)
        val saveAll = find(items, listOf("SAVE ALL", "GUARDAR TODO"), false, w, h)
        if (sellAll != null || sellDup != null || saveAll != null) {
            if (c.targetName.isNotBlank() && c.targetRating in 40..99) {
                val pack = PickParser.parsePack(items, w, h)
                if (pack.any { PickParser.possibleTarget(it, c.targetName, c.targetRating) }) {
                    targetLock = "pack"
                    return Decision.TargetFound("Posible jugador encontrado: ${c.targetName} ${c.targetRating}. Revisa el sobre tú.")
                }
                if (pack.any { it.rating == null || it.name.length < 3 }) {
                    packSignature = null
                    packFrames = 0
                    return Decision.Notify("Búsqueda activa: no se leen todas las cartas del sobre")
                }
                val signature = pack.joinToString("|") { "${it.name}:${it.rating}" }
                if (packSignature == signature) packFrames++ else { packSignature = signature; packFrames = 1 }
                if (packFrames < 3) return Decision.None
            }
            val chosen = when (c.finalAction) {
                Prefs.ACTION_SELL_ALL -> sellAll ?: saveAll ?: sellDup
                Prefs.ACTION_SELL_DUPES -> sellDup ?: saveAll ?: sellAll
                else -> saveAll ?: sellDup ?: sellAll
            }
            if (chosen != null) {
                packsDone++
                return tap(chosen, now)
            }
        }

        // ---------- 4) siguiente sobre ----------
        find(items, listOf("NEXT PACK", "SIGUIENTE", "NEXT"), false, w, h)?.let {
            return tap(it, now)
        }

        // ---------- 5) modo continuo: comprar / abrir / confirmar ----------
        if (c.continuous) {
            find(
                items,
                listOf("OPEN PACK", "BUY PACK", "OPEN", "BUY", "COMPRAR", "ABRIR", "CONFIRM", "CONFIRMAR"),
                false, w, h
            )?.let {
                return tap(it, now)
            }
        }

        // ---------- 6) respaldo: pantalla intermedia quieta tras SKIP/OK ----------
        // Un único intento, entre 3 y 8 s después del SKIP/OK, y solo cuando
        // no hay ningún botón en pantalla (en la de resultados se ven
        // SAVE ALL/SELL… y esto NUNCA se dispara).
        if ((c.targetName.isNotBlank() && c.targetRating in 40..99) || cards.size >= 2) return Decision.None
        val lastAct = maxOf(skipTapAt, okTapAt)
        if (lastAct > 0) {
            val since = now - lastAct
            if (since in 3_001..8_000 && advanceTries == 0) {
                advanceTries++
                return tap(zoneHit(w, h), now)
            }
        }

        return Decision.None
    }

    private fun tap(hit: Hit, now: Long): Decision {
        lastTapAt = now
        lastProgressAt = now
        if (hit.label != "AVANZAR") advanceTries = 0
        return Decision.Tap(hit.rect.exactCenterX(), hit.rect.exactCenterY(), hit.label)
    }

    /**
     * Zona de avance: la MISMA zona del botón SKIP (o zona inferior-centro
     * por defecto si aún no se ha visto el SKIP).
     */
    fun advanceZone(w: Int, h: Int): PointF {
        val z = skipZone
        return if (z != null) PointF(z.exactCenterX(), z.exactCenterY())
        else PointF(w * 0.5f, h * 0.76f)
    }

    private fun zoneHit(w: Int, h: Int): Hit {
        val z = advanceZone(w, h)
        val x = z.x.toInt()
        val y = z.y.toInt()
        return Hit(Rect(x - 30, y - 30, x + 30, y + 30), "AVANZAR")
    }

    /** ¿Hay un botón real en pantalla? Si es así, el toque extra se cancela. */
    fun hasBlockingLabels(items: List<OcrItem>, w: Int, h: Int): Boolean {
        if (find(items, listOf("BONUS"), false, w, h) != null) return true
        if (find(items, listOf("MY CARDS", "GO TO CARDS", "MIS CARTAS", "IR A CARTAS"), false, w, h) != null) return true
        if (find(items, listOf("OK", "CONTINUE", "CONTINUAR", "ACEPTAR", "ACCEPT", "CLAIM", "RECLAMAR"), true, w, h) != null) return true
        if (find(items, listOf("SAVE ALL", "GUARDAR TODO", "SELL ALL", "VENDER TODO", "SELL DUPLICATES", "VENDER DUPLICADOS"), false, w, h) != null) return true
        if (find(items, listOf("NEXT PACK", "SIGUIENTE"), false, w, h) != null) return true
        return false
    }

    // ------------------------------------------------------------------
    // Localización de texto: elementos individuales + bandas de línea
    // + bloques de líneas apiladas (p. ej. "SELL" sobre "DUPLICATES").
    // Devuelve el rect de la ventana mínima de palabras que contiene la etiqueta,
    // para tocar el botón correcto aunque haya varios en la misma línea.
    // ------------------------------------------------------------------

    private data class Unit(val text: String, val rect: Rect, val members: List<OcrItem>)

    private fun find(items: List<OcrItem>, labels: List<String>, strict: Boolean, w: Int, h: Int): Hit? {
        if (items.isEmpty()) return null

        // 1) elemento suelto
        for (it in items) {
            for (lb in labels) {
                matchUnit(Unit(it.text, it.rect, listOf(it)), lb, strict)?.let { return it }
            }
        }

        // 2) bandas: misma línea visual (y-centers cercanos)
        val bands = cluster(items) { a, b -> abs(a.rect.centerY() - b.rect.centerY()) < h * 0.014f }

        // 3) bloques: bandas apiladas dentro del mismo botón
        val blocks = blocksOf(bands, h)

        for (unit in blocks) {
            for (lb in labels) {
                matchUnit(unit, lb, strict)?.let { return it }
            }
        }
        return null
    }

    private fun matchUnit(unit: Unit, label: String, strict: Boolean): Hit? {
        val lb = label.uppercase()
        if (strict) {
            // coincidencia exacta (evita que "OK" aparezca dentro de otras palabras)
            for (m in unit.members) {
                if (letters(m.text) == letters(lb)) return Hit(m.rect, lb)
            }
            if (letters(unit.text) == letters(lb)) return Hit(unit.rect, lb)
            // palabra suelta dentro de un texto mayor ("GO TO CARDS OK")
            for (m in unit.members) {
                wordRange(m.text, lb)?.let { return Hit(portionRect(m.rect, it, m.text.length), lb) }
            }
            wordRange(unit.text, lb)?.let { return Hit(portionRect(unit.rect, it, unit.text.length), lb) }
            return null
        }
        val t = unit.text.trim().uppercase()
        if (t != lb && !t.contains(lb)) return null

        // ventana mínima de miembros que contiene la etiqueta
        val m = unit.members
        var best: Rect? = null
        var bestArea = Int.MAX_VALUE
        for (i in m.indices) {
            val sb = StringBuilder()
            for (j in i until m.size) {
                if (sb.isNotEmpty()) sb.append(' ')
                sb.append(m[j].text)
                if (sb.toString().contains(lb)) {
                    val r = Rect(m[i].rect)
                    for (k in i..j) r.union(m[k].rect)
                    val area = r.width() * r.height()
                    if (area < bestArea) {
                        bestArea = area
                        best = r
                    }
                    break
                }
            }
        }
        return Hit(best ?: unit.rect, lb)
    }

    private fun letters(s: String): String = s.filter { it.isLetter() }

    /** Rango de la palabra completa (palabra entera, no subcadena) dentro del texto. */
    private fun wordRange(text: String, label: String): IntRange? {
        val rx = Regex("(?<![A-Z])" + Regex.escape(label) + "(?![A-Z])")
        return rx.find(text)?.range
    }

    /** Rect aproximado de una palabra dentro de un texto mayor (posición proporcional). */
    private fun portionRect(rect: Rect, range: IntRange, len: Int): Rect {
        if (len <= 0) return rect
        val mid = (range.first + range.last) / 2f
        val frac = (mid / len).coerceIn(0.08f, 0.92f)
        val x = (rect.left + rect.width() * frac).toInt()
        return Rect(x - 12, rect.top, x + 12, rect.bottom)
    }

    private fun cluster(items: List<OcrItem>, same: (OcrItem, OcrItem) -> Boolean): List<Unit> {
        val used = BooleanArray(items.size)
        val units = ArrayList<Unit>()
        for (i in items.indices) {
            if (used[i]) continue
            val group = ArrayList<OcrItem>()
            group.add(items[i])
            used[i] = true
            for (j in i + 1 until items.size) {
                if (!used[j] && same(items[i], items[j])) {
                    group.add(items[j])
                    used[j] = true
                }
            }
            val sorted = group.sortedBy { it.rect.left }
            val text = sorted.joinToString(" ") { it.text }
            val r = Rect(sorted[0].rect)
            sorted.forEach { r.union(it.rect) }
            units.add(Unit(text, r, sorted))
        }
        return units
    }

    private fun blocksOf(bands: List<Unit>, h: Int): List<Unit> {
        val used = BooleanArray(bands.size)
        val out = ArrayList<Unit>()
        for (i in bands.indices) {
            if (used[i]) continue
            val group = ArrayList<Unit>()
            group.add(bands[i])
            used[i] = true
            for (j in bands.indices) {
                if (used[j]) continue
                val a = bands[i].rect
                val b = bands[j].rect
                val gap = if (a.bottom < b.top) b.top - a.bottom
                else if (b.bottom < a.top) a.top - b.bottom
                else 0
                val overlap = min(a.right, b.right) - max(a.left, b.left)
                val minW = min(a.width(), b.width())
                if (gap < h * 0.016f && overlap > minW * 0.35f) {
                    group.add(bands[j])
                    used[j] = true
                }
            }
            val members = group.flatMap { it.members }.sortedBy { it.rect.left }
            val text = group.sortedBy { it.rect.top }.joinToString(" ") { it.text }
            val r = Rect(group[0].rect)
            group.forEach { r.union(it.rect) }
            out.add(Unit(text, r, members))
        }
        return out
    }
}
