package org.litvin.ui.tabs.points

import org.litvin.scoring.EndingChoice
import org.litvin.scoring.Outcome
import org.litvin.ui.commons.AppShortcuts
import org.litvin.ui.tabs.points.ui.EndingButtons

/** One key of the outcome markup: the key stroke, the name of its action, and the action. */
internal data class ScoringKey(val stroke: String, val name: String, val action: () -> Unit)

/**
 * The keys of the outcome markup (B-68, A85): Q, W, E, the ending keys of advanced mode, X, and L. The Points tab and
 * the review window bind the same keys, so that the markup has the same keys in the two places.
 */
internal object ScoringKeys {
    /**
     * The keys with their actions. [onEnding] gets the ending choices of the key: Z has two choices, one for each
     * server (B-76). Each ending key has its top-row digit, its numpad digit, and its Shift form.
     */
    fun of(
        onWinner: (Outcome) -> Unit,
        onEnding: (List<EndingChoice>) -> Unit,
        onFault: () -> Unit,
        onLet: () -> Unit,
    ): List<ScoringKey> = buildList {
        add(ScoringKey(AppShortcuts.SCORE_PLAYER_1.keyStroke, "points.scoreP1") { onWinner(Outcome.P1) })
        add(ScoringKey(AppShortcuts.SCORE_NO_POINT.keyStroke, "points.scoreNone") { onWinner(Outcome.NONE) })
        add(ScoringKey(AppShortcuts.SCORE_PLAYER_2.keyStroke, "points.scoreP2") { onWinner(Outcome.P2) })
        EndingChoice.entries.groupBy(EndingButtons::keyOf).forEach { (shortcut, choices) ->
            val name = "points.ending.${shortcut.keyStroke}"
            (listOf(shortcut.keyStroke) + AppShortcuts.alsoBound(shortcut)).forEachIndexed { index, stroke ->
                add(ScoringKey(stroke, "$name.$index") { onEnding(choices) })
            }
        }
        add(ScoringKey(AppShortcuts.SERVE_FAULT.keyStroke, "points.serveFault", onFault))
        add(ScoringKey(AppShortcuts.LET.keyStroke, "points.let", onLet))
    }
}
