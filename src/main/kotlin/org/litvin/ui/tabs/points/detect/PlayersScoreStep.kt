package org.litvin.ui.tabs.points.detect

import org.kordamp.ikonli.material2.Material2AL
import org.kordamp.ikonli.material2.Material2MZ
import org.litvin.ScoreboardComponent
import org.litvin.autodetect.DetectLab
import org.litvin.autodetect.ShirtColorCheck
import org.litvin.autodetect.ShirtColorSource
import org.litvin.i18n.tr
import org.litvin.scoring.FinalScoreRules
import org.litvin.scoring.FinalScoreV1
import org.litvin.scoring.MatchRulesV1
import org.litvin.scoring.SetResultV1
import org.litvin.ui.commons.ColorPickerDialog
import org.litvin.ui.commons.DialogGroup
import org.litvin.ui.commons.DialogKit
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.Stack
import org.litvin.ui.commons.SwatchButton
import org.litvin.ui.commons.TextRun
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import org.litvin.ui.tabs.points.ui.MaxLengthFilter
import org.litvin.ui.tabs.points.ui.ScoreSettingsDialog
import org.litvin.ui.tabs.points.ui.ScorePlayers
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Dimension
import java.awt.EventQueue
import java.awt.FlowLayout
import java.io.File
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JTextField
import javax.swing.SwingConstants
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener
import javax.swing.text.AbstractDocument
import javax.swing.text.AttributeSet
import javax.swing.text.DocumentFilter
import kotlin.concurrent.thread

// Moved from DetectWizard.kt when the old lab wizard window was deleted (auto-detect, 2026-12-30).
/**
 * A150 (S3): the page of step 3, the players and the final score. [check] gives an error text, or null when the page
 * can go on. [save] writes the names, the colors and the final score into the project.
 */
internal interface PlayersScorePage {
    val component: JComponent
    fun check(): String?
    fun save()
}

/**
 * What the players and score page gets: the project, its video, the match range of step 2, and the players. A150: also
 * the [host] (the rules, the values of the project and their save) and the [lab] (the shirt color check).
 */
internal data class PlayersScoreContext(
    val projectDir: File,
    val video: File?,
    val rangeMs: LongRange?,
    val players: ScorePlayers,
    val host: DetectHost,
    val lab: org.litvin.autodetect.DetectLab?,
)

/**
 * The texts of the "Players and score" step (A150). Casual and simple words, as in the site copy. The user
 * (2026-12-11): all texts of the step are in the catalogs ("detect.players.*", "detect.score.*").
 */
internal object PlayersScoreTexts {
    val PLAYERS get() = tr("detect.players.title")
    fun player(n: Int) = tr("detect.players.player", "n" to n)
    val COLOR_TIP get() = tr("detect.players.colorTip")

    val COLORS_CHECKING get() = tr("detect.players.colorsChecking")
    val COLORS_FOUND get() = tr("detect.players.colorsFound")
    val COLORS_ALIKE get() = tr("detect.players.colorsAlike")
    val COLORS_NOT_FOUND get() = tr("detect.players.colorsNotFound")
    val COLORS_TOO_SLOW get() = tr("detect.players.colorsTooSlow")

    val SCORE get() = tr("detect.score.title")
    val TIEBREAK get() = tr("detect.score.tiebreak")
    const val TO = "–"

    fun unit(unit: FinalScoreRules.Unit, row: Int): String = when (unit) {
        FinalScoreRules.Unit.SET -> tr("detect.score.unit.set", "n" to row + 1)
        FinalScoreRules.Unit.MATCH_TIEBREAK -> tr("detect.score.unit.matchTiebreak")
        FinalScoreRules.Unit.RALLY_GAME -> tr("detect.score.unit.game", "n" to row + 1)
        FinalScoreRules.Unit.TIEBREAK_MATCH -> tr("detect.score.unit.tiebreakMatch")
        FinalScoreRules.Unit.GAMES -> tr("detect.score.unit.games")
        FinalScoreRules.Unit.POINTS -> tr("detect.score.unit.points")
    }

