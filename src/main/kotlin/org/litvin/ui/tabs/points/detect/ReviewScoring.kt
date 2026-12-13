package org.litvin.ui.tabs.points.detect

import org.litvin.scoring.Ending
import org.litvin.scoring.EndingChoice
import org.litvin.ui.tabs.points.PointControlsState
import org.litvin.ui.tabs.points.ScoreRequest
import org.litvin.ui.tabs.points.ui.ScorePlayers
import javax.swing.JComponent

/**
 * What the outcome markup of a review window needs from the scoring of the Points tab (A85). A197: a release
 * interface, so that [org.litvin.ui.tabs.points.PointsScoring] does not refer to the lab markup.
 */
internal interface ReviewScoring {
    val players: ScorePlayers
    val isAdvanced: Boolean

    /** The state of the point controls for the clip with [pointId] (null: no clip). */
    fun stateOf(pointId: String?): PointControlsState

    /** Does what the same key does in the Points tab, on the clip with [pointId]. */
    fun apply(request: ScoreRequest, pointId: String)

    /** The answer to "Who serves?" for the clip with [pointId] (advanced mode). */
    fun answerServer(pointId: String, player: Int)

    /** Opens Override score for the clip with [pointId]. */
    fun overrideScore(pointId: String, parent: JComponent)

    /** The ending of the clip with [pointId] in the score, or null. */
    fun endingOf(pointId: String): Ending?

    /** The choice of an ending key for the clip with [pointId]: Z has one choice for each server (B-76). */
    fun choiceOf(choices: List<EndingChoice>, pointId: String): EndingChoice
}

/** A review part that shows the score of the Points tab, for example the outcome markup: it renders after each change. */
internal fun interface ReviewRenderer {
    fun render()
}
