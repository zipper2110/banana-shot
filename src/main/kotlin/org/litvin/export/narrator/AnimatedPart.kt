package org.litvin.export.narrator

import org.litvin.export.scoreboard.BoardPlacement
import org.litvin.export.scoreboard.SceneItem
import org.litvin.export.scoreboard.ScenePoint
import org.litvin.export.scoreboard.ScoreboardAss
import org.litvin.export.scoreboard.ScoreboardScene
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** A rectangle in the units of a scene. */
data class PartRect(val x: Double, val y: Double, val width: Double, val height: Double) {
    fun moved(dx: Double, dy: Double) = copy(x = x + dx, y = y + dy)
}

/**
 * How a part of the narrator comes in and goes away (B-71). libass can play all of it, so the export needs no frames:
 * - the part moves from ([dx], [dy]) to its place in [moveMs],
 * - only the area [clip] shows the part. With [wipeMs], the area opens from the left to the right, after [wipeDelayMs],
 * - the labels grow from the size [popFrom] in [popMs], after [popDelayMs],
 * - the part fades in and fades out.
 */
data class PartMotion(
    val dx: Double = 0.0,
    val dy: Double = 0.0,
    val moveMs: Long = 0,
    val clip: PartRect? = null,
    val wipeDelayMs: Long = 0,
    val wipeMs: Long = 0,
    val popFrom: Double = 1.0,
    val popDelayMs: Long = 0,
    val popMs: Long = 0,
    val fadeInMs: Long = 0,
    val fadeOutMs: Long = FADE_OUT_MS,
) {
    private val inMs get() = maxOf(moveMs, wipeDelayMs + wipeMs, popDelayMs + popMs, fadeInMs)

    /** True when the part moves, grows or fades at the time of [clock]. */
    fun isMoving(clock: MotionClock): Boolean {
        val elapsed = clock.elapsedMs ?: return false
        return (clock.enters && elapsed < inMs) || (clock.leaves && clock.durationMs - elapsed < fadeOutMs)
    }

    /** The state of the part at the time of [clock]. A null clock gives the part at its place. */
    fun at(clock: MotionClock?): PartState {
        val elapsed = clock?.elapsedMs ?: return PartState(0.0, 0.0, null, 1.0, 1.0)
        fun share(delayMs: Long, lengthMs: Long): Double =
            if (!clock.enters || lengthMs <= 0) 1.0 else ((elapsed - delayMs).toDouble() / lengthMs).coerceIn(0.0, 1.0)

        val rest = 1.0 - share(0, moveMs)
        val open = share(wipeDelayMs, wipeMs)
        val area = clip?.takeIf { clock.enters && elapsed < inMs }?.let { it.copy(width = it.width * open) }
        val fadeOut = if (clock.leaves && fadeOutMs > 0) ((clock.durationMs - elapsed).toDouble() / fadeOutMs).coerceIn(0.0, 1.0) else 1.0
        val pop = popFrom + (1.0 - popFrom) * share(popDelayMs, popMs)
        return PartState(dx * rest, dy * rest, area, minOf(share(0, fadeInMs), fadeOut), pop)
    }

    companion object {
        const val FADE_OUT_MS = 250L
    }
}

/** The state of an [AnimatedPart] at one time. A null [clip] shows all of the part. */
data class PartState(val dx: Double, val dy: Double, val clip: PartRect?, val opacity: Double, val pop: Double)

/**
 * The time of an animation. [elapsedMs] is null for the events of the export file: libass then plays the animation with
 * the times of the event. [enters] is false when the part is on screen before, and [leaves] when it stays on screen.
 */
data class MotionClock(val elapsedMs: Long?, val durationMs: Long, val enters: Boolean = true, val leaves: Boolean = true)

/** Items that move together. */
data class AnimatedPart(val items: List<SceneItem>, val motion: PartMotion) {
    fun moved(dx: Double, dy: Double) =
        if (dx == 0.0 && dy == 0.0) this else AnimatedPart(items.map { it.moved(dx, dy) }, motion.copy(clip = motion.clip?.moved(dx, dy)))
}

/** The item at a different place. */
internal fun SceneItem.moved(dx: Double, dy: Double): SceneItem {
    if (dx == 0.0 && dy == 0.0) return this
    return when (this) {
        is SceneItem.Box -> copy(x = x + dx, y = y + dy)
        is SceneItem.Label -> copy(x = x + dx, y = y + dy)
        is SceneItem.Polygon -> copy(points = points.map { ScenePoint(it.x + dx, it.y + dy) })
        is SceneItem.Polyline -> copy(points = points.map { ScenePoint(it.x + dx, it.y + dy) })
    }
}

