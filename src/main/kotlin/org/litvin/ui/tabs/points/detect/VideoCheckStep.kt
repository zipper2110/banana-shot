package org.litvin.ui.tabs.points.detect

import org.kordamp.ikonli.material2.Material2AL
import org.kordamp.ikonli.material2.Material2MZ
import org.litvin.autodetect.VideoCheckItem
import org.litvin.autodetect.VideoCheckOutcome
import org.litvin.autodetect.VideoCheckResult
import org.litvin.i18n.I18n
import org.litvin.i18n.tr
import org.litvin.ui.commons.DialogGroup
import org.litvin.ui.commons.HeightForWidth
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.Stack
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import org.litvin.ui.commons.heightAtWidth
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Dimension
import java.text.NumberFormat
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel
import kotlin.math.max

/** A169: the texts and the parts of the video check step. */
internal object VideoCheckTexts {
    /** The step row label (WizardTexts.ROW_*). */
    val ROW get() = tr("detect.wiz.row.videoCheck")

    /** The catalog key of the name of each check of the A168 contract. */
    private val CHECK_KEYS = mapOf(
        "fps" to "detect.vcheck.check.fps",
        "resolution" to "detect.vcheck.check.resolution",
        "hdr" to "detect.vcheck.check.hdr",
        "audio" to "detect.vcheck.check.audio",
        "hits" to "detect.vcheck.check.hits",
        "court" to "detect.vcheck.check.court",
        "court-size" to "detect.vcheck.check.courtSize",
        "view" to "detect.vcheck.check.view",
        "camera-height" to "detect.vcheck.check.cameraHeight",
        "tilt" to "detect.vcheck.check.tilt",
        "ball" to "detect.vcheck.check.ball",
        "players" to "detect.vcheck.check.players",
    )

    /** The catalog key of the text of each tip id of the A168 contract. */
    private val TIP_KEYS = mapOf(
        "fps-low" to "detect.vcheck.tip.fpsLow",
        "resolution-low" to "detect.vcheck.tip.resolutionLow",
        "hdr-unknown" to "detect.vcheck.tip.hdrUnknown",
        "no-audio" to "detect.vcheck.tip.noAudio",
        "hits-quiet" to "detect.vcheck.tip.hitsQuiet",
        "court-not-found" to "detect.vcheck.tip.courtNotFound",
        "court-small" to "detect.vcheck.tip.courtSmall",
        "court-large" to "detect.vcheck.tip.courtLarge",
        "view-side" to "detect.vcheck.tip.viewSide",
        "camera-low" to "detect.vcheck.tip.cameraLow",
        "tilt" to "detect.vcheck.tip.tilt",
        "ball-not-seen" to "detect.vcheck.tip.ballNotSeen",
        "players-not-seen" to "detect.vcheck.tip.playersNotSeen",
    )

    private val VIEW_KEYS = mapOf("behind" to "detect.vcheck.value.view.behind", "side" to "detect.vcheck.value.view.side")

    /** The name of the level [key] of the check: "Medium", or "Basic (Rough)". */
    fun levelName(key: String): String = when (key) {
        "basic-rough" -> tr("detect.vcheck.level.basicRough")
        "basic-precise" -> tr("detect.vcheck.level.basicPrecise")
        "advanced" -> tr("detect.level.advanced")
        else -> tr("detect.level.medium")
    }

    /** The name of the check [id]; an unknown id (a newer check script) shows as it is. */
    fun checkName(id: String): String = CHECK_KEYS[id]?.let { tr(it) } ?: id

    /** The text of the tip [id], or null for an unknown id. */
    fun tip(id: String): String? = TIP_KEYS[id]?.let { tr(it) }

    private fun number(value: Double, digits: Int): String =
        NumberFormat.getNumberInstance(I18n.language.locale).apply {
            maximumFractionDigits = digits
            minimumFractionDigits = 0
        }.format(value)

    /** The measured value of [item] in plain words, or null when there is no value to show. */
    fun value(item: VideoCheckItem): String? {
        val v = item.value ?: return null
        if (v is String) {
            return when (item.id) {
                "view" -> VIEW_KEYS[v]?.let { tr(it) } ?: v
                else -> v.uppercase()
            }
        }
        val n = (v as? Double) ?: return null
        return when (item.id) {
            "audio" -> null
            "resolution" -> tr("detect.vcheck.value.p", "n" to number(n, 0))
            else -> when (item.unit) {
                "fps" -> tr("detect.vcheck.value.fps", "n" to number(n, 0))
                "px" -> tr("detect.vcheck.value.px", "n" to number(n, 0))
                "deg" -> tr("detect.vcheck.value.deg", "n" to number(n, 0))
                "m" -> tr("detect.vcheck.value.m", "n" to number(n, 1))
                "%" -> tr("detect.vcheck.value.percent", "n" to number(n, 0))
                "/min" -> tr("detect.vcheck.value.perMin", "n" to number(n, 0))
                else -> number(n, 1)
            }
        }
    }

