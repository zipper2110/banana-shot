package org.litvin.export.watermark

import org.litvin.CommentOverlaySpan
import org.litvin.OverlaySpan
import org.litvin.scoring.ScoreboardPosition
import org.litvin.scoring.ScoreboardSettingsV1
import java.awt.geom.Rectangle2D

/**
 * The watermark in a preview of the source video (B-101): the Points tab, the review of the detection and the scoreboard
 * settings. The corner and the look are those of a full video export. It is always open: only an exported video has the
 * animation at its start.
 *
 * [content] gives the present content of the project, or null when the video has no watermark. The review calls it for each
 * time of the player, so it must be fast.
 */
class WatermarkPreview(private val content: () -> Content?) {
    /** What the corner depends on. [videoMs] is the length of the source, or null when it is not known. */
    data class Content(
        val boards: List<OverlaySpan>,
        val settings: ScoreboardSettingsV1,
        val videoMs: Long?,
        val hasReplayBadge: Boolean,
        /** The comments in source time. Only a search of the corner reads them. */
        val comments: () -> List<CommentOverlaySpan> = { emptyList() },
    )

    private data class CornerKey(
        val boards: List<OverlaySpan>,
        val settings: ScoreboardSettingsV1,
        val videoMs: Long?,
        val hasReplayBadge: Boolean,
        val comments: List<CommentOverlaySpan>,
        val width: Int,
        val height: Int,
    )

    private var lastCorner: Pair<CornerKey, ScoreboardPosition>? = null

    /** True when the video has the watermark. */
    val isShown: Boolean get() = content() != null

    /** The corner in a video of [width] x [height], or null when the video has no watermark. */
    fun corner(width: Int, height: Int): ScoreboardPosition? {
        val now = content() ?: return null
        val key = CornerKey(now.boards, now.settings, now.videoMs, now.hasReplayBadge, now.comments(), width, height)
        lastCorner?.let { (last, corner) -> if (last == key) return corner }
        val corner = WatermarkPlace.corner(key.boards, key.settings, key.comments, key.hasReplayBadge, key.videoMs, width, height)
        lastCorner = key to corner
        return corner
    }

    /** The place of the watermark in the video [area], or null when the video has no watermark. */
    fun box(area: Rectangle2D.Double): Rectangle2D.Double? = corner(area.width.toInt(), area.height.toInt())?.let { corner ->
        WatermarkAss.box(corner, area.width, area.height).also { it.x += area.x; it.y += area.y }
    }

    /** The ASS events in the video [area]. The list is empty when the video has no watermark. */
    fun events(area: Rectangle2D.Double): List<String> {
        val corner = corner(area.width.toInt(), area.height.toInt()) ?: return emptyList()
        return WatermarkAss.events(corner, 1.0, 1.0, area.x, area.y, area.width, area.height)
    }
}
