package org.litvin.ui.flow.screens

import org.litvin.i18n.DisplayFormats
import org.litvin.i18n.tr
import org.litvin.points.EdlIO
import org.litvin.points.CommentV1
import org.litvin.scoring.Outcome
import org.litvin.scoring.ScoreIO
import org.litvin.shared.util.Timecode
import org.litvin.ui.commons.AppShortcut
import org.litvin.ui.commons.AppShortcuts
import java.nio.file.Path
import javax.swing.KeyStroke

internal class PointsScreen(application: ApplicationScreen) : UserFlowScreen(application) {
    fun open(): PointsScreen = apply { open("nav-points", "points-point-start") }

    fun assertReady() = assertVisible("points-point-start")

    /**
     * The dialog for a detection review that is not complete shows when the tab opens. "Dismiss" closes it, and the
     * line at the top of the points list shows the points that are not reviewed.
     */
    fun dismissReviewIncomplete(): PointsScreen = apply {
        assertVisible("review-incomplete-review")
        context.driver.click("review-incomplete-dismiss")
        // The line shows only after the dialog closed
        assertVisible("points-review-incomplete")
    }

    /** "Go to review" in the dialog for a detection review that is not complete. */
    fun goToReviewFromDialog(): PointsScreen = apply {
        assertVisible("review-incomplete-review")
        context.driver.click("review-incomplete-review")
    }

    /** Marks a point and ends it with the key of its outcome (Q, W, or E). The key also gives the outcome. */
    fun markScoredPoint(startMs: Long, endMs: Long, outcome: Outcome): PointsScreen = mark(
        startMs,
        endMs,
        when (outcome) {
            Outcome.P1 -> AppShortcuts.SCORE_PLAYER_1
            Outcome.NONE -> AppShortcuts.SCORE_NO_POINT
            Outcome.P2 -> AppShortcuts.SCORE_PLAYER_2
        },
    )

    fun assertOutcomePersisted(projectDirectory: Path, pointId: String, expected: Outcome) {
        application.eventually("outcome $expected for $pointId to be persisted") {
            val actual = ScoreIO.readForProjectDir(projectDirectory.toString()).outcomes[pointId]
            if (actual != expected) throw AssertionError("Persisted outcome for $pointId was $actual, expected $expected")
        }
    }

    private fun mark(startMs: Long, endMs: Long, endKey: AppShortcut): PointsScreen = apply {
        require(startMs >= 0) { "point start must not be negative" }
        require(endMs > startMs) { "point end must be after its start" }
        val player = context.mediaPlayers.players.firstOrNull()
            ?: error("Points media player has not been created")
        player.seek(startMs)
        application.eventually("points playhead to reach $startMs ms") {
            context.driver.requireText("points-current-time", formatTime(startMs))
        }
        context.driver.press(KeyStroke.getKeyStroke(AppShortcuts.POINT_START.keyStroke))
        player.seek(endMs)
        application.eventually("points playhead to reach $endMs ms") {
            context.driver.requireText("points-current-time", formatTime(endMs))
        }
        context.driver.press(KeyStroke.getKeyStroke(endKey.keyStroke))
    }

    fun assertPointCount(marked: Int, favorites: Int = 0, comments: Int = 0) {
        application.eventually("points point count to become $marked marked / $favorites favorite / $comments comments") {
            context.driver.requireText("points-point-count", countText(marked, "points.count.marked"))
            context.driver.requireText("points-favorite-count", countText(favorites, "points.count.favorites"))
            context.driver.requireText("points-comment-count", countText(comments, "points.count.comments"))
        }
    }

    fun assertPointPersisted(projectDirectory: Path, startMs: Long, endMs: Long) {
        application.eventually("point $startMs..$endMs to be persisted") {
            val points = EdlIO.readForProjectDir(projectDirectory.toString()).points
            if (points.none { point -> point.startMs.toLong() == startMs && point.endMs.toLong() == endMs }) {
                throw AssertionError("Persisted points were $points")
            }
        }
    }

    fun assertSinglePointPersisted(projectDirectory: Path, startMs: Long, endMs: Long): String {
        application.eventually("exactly one point $startMs..$endMs to be persisted") {
            val points = EdlIO.readForProjectDir(projectDirectory.toString()).points
            if (points.size != 1 || points.single().startMs.toLong() != startMs || points.single().endMs.toLong() != endMs) {
                throw AssertionError("Persisted points were $points")
            }
            if (points.single().id.isBlank()) throw AssertionError("Persisted point id was blank")
        }
        return EdlIO.readForProjectDir(projectDirectory.toString()).points.single().id
    }

    fun addComment(startMs: Long, durationSeconds: String, text: String): PointsScreen = apply {
        val player = context.mediaPlayers.players.firstOrNull()
            ?: error("Points media player has not been created")
        player.seek(startMs)
        application.eventually("points playhead to reach $startMs ms") {
            context.driver.requireText("points-current-time", formatTime(startMs))
        }
        context.driver.click("points-add-comment")
        context.driver.setText("points-comment-text", text)
        context.driver.setText("points-comment-start", formatInputTime(startMs))
        context.driver.setText("points-comment-duration", durationSeconds)
        context.driver.click("points-comment-save")
    }

    fun assertCommentPersisted(projectDirectory: Path, id: Int, startMs: Int, durationMs: Int, text: String, color: String) {
        application.eventually("comment #$id to persist") {
            val edl = EdlIO.readForProjectDir(projectDirectory.toString())
            val expected = CommentV1(id, startMs, durationMs, text, color)
            if (edl.comments.singleOrNull() != expected) {
                throw AssertionError("Persisted comments were ${edl.comments}; expected $expected")
            }
            if (edl.commentDefaults.colorHex != color) {
                throw AssertionError("Persisted default color was ${edl.commentDefaults.colorHex}; expected $color")
            }
        }
    }

    private fun formatTime(ms: Long): String = Timecode.format(ms)

    /** The text of a count label in the Points header, in the app language. */
    private fun countText(count: Int, nounKey: String): String =
        "${DisplayFormats.integer(count)} ${tr(nounKey, "count" to count)}"

    private fun formatInputTime(ms: Long): String {
        val hours = ms / 3_600_000L
        val minutes = (ms % 3_600_000L) / 60_000L
        val seconds = (ms % 60_000L) / 1_000L
        val milliseconds = ms % 1_000L
        return "%02d:%02d:%02d.%03d".format(hours, minutes, seconds, milliseconds)
    }
}