    /** The line of the score of the level [key]. */
    /** A195: the score line of the release view (Rough only), with no level name. */
    fun roughScoreLine(score: String?): String = when (score) {
        VideoCheckResult.GOOD -> tr("detect.vcheck.rough.good")
        VideoCheckResult.SO_SO -> tr("detect.vcheck.rough.soSo")
        VideoCheckResult.POOR -> tr("detect.vcheck.rough.poor")
        else -> tr("detect.vcheck.rough.unknown")
    }

    fun scoreLine(score: String?, key: String): String = when (score) {
        VideoCheckResult.GOOD -> tr("detect.vcheck.score.good", "level" to levelName(key))
        VideoCheckResult.SO_SO -> tr("detect.vcheck.score.soSo", "level" to levelName(key))
        VideoCheckResult.POOR -> tr("detect.vcheck.score.poor", "level" to levelName(key))
        else -> tr("detect.vcheck.score.unknown", "level" to levelName(key))
    }

    fun scoreWord(score: String?): String = when (score) {
        VideoCheckResult.GOOD -> tr("detect.vcheck.word.good")
        VideoCheckResult.SO_SO -> tr("detect.vcheck.word.soSo")
        VideoCheckResult.POOR -> tr("detect.vcheck.word.poor")
        else -> tr("detect.vcheck.word.unknown")
    }

    fun scoreColor(score: String?): Color = when (score) {
        VideoCheckResult.GOOD -> Palette.LIME
        VideoCheckResult.SO_SO -> Palette.YELLOW
        VideoCheckResult.POOR -> Palette.RED
        else -> Palette.FG_2
    }

    /** A better level for this video than [key] (B-83: "this video suits Basic only"), or null. */
    fun betterLevel(result: VideoCheckResult, key: String): String? {
        if (result.scoreFor(key) == VideoCheckResult.GOOD) return null
        return VideoCheckResult.KEYS.firstOrNull { it != key && result.scoreFor(it) == VideoCheckResult.GOOD }
    }

    /** The line of an outcome with no result. */
    fun noResult(outcome: VideoCheckOutcome?): String = when (outcome) {
        VideoCheckOutcome.Unavailable -> tr("detect.vcheck.unavailable")
        VideoCheckOutcome.TooSlow -> tr("detect.vcheck.tooSlow")
        is VideoCheckOutcome.Failed -> tr("detect.vcheck.failed")
        else -> tr("detect.vcheck.notRun")
    }
}

/**
 * A169: the content of the video check step. [running] is the page while the check runs: a progress line and the
 * slideshow. [result] is the page after it: the score, the found problems and their tips.
 */
internal object VideoCheckPage {
    private const val TEXT_WIDTH = 560

    private fun wrap(text: String, name: String, size: Float = 13.5f, color: Color = Palette.FG, weight: UiKit.Weight? = null) =
        WrapText(text, if (weight == null) UiKit.font(size) else UiKit.font(size, weight), color, 1.45f, TEXT_WIDTH).apply { this.name = name }

    /** The page while the check runs. [bar] and [count] are the progress parts that the wizard updates. */
    fun running(key: String, bar: ProgressLine, count: JLabel, tips: FilmingTips, rough: Boolean = false): JComponent {
        val line = if (rough) tr("detect.vcheck.rough.running") else tr("detect.vcheck.running", "level" to VideoCheckTexts.levelName(key))
        val check = DialogGroup(tr("detect.vcheck.title"), Material2MZ.VIDEOCAM, "detect-vcheck").apply {
            text(wrap(line, "detect-vcheck-text"))
            indented(JPanel(BorderLayout(10, 0)).apply {
                isOpaque = false
                add(bar, BorderLayout.CENTER)
                add(count, BorderLayout.EAST)
            }, 14, 12)
        }
        return Stack(gap = 12).apply {
            name = "detect-video-check"
            add(check)
            add(tipsGroup(tips))
        }
    }

    private fun tipsGroup(tips: FilmingTips) = filmingTipsGroup(tips)

