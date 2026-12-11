package org.litvin.ui.tabs.points.detect

import org.litvin.points.AutoKind
import org.litvin.points.PointV1
import org.litvin.scoring.Ending
import org.litvin.scoring.EndingChoice
import org.litvin.scoring.Outcome
import org.litvin.ui.commons.Palette
import org.litvin.ui.tabs.points.PointControlsState
import org.litvin.ui.tabs.points.PointsScoringControls
import org.litvin.ui.tabs.points.ScoreRequest
import org.litvin.ui.tabs.points.ScoringKey
import org.litvin.ui.tabs.points.ScoringKeys
import org.litvin.ui.tabs.points.ui.ScorePlayers
import java.awt.BorderLayout
import java.awt.Container
import javax.swing.AbstractButton
import javax.swing.BorderFactory
import javax.swing.JComponent
import javax.swing.JPanel

/**
 * The outcome markup of the review window (A85): the outcome controls of the point bar of the Points tab
 * ([PointsScoringControls] with its row of the ending buttons) for the clip that the review selects. They have the same
 * look, keys, and behavior as in the Points tab, for the scoring mode of the project:
 * - Basic mode: "Winner:" with Q, W, and E, and Override score. A serve fault is a clip with no winner (the user's
 *   rule, A84): the user marks it with W. The review does not change the mark of the detection (AutoMarkV1).
 * - Advanced mode: X, L, W, the ending buttons, and Override score. X gives the ending "serve fault" (on a 2nd serve,
 *   the double fault), and W removes it, as in the Points tab.
 *
 * The review window has no pending point, so the Points tab selection and the pending point do not change. The review
 * window binds [keys]; it has its own keys for the server and for the move between points.
 */
internal class ReviewMarkup(private val scoring: Scoring) {
    /** What the markup needs from the scoring of the Points tab. */
    interface Scoring {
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

    /** The clip that the review selects, or null. */
    var pointId: String? = null
        set(value) {
            field = value
            render()
        }

    /** Called after a key or a button of the markup changed the clip with this id. */
    var onChanged: (String) -> Unit = {}

    /**
     * The serve button (the Points tab part, with the same look and the S chip): the review window gives the action, so
     * that the button, S and "Switch server" make the same hand mark.
     */
    var onSwitchServer: () -> Unit = {}

    val controls = PointsScoringControls(
        onPrevious = {},
        onNext = {},
        onToggleFavorite = {},
        onOutcome = { outcome -> act { scoring.apply(ScoreRequest.Winner(outcome), it) } },
        onSwitchServe = { onSwitchServer() },
        onOverrideScore = { pointId?.let { scoring.overrideScore(it, panel) } },
        onEnding = { choice -> advanced { scoring.apply(ScoreRequest.WithEnding(choice), it) } },
        onServeAnswer = { player -> advanced { scoring.answerServer(it, player) } },
        onFault = { advanced { scoring.apply(ScoreRequest.Fault, it) } },
        onLet = { advanced { scoring.apply(ScoreRequest.Let, it) } },
    )

    /**
     * The markup row under the video: the serve button on the left (as in the point bar of the Points tab), the outcome
     * controls, and the row of the ending buttons in advanced mode.
     */
    val panel: JComponent = JPanel(BorderLayout(GAP, ROW_GAP)).apply {
        name = "review-markup"
        isOpaque = true
        background = Palette.OVERLAY
        border = BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, Palette.LINE),
            BorderFactory.createEmptyBorder(10, 16, 10, 16),
        )
        add(controls.serveButton, BorderLayout.WEST)
        add(controls, BorderLayout.CENTER)
        add(controls.endingsRow, BorderLayout.SOUTH)
    }

    init {
        // Space and Enter are keys of the review window: a button of the markup never takes the focus.
        noFocus(panel)
        render()
    }

    /** Q, W, E, the ending keys, X, and L, with the actions of the markup. */
    fun keys(): List<ScoringKey> = ScoringKeys.of(
        onWinner = { outcome -> act { scoring.apply(ScoreRequest.Winner(outcome), it) } },
        onEnding = { choices -> advanced { scoring.apply(ScoreRequest.WithEnding(scoring.choiceOf(choices, it)), it) } },
        onFault = { advanced { scoring.apply(ScoreRequest.Fault, it) } },
        onLet = { advanced { scoring.apply(ScoreRequest.Let, it) } },
    )

    /**
     * True when [point] is a serve fault (manager decision, A85): a fault clip of the detection (the kind FAULT), and in
     * advanced mode also a clip with the ending "serve fault".
     */
    fun isServeFault(point: PointV1): Boolean =
        point.auto?.kind == AutoKind.FAULT || (scoring.isAdvanced && scoring.endingOf(point.id) == Ending.SERVE_FAULT)

    fun render() {
        val id = pointId
        val state = scoring.stateOf(id)
        controls.setPlayers(scoring.players)
        controls.render(state)
        noFocus(panel)
        panel.revalidate()
        panel.repaint()
    }

    /** X, L, and the ending keys work only in advanced mode, as in the Points tab. In basic mode they do nothing. */
    private fun advanced(action: (String) -> Unit) {
        if (scoring.isAdvanced) act(action)
    }

    private fun act(action: (String) -> Unit) {
        val id = pointId ?: return
        action(id)
        onChanged(id)
        render()
    }

    private fun noFocus(container: Container) {
        container.components.forEach { child ->
            if (child is AbstractButton) child.isFocusable = false
            if (child is Container) noFocus(child)
        }
    }

    companion object {
        private const val GAP = 8
        private const val ROW_GAP = 8
    }
}