    fun bothNumbers(name: String) = tr("detect.score.bothNumbers", "name" to name)
    fun inOrder(name: String) = tr("detect.score.inOrder", "name" to name)
    fun bothTiebreak(name: String) = tr("detect.score.bothTiebreak", "name" to name)
    fun unfinished(name: String) = tr("detect.score.unfinished", "name" to name)

    /** "This isn't the score of a finished set": one text for each unit (the word of the unit changes the sentence). */
    private fun notAnEnd(unit: FinalScoreRules.Unit): String = when (unit) {
        FinalScoreRules.Unit.SET -> "detect.score.notAnEnd.set"
        FinalScoreRules.Unit.MATCH_TIEBREAK -> "detect.score.notAnEnd.matchTiebreak"
        FinalScoreRules.Unit.RALLY_GAME -> "detect.score.notAnEnd.game"
        FinalScoreRules.Unit.TIEBREAK_MATCH -> "detect.score.notAnEnd.tiebreak"
        FinalScoreRules.Unit.GAMES, FinalScoreRules.Unit.POINTS -> "detect.score.notAnEnd.match"
    }

    fun problem(unit: FinalScoreRules.Unit, row: Int, problem: FinalScoreRules.Problem, rules: MatchRulesV1): String {
        val name = unit(unit, row)
        return when (problem) {
            FinalScoreRules.Problem.RANGE -> tr("detect.score.range", "name" to name, "max" to FinalScoreRules.MAX_NUMBER)
            FinalScoreRules.Problem.NOT_AN_END -> tr(notAnEnd(unit), "name" to name)
            FinalScoreRules.Problem.TIEBREAK -> tr("detect.score.tiebreakFit", "name" to name, "points" to rules.normalized().tiebreakPoints)
            FinalScoreRules.Problem.NO_TIEBREAK -> tr("detect.score.noTiebreak", "name" to name)
            FinalScoreRules.Problem.AFTER_END -> tr("detect.score.afterEnd", "name" to name)
            FinalScoreRules.Problem.TOTAL -> tr("detect.score.total", "name" to name, "points" to rules.normalized().totalPoints)
        }
    }
}

/**
 * The "Players and score" step of the detection wizard (A150, gap-program.md decisions (4), (11) and (14)): the
 * [PlayersScorePage] of step 3 of the wizard (A147). [create] makes it for the wizard.
 *
 * - The names and the colors of the players. The default colors come from a short check of the shirts in the match
 *   range ([startColorCheck], about 1 min at most), when the project has the default colors of the app. Two shirts
 *   that look alike, no shirts, or a slow check: the default colors stay.
 * - The final score of the match, as the rules of the project know it: sets of games with the set tiebreaks, a match
 *   tiebreak, the games of table tennis, or one row for a match without sets. It is optional. The last row can be an
 *   unfinished set. [value] checks it.
 *
 * Component IDs: detect-players-score, detect-player-1-name, detect-player-2-name, detect-player-1-color,
 * detect-player-2-color, detect-colors-status, detect-score-row-<n>-p1, detect-score-row-<n>-p2,
 * detect-score-row-<n>-tb1, detect-score-row-<n>-tb2, detect-score-status.
 */
