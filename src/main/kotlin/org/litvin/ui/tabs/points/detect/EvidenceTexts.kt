package org.litvin.ui.tabs.points.detect

import org.litvin.autodetect.DetectedRally
import org.litvin.autodetect.LastShot
import org.litvin.i18n.tr
import org.litvin.shared.util.Timecode
import org.litvin.ui.tabs.points.ui.ScorePlayers
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The texts that tell what the detection found in a rally and why it gave the winner (decision 29 of
 * docs/auto-analysis/app-integration.md). They are for the developer of the detection, not for a normal user.
 */
internal object EvidenceTexts {
    /** One line for each fact. [near] is the player (1 or 2) at the near end in the clip, or null when it is not known. */
    fun lines(rally: DetectedRally, near: Int?, players: ScorePlayers): List<String> {
        val nearName = near?.let { players.name(it) } ?: tr("detect.review.evidence.nearPlayer")
        val farName = near?.let { players.name(3 - it) } ?: tr("detect.review.evidence.farPlayer")
        val lines = ArrayList<String>()
        if (rally.kind == org.litvin.autodetect.DetectImport.FAULT_KIND) {
            // A fault clip: the serve event before a rally, from the same server. It has no winner.
            lines += tr("detect.review.evidence.foundFault")
            lines += serverLine(rally, nearName, farName)
            val shots = chain(rally, nearName, farName, shots = true).dropLast(1)
            lines += shots.ifEmpty { listOf(tr("detect.review.evidence.noShotData")) }
            return lines
        }
        lines += if (rally.kind == "short") {
            tr("detect.review.evidence.foundShort")
        } else {
            val model = rally.prob?.let { percent(it) }
            // The shots from the serve, as in the statistics; not rally.shots (all flights of the clip)
            val shots = rally.chain?.pointShots()
            when {
                model != null && shots != null -> tr("detect.review.evidence.foundRallyModelShots", "percent" to model, "count" to shots)
                model != null -> tr("detect.review.evidence.foundRallyModel", "percent" to model)
                shots != null -> tr("detect.review.evidence.foundRallyShots", "count" to shots)
                else -> tr("detect.review.evidence.foundRally")
            }
        }
        rally.pNotPoint?.takeIf { it >= 0.1 }?.let { lines += tr("detect.review.evidence.notPoint", "percent" to percent(it)) }
        lines += serverLine(rally, nearName, farName)
        rally.fault?.let { fault ->
            lines += tr("detect.review.evidence.faultBefore", "time" to time(fault.t)) + speedPart(fault.speed)
        }
        if (rally.endChangeBefore == true) lines += tr("detect.review.evidence.endChange")
        lines += lastShot(rally.lastShot, nearName, farName)
        lines += netHit(rally, nearName, farName)
        lines += chain(rally, nearName, farName, shots = true)
        lines += winner(rally, nearName, farName)
        return lines
    }

    /**
     * The texts of the winner decision: the last shot, the ball rule, the shot chain, and the winner of the rally.
     * The winner (pNearWins) is the evidence of the rally (pBall). Only the score decoder (lab CHAIN_DECODER=1, and the
     * results before E142) gives another value; then pNearWins is not pBall, and the texts name the decoder.
     */
    fun outcomeLines(rally: DetectedRally, near: Int?, players: ScorePlayers): List<String> {
        val nearName = near?.let { players.name(it) } ?: tr("detect.review.evidence.nearPlayer")
        val farName = near?.let { players.name(3 - it) } ?: tr("detect.review.evidence.farPlayer")
        return lastShot(rally.lastShot, nearName, farName) + netHit(rally, nearName, farName) +
            chain(rally, nearName, farName, shots = false) + winner(rally, nearName, farName)
    }

    /**
     * True when [line] is a warning line of these texts. The overlay shows a warning in yellow. The test is on the
     * texts of the app language, so it also operates in a translation.
     */
    fun isWarning(line: String): Boolean {
        if (line == tr("detect.review.evidence.warnChain") || line == tr("detect.review.evidence.warnNet") ||
            line == tr("detect.review.evidence.warnDecoder")
        ) {
            return true
        }
        val early = tr("detect.review.evidence.warnEarly", "time" to TIME_MARK)
        val start = early.substringBefore(TIME_MARK)
        val end = early.substringAfter(TIME_MARK, "")
        return line.length >= start.length + end.length && line.startsWith(start) && line.endsWith(end)
    }