    /**
     * The page after the check, for the level [key], with the [close] note under it. With no result (no check script,
     * a failed or a too slow check), the filming [tips] stay on the page.
     */
    fun result(outcome: VideoCheckOutcome?, key: String, close: String, tips: FilmingTips, rough: Boolean = false): JComponent {
        val result = (outcome as? VideoCheckOutcome.Done)?.result
        return Stack(gap = 12).apply {
            name = "detect-video-check"
            if (result == null) {
                add(DialogGroup(tr("detect.vcheck.title"), Material2MZ.VIDEOCAM, "detect-vcheck").apply {
                    text(wrap(VideoCheckTexts.noResult(outcome), "detect-vcheck-text"))
                })
                add(tipsGroup(tips))
            } else {
                add(scoreGroup(result, key, rough))
                add(problemsGroup(result, key))
                val score = result.scoreFor(key)
                if (score == VideoCheckResult.POOR) {
                    add(Callout(Material2MZ.WARNING, tr("detect.vcheck.poorWarning"), tr("detect.vcheck.poorStill")).apply {
                        name = "detect-vcheck-warning"
                    })
                }
            }
            add(WrapText(close, UiKit.font(13.5f), Palette.FG_2, 1.45f, TEXT_WIDTH).apply { name = "detect-notice-close" })
        }
    }

    /** [rough] (A194, A195: the release view, Rough only): no level names and no tip of a better level. */
    private fun scoreGroup(result: VideoCheckResult, key: String, rough: Boolean): DialogGroup {
        val score = result.scoreFor(key)
        return DialogGroup(tr("detect.vcheck.title"), Material2MZ.VIDEOCAM, "detect-vcheck").apply {
            showNote(VideoCheckTexts.scoreWord(score))
            note.foreground = VideoCheckTexts.scoreColor(score)
            note.name = "detect-vcheck-score"
            val line = if (rough) VideoCheckTexts.roughScoreLine(score) else VideoCheckTexts.scoreLine(score, key)
            text(wrap(line, "detect-vcheck-text", 14.5f, Palette.FG_STRONG, UiKit.Weight.SEMIBOLD))
            VideoCheckTexts.betterLevel(result, key)?.takeIf { !rough }?.let { better ->
                text(wrap(tr("detect.vcheck.better", "level" to VideoCheckTexts.levelName(better)), "detect-vcheck-better"))
            }
        }
    }

    private fun problemsGroup(result: VideoCheckResult, key: String): DialogGroup {
        val problems = result.problems(key)
        return DialogGroup(tr("detect.vcheck.problems"), Material2AL.LIGHTBULB, "detect-vcheck-problems").apply {
            if (problems.isEmpty()) {
                text(wrap(tr("detect.vcheck.noProblems"), "detect-vcheck-none"))
            }
            problems.forEachIndexed { i, item -> indented(problemRow(item, item.statusFor(key), i), 14, 10) }
            val unsure = result.unsure(key)
            if (unsure.isNotEmpty()) {
                val names = unsure.joinToString(", ") { VideoCheckTexts.checkName(it.id) }
                text(wrap(tr("detect.vcheck.unsure", "checks" to names), "detect-vcheck-unsure", 12.5f, Palette.FG_2))
            }
        }
    }

    /** One found problem: a colored mark, the check and its value, and the tip for the next video. */
    private fun problemRow(item: VideoCheckItem, status: String, index: Int): JComponent {
        val bad = status == VideoCheckItem.BAD
        val mark = JLabel(UiKit.icon(if (bad) Material2AL.ERROR else Material2MZ.WARNING, 18, if (bad) Palette.RED else Palette.YELLOW)).apply {
            verticalAlignment = JLabel.TOP
        }
        val head = VideoCheckTexts.value(item)?.let { tr("detect.vcheck.problem", "check" to VideoCheckTexts.checkName(item.id), "value" to it) }
            ?: VideoCheckTexts.checkName(item.id)
        val texts = Stack(gap = 2).apply {
            add(wrap(head, "detect-vcheck-problem-$index", 13.5f, Palette.FG_STRONG, UiKit.Weight.SEMIBOLD))
            (item.tipId?.let(VideoCheckTexts::tip))?.let { add(wrap(it, "detect-vcheck-tip-$index")) }
        }
        return object : JPanel(BorderLayout(10, 0)), HeightForWidth {
            override fun heightForWidth(width: Int): Int =
                max(mark.preferredSize.height, heightAtWidth(texts, (width - mark.preferredSize.width - 10 - 14).coerceAtLeast(1)))

            override fun getPreferredSize(): Dimension = super.getPreferredSize().let {
                if (width > 0) Dimension(it.width, heightForWidth(width)) else it
            }
        }.apply {
            isOpaque = false
            name = "detect-vcheck-row-$index"
            add(mark, BorderLayout.WEST)
            add(texts, BorderLayout.CENTER)
        }
    }
}
