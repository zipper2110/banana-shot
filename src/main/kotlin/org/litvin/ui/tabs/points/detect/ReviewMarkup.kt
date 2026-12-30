package org.litvin.ui.tabs.points.detect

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
 *
 * A197 item 17: the release review (RoughReview) uses it too. This release copy has only the control row: no lab
 * behavior (no serve fault rule of the detection, no detected servers). The lab copy on auto-detect also has
 * isServeFault; a back-merge keeps the lab copy.
 */
internal class ReviewMarkup(private val scoring: ReviewScoring) : ReviewRenderer {
    /** The clip that the review selects, or null. */
    var pointId: String? = null
        set(value) {
            field = value
            render()
        }

    /**
     * The user (2026-12-27): while the review selects a row to check, [pointId] is null, so no key or button changes
     * another clip. When that row can become a point (a possible point, a removed point), [pickable] is true: no outcome
     * shows as picked, and a winner, an ending, X or L goes to [onPick]. The review makes the row a point and runs the
     * action on it. The serve button and Override score are not active until the row is a point. With no [pointId] and
     * not [pickable] (for example a long gap), all of the markup is not active.
     */
    var pickable: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            render()
        }

    /** Makes the selected row a point and runs the action on the id of that point ([pickable]). */
    var onPick: (action: (String) -> Unit) -> Unit = {}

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

    /** Step 5: the ending of the point [pointId] in the score, or null (no ending, or no advanced scoring). */
    fun endingOf(pointId: String): org.litvin.scoring.Ending? = if (scoring.isAdvanced) scoring.endingOf(pointId) else null

    override fun render() {
        val id = pointId
        val picking = id == null && pickable
        // A row that can become a point: an outcome can be picked, but none shows as picked
        val state = if (picking) scoring.stateOf(null).copy(index = 0, total = 1, canScore = true) else scoring.stateOf(id)
        controls.setPlayers(scoring.players)
        controls.render(state)
        if (id == null) {
            controls.serveButton.isEnabled = false
            controls.overrideButton.isEnabled = false
            if (!picking) {
                controls.faultButton.isEnabled = false
                controls.letButton.isEnabled = false
            }
        }
        noFocus(panel)
        panel.revalidate()
        panel.repaint()
    }

    /** X, L, and the ending keys work only in advanced mode, as in the Points tab. In basic mode they do nothing. */
    /**
     * The user (2026-12-30): a button of the review (for example "Set Oksana at point 14" of a game to check) gives the
     * point [pointId] the winner [outcome], as Q or E on that point.
     */
    fun setWinner(pointId: String, outcome: Outcome) {
        scoring.apply(ScoreRequest.Winner(outcome), pointId)
        onChanged(pointId)
        render()
    }

    private fun advanced(action: (String) -> Unit) {
        if (scoring.isAdvanced) act(action)
    }

    private fun act(action: (String) -> Unit) {
        val id = pointId
        if (id == null) {
            if (pickable) onPick(action)
            render()
            return
        }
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