internal class PlayersScoreStep(
    initial: PlayersScore,
    private val rules: MatchRulesV1,
    private val colors: ShirtColorSource?,
    private val onSave: (PlayersScore) -> Unit = {},
) : PlayersScorePage {
    private val p1Name = nameField("detect-player-1-name", initial.p1Name)
    private val p2Name = nameField("detect-player-2-name", initial.p2Name)
    private val p1Swatch = swatch("detect-player-1-color", initial.p1Color, 1)
    private val p2Swatch = swatch("detect-player-2-color", initial.p2Color, 2)

    /** True after the user picked a color: the shirt check does not change the colors then. */
    private var colorsChanged = false

    /** True while a shirt check runs. */
    var checking = false
        private set

    private val colorStatus = WrapText(" ", UiKit.font(12f), Palette.FG_3, 1.4f, TEXT_WIDTH).apply { name = "detect-colors-status" }

    /** The row of [colorStatus] in the players card: hidden while it has no text. */
    private var colorRow: JComponent? = null

    private val rows = (0 until FinalScoreRules.maxRows(rules)).map { ScoreRow(it, initial.finalScore?.sets?.getOrNull(it)) }

    /** The names of the players over the two columns of the score. */
    private val p1Head = headLabel("detect-score-head-1")
    private val p2Head = headLabel("detect-score-head-2")
    private val scoreStatus = WrapText(" ", UiKit.font(12f), Palette.FG_3, 1.4f, TEXT_WIDTH).apply { name = "detect-score-status" }

    /** The page: the players card and the score card. */
    override val component: JComponent = Stack(gap = 12).apply {
        name = "detect-players-score"
        // The user (2026-12-11): a short instruction at the top of each block, in the normal text size and color.
        add(DialogGroup(PlayersScoreTexts.PLAYERS, Material2MZ.PEOPLE).apply {
            text(guide(tr("detect.players.guide"), "detect-players-guide"))
            row(PlayersScoreTexts.player(1), playerRow(p1Swatch, p1Name))
            row(PlayersScoreTexts.player(2), playerRow(p2Swatch, p2Name))
            colorRow = indented(colorStatus, STATUS_LEFT)
        })
        add(DialogGroup(PlayersScoreTexts.SCORE, Material2AL.EMOJI_EVENTS).apply {
            text(guide(tr("detect.score.guide"), "detect-score-guide"))
            row(" ", JPanel(FlowLayout(FlowLayout.LEFT, 6, 0)).apply {
                isOpaque = false
                add(p1Head)
                add(dash().apply { foreground = Palette.CLEAR })
                add(p2Head)
            })
            rows.forEach { row(PlayersScoreTexts.unit(FinalScoreRules.unit(rules, it.index), it.index), it.component) }
            text(scoreStatus)
        })
    }

    private fun guide(text: String, id: String) = WrapText(text, UiKit.font(13.5f), Palette.FG, 1.4f, TEXT_WIDTH).apply { name = id }

    init {
        recheck()
        syncHeads()
        listOf(p1Name, p2Name).forEach { field ->
            field.document.addDocumentListener(object : DocumentListener {
                override fun insertUpdate(e: DocumentEvent?) = syncHeads()
                override fun removeUpdate(e: DocumentEvent?) = syncHeads()
                override fun changedUpdate(e: DocumentEvent?) = syncHeads()
            })
        }
        showColorStatus(" ")
    }

    /** The score columns show the names (a blank name: "Player 1"). */
    private fun syncHeads() {
        p1Head.text = p1Name.text.trim().ifBlank { PlayersScoreTexts.player(1) }
        p2Head.text = p2Name.text.trim().ifBlank { PlayersScoreTexts.player(2) }
        p1Head.toolTipText = p1Head.text
        p2Head.toolTipText = p2Head.text
    }

    /**
     * Starts the shirt check of the match range [rangeMs] of [video] (null: the full video) in the background, when the
     * project has the default colors of the app and the user did not pick a color. The result comes on the event thread.
     */
    fun startColorCheck(video: File, rangeMs: LongRange?) {
        val source = colors ?: return
        if (checking || colorsChanged || !hasDefaultColors()) return
        checking = true
        showColorStatus(PlayersScoreTexts.COLORS_CHECKING)
        thread(name = "detect-shirt-colors", isDaemon = true) {
            val outcome = source.run(video, rangeMs)
            EventQueue.invokeLater { onColors(outcome) }
        }
    }

    /** Stops a running shirt check, for example when the wizard closes. */
    fun close() {
        if (checking) colors?.cancel()
    }

    /** Applies the [outcome] of the shirt check. */
    internal fun onColors(outcome: ShirtColorCheck.Outcome) {
        checking = false
        if (outcome is ShirtColorCheck.Outcome.Cancelled) return
        val picked = ShirtColorCheck.playerColors(outcome)
        if (picked != null && !colorsChanged) {
            p1Swatch.color = picked.first
            p2Swatch.color = picked.second
        }
        showColorStatus(
            when {
                colorsChanged -> " "
                picked != null -> PlayersScoreTexts.COLORS_FOUND
                outcome is ShirtColorCheck.Outcome.Colors -> PlayersScoreTexts.COLORS_ALIKE
                outcome is ShirtColorCheck.Outcome.TooSlow -> PlayersScoreTexts.COLORS_TOO_SLOW
                else -> PlayersScoreTexts.COLORS_NOT_FOUND
            },
        )
    }

    /**
     * The names, the colors and the score, or null when the score has a problem: then the page shows it. A blank name
     * stays blank: the project then uses the default name of the side.
     */
    fun value(): PlayersScore? {
        val score = readScore() ?: return null
        if (score.problem != null) return null
        return PlayersScore(
            p1Name = p1Name.text.trim(),
            p2Name = p2Name.text.trim(),
            p1Color = p1Swatch.color,
            p2Color = p2Swatch.color,
            finalScore = score.value?.takeUnless { it.isEmpty },
        )
    }

    /** The problem of the score (the page also shows it), or null when the step can go on. */
    override fun check(): String? = readScore()?.problem

    /** Writes the names, the colors and the final score into the project. Stops a running shirt check. */
    override fun save() {
        val value = value() ?: return
        close()
        onSave(value)
    }

    private fun hasDefaultColors(): Boolean =
        p1Swatch.color.rgb and RGB == ScoreboardComponent.DEFAULT_PLAYER1_RGB &&
            p2Swatch.color.rgb and RGB == ScoreboardComponent.DEFAULT_PLAYER2_RGB

    private fun showColorStatus(text: String) {
        colorStatus.runs = listOf(TextRun(text, UiKit.font(12f), Palette.FG_3))
        colorRow?.isVisible = text.isNotBlank()
        component.revalidate()
        component.repaint()
    }

    /** The typed score: a value, or the text of its first problem. */
    private class Read(val value: FinalScoreV1?, val problem: String?)

    private fun readScore(): Read? {
        val sets = ArrayList<SetResultV1>()
        var gap: String? = null
        for (row in rows) {
            val name = PlayersScoreTexts.unit(FinalScoreRules.unit(rules, row.index), row.index)
            val a = row.p1.text.trim()
            val b = row.p2.text.trim()
            if (a.isEmpty() && b.isEmpty()) {
                if (gap == null) gap = name
                continue
            }
            if (gap != null) return Read(null, PlayersScoreTexts.inOrder(name)).also(::show)
            if (a.isEmpty() || b.isEmpty()) return Read(null, PlayersScoreTexts.bothNumbers(name)).also(::show)
            val games1 = a.toInt()
            val games2 = b.toInt()
            val tiebreak = row.tiebreakShown(games1, games2)
            val t1 = row.tb1.text.trim().takeIf { tiebreak && it.isNotEmpty() }?.toInt()
            val t2 = row.tb2.text.trim().takeIf { tiebreak && it.isNotEmpty() }?.toInt()
            if ((t1 == null) != (t2 == null)) return Read(null, PlayersScoreTexts.bothTiebreak(name)).also(::show)
            sets += SetResultV1(games1, games2, t1, t2)
        }
        val score = FinalScoreV1(sets)
        val first = FinalScoreRules.problems(rules, score).firstOrNull()
        val problem = first?.let { PlayersScoreTexts.problem(FinalScoreRules.unit(rules, it.row), it.row, it.problem, rules) }
        return Read(score, problem).also(::show)
    }

    /** Shows the problem of [read] in red, or a note on an unfinished last row. */
    private fun show(read: Read) {
        val sets = read.value?.sets.orEmpty()
        val last = sets.lastIndex
        val text = read.problem ?: if (last >= 0 && FinalScoreRules.winner(rules, last, sets[last]) == null &&
            FinalScoreRules.unit(rules, last) !in OPEN_UNITS
        ) {
            PlayersScoreTexts.unfinished(PlayersScoreTexts.unit(FinalScoreRules.unit(rules, last), last))
        } else {
            " "
        }
        scoreStatus.runs = listOf(TextRun(text, UiKit.font(12f), if (read.problem != null) Palette.RED else Palette.FG_3))
        rows.forEach { it.repaintBoxes() }
        component.revalidate()
        component.repaint()
    }

    /** Checks the score after each change, and shows the tiebreak fields of a tiebreak set. */
    private fun recheck() {
        rows.forEach { it.syncTiebreak() }
        readScore()
    }

    private fun nameField(id: String, text: String) = JTextField(text, NAME_COLUMNS).apply {
        name = id
        (document as? AbstractDocument)?.documentFilter = MaxLengthFilter(ScoreSettingsDialog.MAX_NAME_LENGTH)
    }

    private fun swatch(id: String, color: Color, player: Int) = SwatchButton(color).apply {
        name = id
        toolTipText = PlayersScoreTexts.COLOR_TIP
        addActionListener {
            val chosen = ColorPickerDialog.pick(this, PlayersScoreTexts.player(player), this.color) ?: return@addActionListener
            this.color = chosen
            colorsChanged = true
            if (!checking) showColorStatus(" ")
        }
    }

    private fun dash() = JLabel(PlayersScoreTexts.TO).apply {
        font = UiKit.font(13f)
        foreground = Palette.FG_3
        horizontalAlignment = SwingConstants.CENTER
    }

    private fun headLabel(id: String) = JLabel().apply {
        name = id
        font = UiKit.font(11.5f, UiKit.Weight.SEMIBOLD)
        foreground = Palette.FG_2
        horizontalAlignment = SwingConstants.CENTER
        val size = Dimension(NUMBER_WIDTH, HEAD_HEIGHT)
        preferredSize = size
        minimumSize = size
        maximumSize = size
    }

    private fun playerRow(swatch: SwatchButton, field: JTextField) = JPanel(BorderLayout(8, 0)).apply {
        isOpaque = false
        add(swatch, BorderLayout.WEST)
        add(DialogKit.inputBox(field), BorderLayout.CENTER)
    }

    /** One row of the score: the numbers of the two players and, for a tiebreak set, the tiebreak points. */
    private inner class ScoreRow(val index: Int, start: SetResultV1?) {
        val p1 = numberField("detect-score-row-${index + 1}-p1", start?.p1)
        val p2 = numberField("detect-score-row-${index + 1}-p2", start?.p2)
        val tb1 = numberField("detect-score-row-${index + 1}-tb1", start?.tiebreakP1)
        val tb2 = numberField("detect-score-row-${index + 1}-tb2", start?.tiebreakP2)
        private val boxes = listOf(p1, p2, tb1, tb2).map { DialogKit.inputBox(it) { problemHere() } }
        private val tiebreak = JPanel(FlowLayout(FlowLayout.LEFT, 6, 0)).apply {
            isOpaque = false
            add(JLabel(PlayersScoreTexts.TIEBREAK).apply {
                font = UiKit.font(12f)
                foreground = Palette.FG_3
                border = javax.swing.BorderFactory.createEmptyBorder(0, 12, 0, 0)
            })
            add(boxes[2])
            add(dash())
            add(boxes[3])
        }
        val component = JPanel(FlowLayout(FlowLayout.LEFT, 6, 0)).apply {
            isOpaque = false
            add(boxes[0])
            add(dash())
            add(boxes[1])
            add(tiebreak)
        }

        fun tiebreakShown(games1: Int, games2: Int): Boolean =
            FinalScoreRules.unit(rules, index) == FinalScoreRules.Unit.SET && FinalScoreRules.isTiebreakSet(rules, games1, games2)

        fun syncTiebreak() {
            val a = p1.text.trim().toIntOrNull()
            val b = p2.text.trim().toIntOrNull()
            val shown = a != null && b != null && tiebreakShown(a, b)
            if (tiebreak.isVisible != shown) {
                tiebreak.isVisible = shown
                component.revalidate()
            }
        }

        fun repaintBoxes() = boxes.forEach { it.repaint() }

        /** True when the first problem of the score is in this row: its boxes get a red border. */
        private fun problemHere(): Boolean {
            val sets = rows.takeWhile { it.p1.text.isNotBlank() || it.p2.text.isNotBlank() }
            if (index >= sets.size) return false
            val read = runCatching {
                FinalScoreV1(sets.map {
                    SetResultV1(it.p1.text.trim().toInt(), it.p2.text.trim().toInt(),
                        it.tb1.text.trim().toIntOrNull()?.takeIf { _ -> it.tiebreak.isVisible },
                        it.tb2.text.trim().toIntOrNull()?.takeIf { _ -> it.tiebreak.isVisible })
                })
            }.getOrNull() ?: return false
            return FinalScoreRules.problems(rules, read).firstOrNull()?.row == index
        }

        private fun numberField(id: String, value: Int?) = JTextField(value?.toString().orEmpty(), 2).apply {
            name = id
            horizontalAlignment = JTextField.CENTER
            (document as? AbstractDocument)?.documentFilter = DigitsFilter
            document.addDocumentListener(object : DocumentListener {
                override fun insertUpdate(e: DocumentEvent?) = recheck()
                override fun removeUpdate(e: DocumentEvent?) = recheck()
                override fun changedUpdate(e: DocumentEvent?) = recheck()
            })
        }.also { it.preferredSize = Dimension(NUMBER_WIDTH, it.preferredSize.height) }
    }

    /** Only digits, at most 2 of them. */
    private object DigitsFilter : DocumentFilter() {
        override fun insertString(fb: FilterBypass, offset: Int, text: String?, attr: AttributeSet?) =
            replace(fb, offset, 0, text, attr)

        override fun replace(fb: FilterBypass, offset: Int, length: Int, text: String?, attrs: AttributeSet?) {
            val digits = text.orEmpty().filter(Char::isDigit)
            val allowed = MAX_DIGITS - (fb.document.length - length)
            super.replace(fb, offset, length, digits.take(allowed.coerceAtLeast(0)), attrs)
        }
    }

    internal companion object {
        /** The step that runs a shirt check now. A new step (for example after a new match range) stops its check. */
        private var running: PlayersScoreStep? = null

        /**
         * The step for the wizard (A147 places it): the values of the project from [host], and a shirt check (with
         * [lab]) of the match range of step 2 ([PlayersScoreContext.rangeMs]) when the project has the default colors.
         * [PlayersScorePage.save] writes through [DetectHost.savePlayersScore], so the Points tab has the new names and
         * colors at once ([DetectHost.players]).
         */
        fun create(context: PlayersScoreContext, host: DetectHost, lab: DetectLab?): PlayersScoreStep {
            val step = PlayersScoreStep(host.playersScore, host.matchRules, lab?.let(::ShirtColorCheck), host::savePlayersScore)
            running?.close()
            running = step
            context.video?.let { step.startColorCheck(it, context.rangeMs) }
            return step
        }

        const val TEXT_WIDTH = WizardLayout.BODY_WIDTH - 60
        private const val NAME_COLUMNS = 18
        private const val NUMBER_WIDTH = 46
        private const val HEAD_HEIGHT = 18
        private const val STATUS_LEFT = 14
        private const val MAX_DIGITS = 2
        private const val RGB = 0xFFFFFF

        /** The units with no end of their own: their row is never "not finished". */
        private val OPEN_UNITS = setOf(FinalScoreRules.Unit.GAMES, FinalScoreRules.Unit.POINTS)
    }
}