    /** The server line: the server and its end, and the serve speed when it is known. */
    private fun serverLine(rally: DetectedRally, nearName: String, farName: String): String {
        val server = when (rally.serverNear) {
            true -> tr("detect.review.evidence.serverNear", "name" to nearName)
            false -> tr("detect.review.evidence.serverFar", "name" to farName)
            null -> tr("detect.review.evidence.serverUnknown")
        }
        return server + (rally.serveSpeedKmh?.let { tr("detect.review.evidence.serveSpeed", "speed" to it.roundToInt()) } ?: "")
    }

    /** ", 120 km/h", or an empty text when the speed is not known. */
    private fun speedPart(speed: Double?): String =
        speed?.let { tr("detect.review.evidence.speedPart", "speed" to it.roundToInt()) } ?: ""

    /** The shot chain: one line for each shot (with [shots]), and the decision of the chain. */
    private fun chain(rally: DetectedRally, nearName: String, farName: String, shots: Boolean): List<String> {
        val chain = rally.chain ?: return emptyList()
        val lines = ArrayList<String>()
        if (shots) {
            chain.shots.forEachIndexed { index, shot ->
                val hitter = when (shot.near) {
                    true -> nearName
                    false -> farName
                    null -> tr("detect.review.evidence.hitterUnknown")
                }
                val how = when (shot.how) {
                    "hit" -> tr("detect.review.evidence.howHit")
                    "back" -> tr("detect.review.evidence.howBack")
                    "gap" -> tr("detect.review.evidence.howGap")
                    else -> ""
                }
                val place = shot.court?.takeIf { it.size >= 2 }
                val x = place?.let { meters(it[0]) }
                val y = place?.let { meters(it[1]) }
                val end = when (shot.end) {
                    "in" -> if (place == null) tr("detect.review.evidence.endIn") else tr("detect.review.evidence.endInAt", "x" to x, "y" to y)
                    "out" -> {
                        val by = shot.margin?.let { meters(abs(it)) }
                        when {
                            place != null && by != null -> tr("detect.review.evidence.endOutAtBy", "x" to x, "y" to y, "by" to by)
                            place != null -> tr("detect.review.evidence.endOutAt", "x" to x, "y" to y)
                            by != null -> tr("detect.review.evidence.endOutBy", "by" to by)
                            else -> tr("detect.review.evidence.endOut")
                        }
                    }
                    "own" -> if (place == null) tr("detect.review.evidence.endOwn") else tr("detect.review.evidence.endOwnAt", "x" to x, "y" to y)
                    "net" -> tr("detect.review.evidence.endNet")
                    else -> tr("detect.review.evidence.endNotSeen")
                }
                lines += tr(
                    "detect.review.evidence.shot",
                    "number" to index + 1, "time" to time(shot.t), "hitter" to hitter, "how" to how,
                    "speed" to speedPart(shot.kmh), "end" to end,
                )
            }
        }
        val nearWins = chain.nearWins
        val case = chain.case
        lines += if (nearWins == null) {
            if (case == null) tr("detect.review.evidence.chainNone") else tr("detect.review.evidence.chainNoneCase", "case" to case)
        } else {
            val name = if (nearWins) nearName else farName
            val p = chain.p?.let { percent(it) }
            when {
                p != null && case != null -> tr("detect.review.evidence.chainWinsPercentCase", "name" to name, "percent" to p, "case" to case)
                p != null -> tr("detect.review.evidence.chainWinsPercent", "name" to name, "percent" to p)
                case != null -> tr("detect.review.evidence.chainWinsCase", "name" to name, "case" to case)
                else -> tr("detect.review.evidence.chainWins", "name" to name)
            }
        }
        val winner = rally.pNearWins
        if (nearWins != null && winner != null && abs(winner - 0.5) >= 0.02 && (winner > 0.5) != nearWins) {
            lines += tr("detect.review.evidence.warnChain")
        }
        return lines
    }

    /** The ball into the net at the end of the rally. A warning when the winner is the player who hit it. */
    private fun netHit(rally: DetectedRally, nearName: String, farName: String): List<String> {
        val hit = rally.netHit ?: return emptyList()
        val hitter = if (hit.hitterNear) nearName else farName
        val lines = ArrayList<String>()
        val head = if (hit.serve) {
            tr("detect.review.evidence.netServe", "hitter" to hitter, "time" to time(hit.t))
        } else {
            tr("detect.review.evidence.net", "hitter" to hitter, "time" to time(hit.t))
        }
        lines += head + (hit.conf?.let { tr("detect.review.evidence.netTouch", "percent" to percent(it)) } ?: "") +
            (hit.dirConf?.let { tr("detect.review.evidence.netHitter", "percent" to percent(it)) } ?: "")
        val winner = rally.pNearWins
        if (winner != null && abs(winner - 0.5) >= 0.02 && (winner > 0.5) == hit.hitterNear) {
            lines += tr("detect.review.evidence.warnNet")
        }
        return lines
    }

