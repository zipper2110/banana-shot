package org.litvin.ui.tabs.points.detect

import org.litvin.scoring.Ending
import org.litvin.scoring.EndingChoice
import org.litvin.scoring.Outcome
import org.litvin.ui.commons.AppShortcuts
import org.litvin.ui.commons.Palette
import org.litvin.ui.tabs.points.PointControlsState
import org.litvin.ui.tabs.points.PointsScoringControls
import org.litvin.ui.tabs.points.ScoreRequest
import org.litvin.ui.tabs.points.ScoringKey
import org.litvin.ui.tabs.points.ScoringKeys
import org.litvin.ui.tabs.points.ui.OutcomeButton
import org.litvin.ui.tabs.points.ui.ScorePlayers
import java.awt.BorderLayout
import java.awt.Container
import java.awt.Dimension
import javax.swing.AbstractButton
import javax.swing.BorderFactory
import javax.swing.JComponent
import javax.swing.JPanel

/**
 * The outcome markup of the review window (A85): the outcome controls of the point bar of the Points tab
 * ([PointsScoringControls] with its row of the ending buttons) for the clip that the review selects. They have the same
 * look, keys, and behavior as in the Points tab, for the scoring mode of the project:
 * - Basic mode: "Winner:" with Q, W, and E, and Override score. The review adds the X button: X marks the clip as a
 *   serve fault (a clip with no winner), and X again removes the mark ([Faults]).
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

    /** The serve fault mark of basic mode. In basic mode, a serve fault is a clip with no winner and with no ending. */
    interface Faults {
        /** True when the clip with [pointId] has the serve fault mark of basic mode. */
        fun isMarked(pointId: String): Boolean

        /** True when the clip with [pointId] can get the mark. */
        fun canMark(pointId: String): Boolean = true

        /** Sets or removes the mark. A clip with the mark has no winner. */
        fun setMarked(pointId: String, marked: Boolean)
    }

    /** The clip that the review selects, or null. */
    var pointId: String? = null
        set(value) {
            field = value
            render()
        }

    /** The serve fault mark of basic mode. Null: basic mode has no X button. */
    var faults: Faults? = null

    /** Called after a key or a button of the markup changed the clip with this id. */
    var onChanged: (String) -> Unit = {}

    val controls = PointsScoringControls(
        onPrevious = {},
        onNext = {},
        onToggleFavorite = {},
        onOutcome = { outcome -> winner(outcome) },
        onSwitchServe = {},
        onOverrideScore = { pointId?.let { scoring.overrideScore(it, panel) } },
        onEnding = { choice -> act { scoring.apply(ScoreRequest.WithEnding(choice), it) } },
        onServeAnswer = { player -> act { scoring.answerServer(it, player) } },
        onFault = { fault() },
        onLet = { act { scoring.apply(ScoreRequest.Let, it) } },
    )

    /** The X button of basic mode: it shows the same as X of advanced mode. */
    val basicFaultButton = OutcomeButton(0, AppShortcuts.SERVE_FAULT.display).apply {
        name = "review-basic-fault"
        addActionListener { fault() }
    }

    /**
     * The place of [basicFaultButton]. An [OutcomeButton] has no preferred width: the point bar of the Points tab gives
     * the widths. This place has the width of the full name with the key.
     */
    private val basicFaultSlot = object : JPanel(BorderLayout()) {
        override fun getPreferredSize() = Dimension(basicFaultButton.fullWidth() + FAULT_PAD, OutcomeButton.HEIGHT)
    }.apply {
        isOpaque = false
        add(basicFaultButton, BorderLayout.CENTER)
    }

    /** The markup row under the video: X of basic mode, the outcome controls, and the row of the ending buttons. */
    val panel: JComponent = JPanel(BorderLayout(GAP, ROW_GAP)).apply {
        name = "review-markup"
        isOpaque = true
        background = Palette.OVERLAY
        border = BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, Palette.LINE),
            BorderFactory.createEmptyBorder(10, 16, 10, 16),
        )
        add(basicFaultSlot, BorderLayout.WEST)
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
        onWinner = { winner(it) },
        onEnding = { choices -> act { scoring.apply(ScoreRequest.WithEnding(scoring.choiceOf(choices, it)), it) } },
        onFault = { fault() },
        onLet = { act { scoring.apply(ScoreRequest.Let, it) } },
    )

    /** True when the clip with [pointId] is a serve fault: the ending "serve fault", or the mark of basic mode. */
    fun isServeFault(pointId: String): Boolean =
        if (scoring.isAdvanced) scoring.endingOf(pointId) == Ending.SERVE_FAULT else faults?.isMarked(pointId) == true

    fun render() {
        val id = pointId
        val state = scoring.stateOf(id)
        controls.setPlayers(scoring.players)
        controls.render(state)
        val basic = !state.advanced && faults != null
        basicFaultSlot.isVisible = basic
        if (basic) {
            val marked = id != null && faults?.isMarked(id) == true
            basicFaultButton.setPlayer(FAULT_TEXT, Palette.LINE_6)
            basicFaultButton.toolTipText = if (marked) FAULT_UNDO_TIP else FAULT_TIP
            basicFaultButton.update(id != null && state.selected && (marked || faults?.canMark(id) == true), marked, false)
        }
        noFocus(panel)
        panel.revalidate()
        panel.repaint()
    }

    /**
     * Q, W, or E. In basic mode, a winner removes the serve fault mark first: a serve fault has no winner.
     */
    private fun winner(outcome: Outcome) = act { id ->
        val marks = faults
        if (!scoring.isAdvanced && outcome != Outcome.NONE && marks != null && marks.isMarked(id)) marks.setMarked(id, false)
        scoring.apply(ScoreRequest.Winner(outcome), id)
    }

    /** X: in advanced mode the ending "serve fault"; in basic mode the serve fault mark, or its removal. */
    private fun fault() = act { id ->
        val marks = faults
        when {
            scoring.isAdvanced -> scoring.apply(ScoreRequest.Fault, id)
            marks == null -> Unit
            marks.isMarked(id) -> marks.setMarked(id, false)
            marks.canMark(id) -> {
                marks.setMarked(id, true)
                scoring.apply(ScoreRequest.Winner(Outcome.NONE), id)
            }
        }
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
        private const val FAULT_PAD = 24
        const val FAULT_TEXT = "Serve fault"
        const val FAULT_TIP = "X — marks this point as a serve fault: a point with no winner"
        const val FAULT_UNDO_TIP = "X — removes the serve fault mark of this point"
    }
}