/** Writes an [AnimatedPart] as ASS event texts, for the export file and for the mpv `osd-overlay` of the previews. */
object AnimatedPartAss {
    private val POSITION = Regex("""\\pos\((-?[\d.]+),(-?[\d.]+)\)""")

    /**
     * The events of [part]. A null [clock] shows the part at its place. A clock with a time shows the state of that
     * time, because an `osd-overlay` has no event times.
     */
    fun events(part: AnimatedPart, placement: BoardPlacement, clock: MotionClock?): List<String> {
        val texts = ScoreboardAss.events(ScoreboardScene(0.0, 0.0, part.items), placement)
        return when {
            clock == null -> texts
            clock.elapsedMs == null -> texts.map { timed(it, part.motion, placement, clock) }
            else -> texts.map { frozen(it, part.motion.at(clock), placement) }
        }
    }

    private fun timed(text: String, motion: PartMotion, placement: BoardPlacement, clock: MotionClock): String {
        val scale = placement.scale
        val prefix = StringBuilder()
        var event = text
        if (clock.enters) {
            motion.clip?.let { area ->
                val full = clipTag(area, placement)
                prefix.append(
                    if (motion.wipeMs > 0) {
                        "${clipTag(area.copy(width = 0.0), placement)}\\t(${motion.wipeDelayMs},${motion.wipeDelayMs + motion.wipeMs},$full)"
                    } else {
                        full
                    },
                )
            }
            if (motion.moveMs > 0) {
                event = POSITION.replace(event) { match ->
                    val x = match.groupValues[1].toDouble()
                    val y = match.groupValues[2].toDouble()
                    "\\move(${fmt(x + motion.dx * scale)},${fmt(y + motion.dy * scale)},${fmt(x)},${fmt(y)},0,${motion.moveMs})"
                }
            }
            if (motion.popMs > 0) {
                val from = (motion.popFrom * 100).roundToInt()
                event = withTags(event, "\\fscx$from\\fscy$from\\t(${motion.popDelayMs},${motion.popDelayMs + motion.popMs},\\fscx100\\fscy100)")
            }
        }
        val fadeIn = if (clock.enters) motion.fadeInMs else 0L
        val fadeOut = if (clock.leaves) motion.fadeOutMs else 0L
        if (fadeIn > 0 || fadeOut > 0) prefix.append("\\fad($fadeIn,$fadeOut)")
        return if (prefix.isEmpty()) event else "{$prefix}$event"
    }

    private fun frozen(text: String, state: PartState, placement: BoardPlacement): String {
        val scale = placement.scale
        val prefix = StringBuilder()
        var event = text
        state.clip?.let { prefix.append(clipTag(it, placement)) }
        if (state.dx != 0.0 || state.dy != 0.0) {
            event = POSITION.replace(event) { match ->
                "\\pos(${fmt(match.groupValues[1].toDouble() + state.dx * scale)},${fmt(match.groupValues[2].toDouble() + state.dy * scale)})"
            }
        }
        if (state.pop != 1.0) {
            val size = (state.pop * 100).roundToInt()
            event = withTags(event, "\\fscx$size\\fscy$size")
        }
        if (state.opacity < 1.0) {
            val alpha = ((1.0 - state.opacity) * 255).roundToInt().coerceIn(0, 255)
            prefix.append("\\fade($alpha,$alpha,$alpha,0,0,0,0)")
        }
        return if (prefix.isEmpty()) event else "{$prefix}$event"
    }

    /** [tags] after the first tag block of [event], because that block sets the size to 100 %. */
    private fun withTags(event: String, tags: String): String {
        val end = event.indexOf('}')
        return if (end < 0) event else event.substring(0, end) + tags + event.substring(end)
    }

    /** libass reads the corners of a clip area as whole numbers. */
    private fun clipTag(area: PartRect, placement: BoardPlacement): String {
        val left = floor(placement.x + area.x * placement.scale).toInt()
        val top = floor(placement.y + area.y * placement.scale).toInt()
        val right = if (area.width <= 0.0) left else ceil(placement.x + (area.x + area.width) * placement.scale).toInt()
        val bottom = ceil(placement.y + (area.y + area.height) * placement.scale).toInt()
        return "\\clip($left,$top,$right,$bottom)"
    }

    private fun fmt(value: Double): String = String.format(Locale.ROOT, "%.2f", value)
}