    private fun lastShot(shot: LastShot?, nearName: String, farName: String): List<String> {
        if (shot == null) return listOf(tr("detect.review.evidence.lastShotNone"))
        val hitter = if (shot.toFar) nearName else farName
        val lines = ArrayList<String>()
        val at = shot.t?.let { time(it) }
        val head = when {
            at != null && shot.toFar -> tr("detect.review.evidence.lastShotAtFar", "time" to at, "hitter" to hitter)
            at != null -> tr("detect.review.evidence.lastShotAtNear", "time" to at, "hitter" to hitter)
            shot.toFar -> tr("detect.review.evidence.lastShotFar", "hitter" to hitter)
            else -> tr("detect.review.evidence.lastShotNear", "hitter" to hitter)
        }
        lines += head + speedPart(shot.speed)
        val bounce = when (shot.src) {
            2 -> tr("detect.review.evidence.bounceSeen")
            1 -> tr("detect.review.evidence.bounceFlight")
            else -> tr("detect.review.evidence.bounceNone")
        }
        val case = shot.case.orEmpty()
        lines += when {
            shot.nearWins == null -> tr("detect.review.evidence.ruleNone", "bounce" to bounce)
            case.startsWith("net") -> tr("detect.review.evidence.ruleNet", "hitter" to hitter)
            case.startsWith("in") -> shot.margin?.let {
                tr("detect.review.evidence.ruleInMargin", "margin" to meters(it), "bounce" to bounce, "hitter" to hitter)
            } ?: tr("detect.review.evidence.ruleIn", "bounce" to bounce, "hitter" to hitter)
            shot.netZ != null && shot.netZ <= LOW_NET_M && (shot.margin ?: 0.0) > 0 ->
                tr("detect.review.evidence.ruleLow", "height" to meters(shot.netZ), "hitter" to hitter)
            else -> when (val margin = shot.margin) {
                null -> tr("detect.review.evidence.ruleOut", "bounce" to bounce, "hitter" to hitter)
                else -> if (margin < 0) {
                    tr("detect.review.evidence.ruleOutBy", "margin" to meters(-margin), "bounce" to bounce, "hitter" to hitter)
                } else {
                    tr("detect.review.evidence.ruleOutInside", "margin" to meters(margin), "bounce" to bounce, "hitter" to hitter)
                }
            }
        }
        if (case.endsWith("_early")) {
            lines += tr("detect.review.evidence.warnEarly", "time" to seconds(abs(shot.tRel ?: 0.0)))
        }
        return lines
    }

    private fun winner(rally: DetectedRally, nearName: String, farName: String): List<String> {
        fun side(pNear: Double) = if (pNear >= 0.5) {
            tr("detect.review.evidence.side", "percent" to percent(pNear), "name" to nearName)
        } else {
            tr("detect.review.evidence.side", "percent" to percent(1 - pNear), "name" to farName)
        }
        val evidence = rally.pBall
        val winner = rally.pNearWins ?: return emptyList()
        val lines = ArrayList<String>()
        fun text(p: Double?) = if (p == null || abs(p - 0.5) < 0.005) tr("detect.review.evidence.noEvidence") else side(p)
        if (evidence == null || abs(evidence - winner) < 1e-9) {
            lines += tr("detect.review.evidence.rally", "evidence" to text(winner))
            return lines
        }
        // Only the score decoder makes pNearWins other than pBall (lab CHAIN_DECODER=1, results before E142).
        lines += tr("detect.review.evidence.rallyDecoder", "evidence" to text(evidence), "decoder" to side(winner))
        if (abs(evidence - 0.5) >= 0.005 && (evidence > 0.5) != (winner > 0.5)) {
            lines += tr("detect.review.evidence.warnDecoder")
        }
        return lines
    }

    private fun percent(value: Double) = tr("detect.review.evidence.percent", "value" to (value * 100).roundToInt())

    private fun meters(value: Double) = tr("detect.review.evidence.meters", "value" to String.format(Locale.ROOT, "%.2f", value))

    private fun seconds(value: Double) = tr("detect.review.evidence.seconds", "value" to String.format(Locale.ROOT, "%.1f", value))

    private fun time(seconds: Double) = Timecode.format((seconds * 1000).toLong())

    /** The ball rule calls a ball that is lower than this over the net line "not over the net". */
    private const val LOW_NET_M = 0.85

    /** Stands for the time in the early-shot warning, so [isWarning] can find the parts of the text around the time. */
    private const val TIME_MARK = "\u0001"
}
