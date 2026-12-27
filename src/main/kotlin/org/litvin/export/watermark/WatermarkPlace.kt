package org.litvin.export.watermark

import org.litvin.AssOverlayWriter
import org.litvin.CommentOverlaySpan
import org.litvin.OverlaySpan
import org.litvin.export.ExportReplay
import org.litvin.export.ExportTrim
import org.litvin.export.comments.CommentAss
import org.litvin.points.PointV1
import org.litvin.scoring.ScoreboardPosition
import org.litvin.scoring.ScoreboardSettingsV1
import java.awt.geom.Rectangle2D

/** Selects the exports with a watermark, and its corner (B-101). */
object WatermarkPlace {
    /** The corners in the order of preference. */
    private val CORNERS = listOf(
        ScoreboardPosition.BOTTOM_RIGHT, ScoreboardPosition.BOTTOM_LEFT, ScoreboardPosition.TOP_RIGHT, ScoreboardPosition.TOP_LEFT,
    )

    /** A comment that covers the corner for this part of the video, or longer, moves the watermark to a different corner. */
    private const val COMMENT_SHARE = 0.5

    /** The number of scoreboards that the search looks at. The board becomes wider with each set. */
    private const val BOARD_SAMPLES = 12

    /**
     * True when the automatic detection made a point of the video. [points] are the exported points. A full video also has
     * the points outside its [trim]; these do not count.
     */
    fun hasDetectedPoint(points: List<PointV1>, trim: ExportTrim? = null): Boolean = points.any { point ->
        point.auto != null &&
            (trim == null || (point.endMs > trim.startMs && (trim.endMs == null || point.startMs < trim.endMs)))
    }

    /** The scoreboard settings of a video with the watermark: the name of the app does not show two times. */
    fun boardSettings(settings: ScoreboardSettingsV1): ScoreboardSettingsV1 = settings.copy(showAppCredit = false)

    /**
     * The first free corner in a video of [width] x [height]: the bottom right corner, if the scoreboard, a comment that
     * is there most of the time, or the badge of a replay does not use it. With no free corner, it is also the bottom
     * right corner.
     */
    fun corner(
        boards: List<OverlaySpan>,
        settings: ScoreboardSettingsV1,
        comments: List<CommentOverlaySpan>,
        replays: List<ExportReplay>,
        videoMs: Long?,
        width: Int,
        height: Int,
    ): ScoreboardPosition {
        val frameWidth = width.toDouble()
        val frameHeight = height.toDouble()
        val boardBoxes = samples(boards).map { AssOverlayWriter.scoreboardBox(it, boardSettings(settings), frameWidth, frameHeight) }
        val commentBoxes = comments.mapNotNull { comment -> commentBox(comment, frameWidth, frameHeight)?.let { it to comment.endMs - comment.startMs } }
        return CORNERS.firstOrNull { corner ->
            val mark = WatermarkAss.box(corner, frameWidth, frameHeight)
            val coveredMs = commentBoxes.filter { (box, _) -> box.intersects(mark) }.sumOf { (_, ms) -> ms }
            boardBoxes.none { it.intersects(mark) } &&
                (videoMs == null || coveredMs < videoMs * COMMENT_SHARE) &&
                (corner != ScoreboardPosition.TOP_RIGHT || replays.none { !it.badgeText.isNullOrBlank() })
        } ?: ScoreboardPosition.BOTTOM_RIGHT
    }

    /** Some of [spans] at equal distances, with the last one. */
    private fun samples(spans: List<OverlaySpan>): List<OverlaySpan> {
        if (spans.size <= BOARD_SAMPLES) return spans
        return (1..BOARD_SAMPLES).map { spans[it * spans.size / BOARD_SAMPLES - 1] }
    }

    private fun commentBox(comment: CommentOverlaySpan, width: Double, height: Double): Rectangle2D.Double? = CommentAss.placement(
        comment.text, 0.0, 0.0, width, height, comment.style, comment.position, comment.sizePercent, comment.rotationDeg,
    )?.box
}
