package org.litvin.ui.tabs.points.detect

import org.litvin.scoring.FinalScoreV1
import java.awt.Color

/**
 * What the "Players and score" step gives (A150): the names and the colors of the players, and the final score of the
 * match (null: the user did not type one). The user says who is who on the Identify players step (the user,
 * 2026-12-11): this step does not tie player 1 to an end of the court.
 */
internal data class PlayersScore(
    val p1Name: String,
    val p2Name: String,
    val p1Color: Color,
    val p2Color: Color,
    val finalScore: FinalScoreV1? = null,
)
