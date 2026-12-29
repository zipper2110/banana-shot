package org.litvin.ui.tabs.points.detect

import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectLevel
import org.litvin.autodetect.DetectedRally
import org.litvin.autodetect.PointDetection
import org.litvin.i18n.tr
import org.litvin.points.PointV1
import org.litvin.scoring.Ending
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiKit
import java.awt.Color
import java.awt.Component
import java.awt.Graphics
import java.awt.Graphics2D
import javax.swing.Icon

/**
 * Step 5 of the advanced detection plan (docs/auto-analysis/advanced-tab-plan.md, layout A): the facts of the advanced
 * tools of the review ([RoughReview]) for one point.
 *
 * The gate: the advanced tools show only in the paid app, for a point of an Advanced result. A Basic result (also in the
 * paid app) and the free app show the review of 2.1.0. The review only reads the result: the free app keeps the
 * advanced data of the project, and does not change it.
 */
internal object AdvancedReview {
    /** The detected rally of a point for the advanced tools, or null: the free app, a Basic result, or no detection. */
    fun rallyOf(detection: PointDetection?, paid: Boolean): DetectedRally? =
        detection?.takeIf { paid && it.level == DetectLevel.ADVANCED }?.rally

    /**
     * How sure the detection is of the winner of a point: [bars] of [MAX_BARS] (0 to 4), and [notSure] when the review
     * marks the winner yellow and counts it in "winners not sure".
     */
    data class Sure(val bars: Int, val notSure: Boolean)

    /**
     * The "sure" value of [rally], or null when the rally has no winner value.
     *
     * The limits are here only. The bars are the confidence level of the detection (confidence.py: 0 to 4) when the
     * result has it, else they come from the winner confidence ([BAR_CONFIDENCE]). A winner is "not sure" under
     * [SURE_BARS]. Level 2 is a serve at the start and a winner margin of 0.8 or more.
     *
     * ⚠ The values are not measured for an Advanced run on the clips of Basic (S5 measures them, 2026-12-29). Change the
     * limits here, and nowhere else.
     */
    fun sureOf(rally: DetectedRally): Sure? {
        val bars = rally.confidentLevel?.coerceIn(0, MAX_BARS)
            ?: rally.confidence?.let { c -> BAR_CONFIDENCE.count { c >= it } }
            ?: return null
        return Sure(bars, bars < SURE_BARS)
    }

    const val MAX_BARS = 4

    /** A winner with fewer bars is "not sure". */
    const val SURE_BARS = 2

    /** The winner confidence (0.5 to 1) of each bar, for a result with no confidence level. */
    private val BAR_CONFIDENCE = listOf(0.6, 0.7, 0.8, 0.9)

    /**
     * The ending that the list shows for a point of an Advanced result: the user sets the endings, so a point shows its
     * ending only after the user checked it ([checked]). The serve fault comes from the detection: it always shows.
     */
    fun listEnding(ending: Ending?, checked: Boolean): Ending? = ending?.takeIf { it == Ending.SERVE_FAULT || checked }

    /** The short text of [ending] for the list (the words of the narrow point bar of the Points tab). Null: a let. */
    /**
     * The player (1 or 2) at the near end of [point]: the value of its mark (a "Swap players" changes it), else the value
     * of the detection. Null: not known.
     */
    fun nearPlayer(point: PointV1, detection: PointDetection): Int? =
        point.auto?.nearPlayer ?: DetectImport.nearPlayer(detection.rally, detection.swapped)

    /**
     * The player (1 or 2) that the detection gives as the winner of [point], or null (no winner). The players of the
     * import ([PointDetection.swapped]) and a later "Swap players" of the point (its near player is not the near player
     * of the detection) change it, as they change the winner of the score.
     */
    fun detectedWinner(point: PointV1, detection: PointDetection): Int? {
        val base = when (detection.rally.winner) {
            "P1" -> 1
            "P2" -> 2
            else -> return null
        }
        val imported = if (detection.swapped) 3 - base else base
        val detectedNear = DetectImport.nearPlayer(detection.rally, detection.swapped)
        val near = point.auto?.nearPlayer
        return if (near != null && detectedNear != null && near != detectedNear) 3 - imported else imported
    }

