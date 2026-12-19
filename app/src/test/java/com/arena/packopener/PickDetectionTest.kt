package com.arena.packopener

import android.graphics.Rect
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PickDetectionTest {
    private fun item(text: String, x: Int, y: Int) = OcrItem(text, Rect(x, y, x + 30, y + 20))
    // Approximate text bounds from screenshot-06/08 at 720x1560.
    private fun pick() = listOf(
        item("90", 105, 320), item("ST", 115, 355), item("DEMBÉLÉ", 150, 460), item("PAC SHO PAS DRI DEF PHY", 105, 490),
        item("84", 430, 320), item("CDM", 435, 355), item("LITTLE", 495, 460), item("PAC SHO PAS DRI DEF PHY", 430, 490),
        item("85", 268, 880), item("CDM", 275, 915), item("ÇALHANOĞLU", 300, 1020), item("PAC SHO PAS DRI DEF PHY", 270, 1045)
    )
    private fun config(auto: Boolean = true, safe: Boolean = false) = BotBrain.BotConfig(0, false, 0, 0, 0, auto, safe)

    @Test fun choosesHighestOfThreeAndIgnoresStats() {
        val cards = PickParser.parse(pick() + item("99 99 99 99 99 99", 100, 515), 720, 1560)
        assertEquals(listOf(90, 84, 85), cards.map { it.rating })
        assertEquals("DEMBÉLÉ", PickParser.choose(cards, emptyList())?.name)
    }
    @Test fun missingRatingDoesNotSelectPartialPick() {
        val cards = PickParser.parse(pick().filterNot { it.text == "85" }, 720, 1560)
        assertEquals(3, cards.size)
        assertNull(PickParser.choose(cards, emptyList()))
    }
    @Test fun supportsCommonOcrMistakesInScoreOnly() {
        val items = pick().map { if (it.text == "85") it.copy(text = "8S") else it }
        assertEquals(85, PickParser.parse(items, 720, 1560)[2].rating)
    }
    @Test fun bonusAndPackControlsTakePriorityOverCards() {
        val brain = BotBrain { config() }
        brain.reset(1000)
        val bonus = pick() + item("BONUS", 330, 900) + item("OK", 500, 1340)
        val action = brain.decide(bonus, 720, 1560, 2000)
        assertTrue(action is Decision.Tap && action.label == "OK")
        val brain2 = BotBrain { config() }
        brain2.reset(1000)
        val results = pick() + item("SAVE ALL", 500, 1180)
        val result = brain2.decide(results, 720, 1560, 2000)
        assertTrue(result is Decision.Tap && result.label == "SAVE ALL")
    }
    @Test fun packResultsAreNotPickEvenWhenAutoPickDisabled() {
        val brain = BotBrain { config(auto = false) }
        brain.reset(1000)
        val result = brain.decide(pick() + item("SAVE ALL", 500, 1180), 720, 1560, 2000)
        assertTrue(result is Decision.Tap && result.label == "SAVE ALL")
    }
    @Test fun noBlindRecoveryTapOnUnknownScreen() {
        val brain = BotBrain { config() }
        brain.reset(1000)
        assertTrue(brain.decide(emptyList(), 720, 1560, 22000) is Decision.None)
        assertTrue(brain.decide(emptyList(), 720, 1560, 122000) is Decision.Stop)
    }
    @Test fun requiresStableReadAndNeverRepeatedlyTapsSamePick() {
        val brain = BotBrain { config() }
        brain.reset(1000)
        assertTrue(brain.decide(pick(), 720, 1560, 2000) is Decision.None)
        assertTrue(brain.decide(pick(), 720, 1560, 3000) is Decision.None)
        assertTrue(brain.decide(pick(), 720, 1560, 4000) is Decision.Tap)
        assertTrue(brain.decide(pick(), 720, 1560, 9000) is Decision.None)
        assertTrue(brain.decide(pick(), 720, 1560, 125000) is Decision.Stop)
    }
    @Test fun modeSafeNotifiesWithoutSelecting() {
        val brain = BotBrain { config(safe = true) }
        brain.reset(1000)
        assertTrue(brain.decide(pick(), 720, 1560, 2000) is Decision.None)
        assertTrue(brain.decide(pick(), 720, 1560, 3000) is Decision.None)
        assertTrue(brain.decide(pick(), 720, 1560, 4000) is Decision.Notify)
    }

    @Test fun targetPausesBeforeChoosingAndRemainsLockedOnResume() {
        val brain = BotBrain { config().copy(targetName = "Dembele", targetRating = 90) }
        brain.reset(1000)
        assertTrue(brain.decide(pick(), 720, 1560, 2000) is Decision.TargetFound)
        brain.resumed(9000)
        assertTrue(brain.decide(pick(), 720, 1560, 9000) is Decision.Notify)
        assertTrue(brain.decide(emptyList(), 720, 1560, 10000) is Decision.Notify)
    }
    @Test fun targetWithUnknownRatingStillPauses() {
        val brain = BotBrain { config().copy(targetName = "Dembele", targetRating = 90) }
        brain.reset(1000)
        assertTrue(brain.decide(pick().filterNot { it.text == "90" }, 720, 1560, 2000) is Decision.TargetFound)
    }
    @Test fun unknownNamePreventsSelectionWhenSearching() {
        val brain = BotBrain { config().copy(targetName = "Ronaldo", targetRating = 94) }
        brain.reset(1000)
        val cards = pick().filterNot { it.text == "LITTLE" }
        repeat(4) { assertTrue(brain.decide(cards, 720, 1560, 2000L + it * 1000) is Decision.Notify) }
    }
    @Test fun conflictingScoresAreNotChosen() {
        val items = pick() + item("91", 105, 321)
        val cards = PickParser.parse(items, 720, 1560)
        assertNull(cards[0].rating)
        assertNull(PickParser.choose(cards, emptyList()))
    }
    private fun pack(): List<OcrItem> {
        val xs = listOf(55, 280, 510)
        val ys = listOf(350, 620, 895)
        return ys.flatMapIndexed { row, y -> xs.flatMapIndexed { col, x ->
            val n = row * 3 + col
            listOf(item(if (n == 0) "94" else "75", x, y),
                item(if (n == 0) "RONALDO" else "PLAYERNAME", x + 20, y + 130))
        } } + item("SAVE ALL", 500, 1180)
    }
    @Test fun targetInPackPausesBeforeSaveOrSell() {
        val brain = BotBrain { config().copy(targetName = "Ronaldo", targetRating = 94) }
        brain.reset(1000)
        assertTrue(brain.decide(pack(), 720, 1560, 2000) is Decision.TargetFound)
        brain.resumed(3000)
        assertTrue(brain.decide(pack(), 720, 1560, 3000) is Decision.Notify)
    }
    @Test fun incompletePackDoesNotSellWhileSearching() {
        val brain = BotBrain { config().copy(targetName = "Ronaldo", targetRating = 94) }
        brain.reset(1000)
        val unread = pack().filterNot { it.text == "RONALDO" }
        assertTrue(brain.decide(unread, 720, 1560, 2000) is Decision.Notify)
    }
    @Test fun fullPackWithNoTargetWaitsForStableReadsBeforeSaving() {
        val brain = BotBrain { config().copy(targetName = "Messi", targetRating = 99) }
        brain.reset(1000)
        assertTrue(brain.decide(pack(), 720, 1560, 2000) is Decision.None)
        assertTrue(brain.decide(pack(), 720, 1560, 3000) is Decision.None)
        assertTrue(brain.decide(pack(), 720, 1560, 4000) is Decision.Tap)
    }
}
