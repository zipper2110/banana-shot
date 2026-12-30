package org.litvin.ui.tabs.points.detect

import org.litvin.i18n.DisplayFormats
import org.litvin.i18n.tr
import org.litvin.autodetect.DetectedRally
import kotlin.math.roundToInt

/**
 * The texts of the court panel of the review window (A82): the last event of the point before the play time, in plain
 * words, and the "2nd serve" chip.
 */
internal object ReviewEventText {
    val NEAR get() = tr("detect.shot.who.near")
    val FAR get() = tr("detect.shot.who.far")

    /**
     * The last event of the point at or before [timeMs], from the shots of the shot chain. A shot gives two events:
     * the hit (the first shot is the serve) and its end (the bounce or the net). Null: no shot started yet.
     * Example: "Far player (Anna) hit. The ball bounced in."
     */
    fun at(shots: List<ShotView>, timeMs: Long): String? {
        val shot = shots.lastOrNull { !it.afterPoint && it.startMs <= timeMs } ?: return null
        val speed = speedText(shot.kmh)?.let { tr("detect.event.speedPart", "speed" to it) }.orEmpty()
        val hit = if (shot.number == 1) tr("detect.event.served", "hitter" to hitter(shot), "speed" to speed)
        else tr("detect.event.hit", "hitter" to hitter(shot), "speed" to speed)
        val end = shot.endMs?.takeIf { it <= timeMs }?.let { endText(shot) }
        return if (end == null) hit else "$hit $end"
    }

    /**
     * The label of the last hit at or before [timeMs] (the release review, the user, 2026-12-30), for example
     * "Hit: Dima, 33 km/h". The first shot is the serve: "Serve: Dima, 120 km/h". Null: no shot started yet.
     */
    fun hitLabel(shots: List<ShotView>, timeMs: Long): String? {
        val shot = shots.lastOrNull { !it.afterPoint && it.startMs <= timeMs } ?: return null
        return hitLabel(shot)
    }

    /** The hit label of [shot]: the hitter in the shortest form, and the speed when it is valid. */
    fun hitLabel(shot: ShotView): String {
        val speed = speedText(shot.kmh)?.let { tr("detect.event.speedPart", "speed" to it) }.orEmpty()
        val value = shortHitter(shot) + speed
        return if (shot.number == 1) tr("detect.event.label.serve", "value" to value) else tr("detect.event.label.hit", "value" to value)
    }

    /**
     * The label of the last bounce (or net touch) at or before [timeMs], for example "Bounce: in". Null: no shot ended
     * yet, or the detection did not see the end.
     */
    fun bounceLabel(shots: List<ShotView>, timeMs: Long): String? =
        shots.lastOrNull { !it.afterPoint && it.endMs != null && it.endMs <= timeMs && shortEnd(it) != null }?.let(::bounceLabel)

    /** The bounce label of [shot], or null when the detection did not see its end. */
    fun bounceLabel(shot: ShotView): String? = shortEnd(shot)?.let { tr("detect.event.label.bounce", "value" to it) }

    /** The hitter in the shortest form: the player name, else the end of the court, else "A player". */
    private fun shortHitter(shot: ShotView): String {
        val name = shot.who.takeIf { shot.near != null && it != NEAR && it != FAR && it.isNotBlank() }
        return name ?: when (shot.near) {
            true -> NEAR
            false -> FAR
            null -> tr("detect.event.aPlayer")
        }
    }

    /** The end of [shot] in a few words, for example "out" or "in (predicted)". Null: not seen. */
    private fun shortEnd(shot: ShotView): String? {
        if (shot.playedOn) {
            val m = shot.outBy?.let { DisplayFormats.decimal(it, 1) } ?: return tr("detect.event.short.tooClosePlayedOn")
            return tr(if (shot.sureOut) "detect.event.short.outPlayedOn" else "detect.event.short.closeOutPlayedOn", "m" to m)
        }
        val text = when (shot.end) {
            "in" -> tr("detect.event.short.in")
            "out" -> tr("detect.event.short.out")
            "own" -> tr("detect.event.short.own")
            "net" -> tr("detect.event.short.net")
            "line" -> tr("detect.event.short.line")
            else -> return null
        }
        return if (shot.predicted) tr("detect.event.short.predicted", "end" to text) else text
    }

    /**
     * The ball speed as text, for example "72 km/h". Null for no speed, and for a speed under [MIN_KMH] or over
     * [MAX_KMH]: the accuracy of the speed is not measured yet (M6-I1).
     */
    fun speedText(kmh: Double?): String? {
        if (kmh == null || kmh.isNaN() || kmh < MIN_KMH || kmh > MAX_KMH) return null
        return tr("detect.event.kmh", "n" to kmh.roundToInt().toString())
    }

    const val MIN_KMH = 10.0
    const val MAX_KMH = 200.0

    /** The hitter: the end of the court, with the player name of the project when the detection knows the player. */
    fun hitter(shot: ShotView): String {
        val side = when (shot.near) {
            true -> NEAR
            false -> FAR
            null -> null
        }
        val name = shot.who.takeIf { side != null && it != NEAR && it != FAR && it.isNotBlank() }
        return when {
            side != null && name != null -> tr("detect.event.sideName", "side" to side, "name" to name)
            side != null -> side
            else -> tr("detect.event.aPlayer")
        }
    }

    /** The end of the shot in words. Null: the end was not seen and the flight gives no end. */
    fun endText(shot: ShotView): String? {
        if (shot.playedOn) {
            val m = shot.outBy?.let { DisplayFormats.decimal(it, 1) } ?: return tr("detect.event.tooClosePlayedOn")
            return tr(if (shot.sureOut) "detect.event.outPlayedOn" else "detect.event.closeOutPlayedOn", "m" to m)
        }
        val text = when (shot.end) {
            "in" -> tr("detect.event.in")
            "out" -> tr("detect.event.out")
            "own" -> tr("detect.event.own")
            "net" -> tr("detect.event.net")
            "line" -> tr("detect.event.line")
            else -> return null
        }
        return if (shot.predicted) tr("detect.event.ballPredicted", "end" to text) else tr("detect.event.ball", "end" to text)
    }

    /**
     * True when the point starts after a first-serve fault: the rally has a fault candidate (the fault field of the
     * shot chain) and the candidate is before the start of the rally. A gap alone is not a fault.
     */
    fun secondServe(rally: DetectedRally?): Boolean {
        val fault = rally?.fault ?: return false
        return fault.t < rally.start
    }

    /** The end of the first serve, when the detection saw it: for example "1st serve: net". Null: not seen. */
    fun firstServeEnd(rally: DetectedRally?): String? {
        if (!secondServe(rally)) return null
        val serve = rally?.fault?.chain?.shots?.firstOrNull() ?: return null
        val end = serve.end?.takeIf { it != "none" } ?: serve.predicted?.end
        return when (end) {
            "net" -> tr("detect.event.firstNet")
            "out" -> tr("detect.event.firstOut")
            else -> null
        }
    }
}