    /** The automatic points of [points] (time order) that "Swap players" changes for [scope], with [current] selected. */
    fun swapIds(scope: SwapScope, points: List<PointV1>, current: PointV1?): Set<String> {
        val auto = points.filter { it.auto != null }
        return when (scope) {
            SwapScope.POINT -> listOfNotNull(current?.takeIf { it.auto != null })
            SwapScope.FROM_POINT -> if (current == null) emptyList() else auto.filter { it.startMs >= current.startMs }
            SwapScope.ALL -> auto
        }.map { it.id }.toSet()
    }

    /**
     * Paints the "sure" bars of [sure] from [x], with their bottom at [bottom]: [MAX_BARS] bars that grow from left to
     * right. The bars of the value have the color [on], the others [off]. A winner that is not sure has one bar at
     * least, so that its color shows.
     */
    fun paintBars(g2: Graphics2D, sure: Sure, x: Int, bottom: Int, on: Color, off: Color) {
        val full = if (sure.notSure) maxOf(1, sure.bars) else sure.bars
        repeat(MAX_BARS) { i ->
            val barHeight = BAR_STEP * (i + 1)
            g2.color = if (i < full) on else off
            g2.fillRect(x + i * (BAR + BAR_GAP), bottom - barHeight, BAR, barHeight)
        }
    }

    /** The width and the gap of a bar, and the height step. */
    const val BAR = 3
    const val BAR_GAP = 2
    const val BAR_STEP = 3
    const val BARS_WIDTH = MAX_BARS * BAR + (MAX_BARS - 1) * BAR_GAP
    const val BARS_HEIGHT = MAX_BARS * BAR_STEP

    /** The bars of [sure] as an icon: yellow when the winner is not sure. */
    class SureIcon(private val sure: Sure) : Icon {
        override fun getIconWidth() = BARS_WIDTH
        override fun getIconHeight() = BARS_HEIGHT
        override fun paintIcon(component: Component?, g: Graphics, x: Int, y: Int) {
            val g2 = g.create() as Graphics2D
            try {
                paintBars(g2, sure, x, y + BARS_HEIGHT, if (sure.notSure) Palette.YELLOW else Palette.FG_2, Palette.LINE_5)
            } finally {
                g2.dispose()
            }
        }
    }

    /** The color of a player as a round icon. */
    class PlayerDot(private val color: Color) : Icon {
        override fun getIconWidth() = 12
        override fun getIconHeight() = 12
        override fun paintIcon(component: Component?, g: Graphics, x: Int, y: Int) {
            val g2 = UiKit.smooth(g)
            try {
                g2.color = color
                g2.fillOval(x + 1, y + 1, 10, 10)
            } finally {
                g2.dispose()
            }
        }
    }

    fun endingText(ending: Ending): String? = when (ending) {
        Ending.ACE -> tr("points.ending.short.ace")
        Ending.UNRETURNED_SERVE -> tr("points.ending.short.unreturnedServe")
        Ending.WINNER -> tr("points.ending.short.winner")
        Ending.FORCED_ERROR -> tr("points.ending.short.forcedError")
        Ending.UNFORCED_ERROR -> tr("points.ending.short.unforcedError")
        Ending.SERVE_FAULT -> tr("points.fault")
        else -> null
    }
}

/** Which automatic points "Swap players" changes. */
internal enum class SwapScope {
    POINT,
    FROM_POINT,
    ALL;

    val text: String
        get() = when (this) {
            POINT -> tr("detect.review.swap.point")
            FROM_POINT -> tr("detect.review.swap.fromPoint")
            ALL -> tr("detect.review.swap.all")
        }
}
