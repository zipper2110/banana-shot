package org.litvin.export.description

import org.litvin.AppInfo
import org.litvin.RenderJob
import org.litvin.export.preview.ExportPreviewTimeline
import org.litvin.i18n.tr
import org.litvin.points.EdlV1
import org.litvin.scoring.MatchStructure
import org.litvin.scoring.ScoreV1
import org.litvin.scoring.ScoringEngine
import org.litvin.scoring.Sport
import org.litvin.stats.StatsReport
import java.util.Locale

/**
 * The texts for the description of an exported video, for example on YouTube. The user copies one of them from the
 * Export tab. [withResult] has the score and the winner of each game. [withoutResult] has only the numbers of the sets
 * and the games, so that it does not tell the result. It is null when the project has no score.
 */
data class VideoDescriptionTexts(val withResult: String, val withoutResult: String? = null)

/**
 * Makes the [VideoDescriptionTexts] of an export.
 *
 * A text has the facts that the project has: the players, the title of the scoreboard, the score, and one chapter for
 * each game. The last line is the credit with the link to the site. A fact that the project does not have is not there.
 *
 * [ExportPlanner][org.litvin.export.ExportPlanner] makes the texts when the user queues the export, in the video
 * language. Thus the names, the score, and the times are those of the video, also after a later change of the project.
 */
object VideoDescription {
    fun of(job: RenderJob, edl: EdlV1?, score: ScoreV1, sourceDurationMs: Long?): VideoDescriptionTexts {
        val report = edl?.let { runCatching { StatsReport.build(it, score) }.getOrNull() }?.takeIf { it.hasScoredPoints }
            ?: return VideoDescriptionTexts(text(facts(score), emptyList()))
        // In an export of separate videos, no file has the times of the full export.
        val chapters = if (job.separateVideos != null) emptyList() else VideoChapters.of(report, ExportPreviewTimeline.of(job, sourceDurationMs))
        val result = tr("description.score", "score" to report.setScores().joinToString(" ") { it.replace('-', '–') })
        fun lines(title: (VideoChapter) -> String) = chapters.map { "${clock(it.startMs)} ${title(it)}" }
        return VideoDescriptionTexts(
            withResult = text(facts(score) + result, lines { titleWithResult(it, score) }),
            withoutResult = text(facts(score), lines { titleWithoutResult(it, score) }),
        )
    }

    private fun facts(score: ScoreV1): List<String> =
        listOfNotNull(headline(score), score.scoreboard.title.trim().takeUnless { score.scoreboard.hasDefaultTitle() })

    private fun text(facts: List<String>, chapters: List<String>): String =
        listOf(facts, chapters, listOf(tr("description.credit", "link" to AppInfo.WEBSITE)))
            .filter { it.isNotEmpty() }
            .joinToString("\n\n") { it.joinToString("\n") }

    /** "Ann vs Ben · Tennis", or only the sport when the user typed no name. */
    private fun headline(score: ScoreV1): String {
        val named = isTyped(score.player1Name, 1) || isTyped(score.player2Name, 2)
        if (!named) return score.sport.title
        return tr("description.players", "player1" to sideName(score, 1), "player2" to sideName(score, 2), "sport" to score.sport.title)
    }

    private fun isTyped(name: String, side: Int): Boolean =
        name.isNotBlank() && Sport.entries.none { name.trim() in it.defaultSideNames(side) }

    private fun sideName(score: ScoreV1, side: Int): String =
        score.sport.videoSideName(if (side == 1) score.player1Name else score.player2Name, side).trim()

    /**
     * "Set 1 · 2–1 · Game: Ann": the score at the start of the game and the side that wins it. The score has an en dash:
     * YouTube can read "2:1" as a time.
     */
    private fun titleWithResult(chapter: VideoChapter, score: ScoreV1): String {
        val before = chapter.games.first().before
        val winners = chapter.games.mapNotNull { it.winner }
        val names = winners.joinToString(", ") { sideName(score, it) }
        val parts = when (score.rules.structure) {
            // A table tennis game is an engine set.
            MatchStructure.RALLY_GAMES -> listOf(
                tr("share.game", "number" to before.setNumber),
                "${before.setsP1}–${before.setsP2}",
                if (winners.isEmpty()) null else tr("description.wonBy", "names" to names),
            )
            else -> listOf(
                if (score.rules.structure == MatchStructure.GAMES_ONLY) null else tr("override.set", "number" to before.setNumber),
                "${before.gamesP1}–${before.gamesP2}",
                if (winners.isEmpty()) null else tr("description.gameWon", "count" to winners.size, "names" to names),
            )
        }
        return parts.filterNotNull().joinToString(" · ")
    }

    /** "Set 1 · Game 4", or "Set 1 · Games 4, 5" for games that share a chapter. */
    private fun titleWithoutResult(chapter: VideoChapter, score: ScoreV1): String {
        val states = chapter.games.map { it.before }
        if (score.rules.structure == MatchStructure.RALLY_GAMES) {
            return tr("share.game", "number" to states.joinToString(", ") { it.setNumber.toString() })
        }
        return states.groupBy { it.setNumber }.map { (set, games) ->
            val numbers = games.joinToString(", ") { (it.gamesP1 + it.gamesP2 + 1).toString() }
            listOfNotNull(
                if (score.rules.structure == MatchStructure.GAMES_ONLY) null else tr("override.set", "number" to set),
                tr("description.games", "count" to games.size, "numbers" to numbers),
            ).joinToString(" · ")
        }.joinToString(", ")
    }

    private val ScoringEngine.MatchState.setNumber: Int get() = setsP1 + setsP2 + 1

    /** "2:05" or "1:02:05". The time rounds down, so that the chapter does not start after the game. */
    private fun clock(ms: Long): String {
        val seconds = ms / 1000
        val h = seconds / 3600
        val m = seconds % 3600 / 60
        val s = seconds % 60
        return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s) else String.format(Locale.ROOT, "%d:%02d", m, s)
    }
}

/** A game in a chapter: the score [before] it, and its [winner] (1 or 2), or null when nobody has won it yet. */
data class ChapterGame(val before: ScoringEngine.MatchState, val winner: Int?)

/** A chapter of the exported video, with one or more games. [startMs] is the time in the exported video. */
data class VideoChapter(val startMs: Long, val games: List<ChapterGame>)

/**
 * The chapters of an exported video: one for each game that the video shows.
 *
 * YouTube shows chapters only when the first one starts at 0:00, there are at least three, and each one has at least
 * 10 seconds (https://support.google.com/youtube/answer/9884579, read on 2026-12-29). A game that is too short joins the
 * game after it, and the last one joins the game before it. With less than three chapters, the result is empty.
 */
object VideoChapters {
    const val MIN_CHAPTERS = 3
    const val MIN_LENGTH_MS = 10_000L

    fun of(report: StatsReport, timeline: ExportPreviewTimeline): List<VideoChapter> {
        val videos = timeline.items.filterIsInstance<ExportPreviewTimeline.Video>()
        val games = games(report.timeline).mapNotNull { game ->
            val startMs = game.points.firstNotNullOfOrNull { index -> outputStart(videos, report, index) } ?: return@mapNotNull null
            val after = report.timeline.statesAfterPoint[game.points.last]
            // The winner of a match tiebreak or of a table tennis game gets a set, not a game.
            VideoChapter(startMs, listOf(ChapterGame(game.before, after.lastGameWonBy ?: after.lastSetWonBy)))
        }
        val chapters = mutableListOf<VideoChapter>()
        for (game in games) {
            val last = chapters.lastOrNull()
            when {
                // The part before the first point belongs to the first game.
                last == null -> chapters += game.copy(startMs = 0L)
                game.startMs - last.startMs < MIN_LENGTH_MS -> chapters.join(game)
                else -> chapters += game
            }
        }
        if (chapters.size > 1 && timeline.durationMs - chapters.last().startMs < MIN_LENGTH_MS) chapters.join(chapters.removeLast())
        return chapters.takeIf { it.size >= MIN_CHAPTERS }.orEmpty()
    }

    /** Adds [game] to the last chapter. */
    private fun MutableList<VideoChapter>.join(game: VideoChapter) {
        this[lastIndex] = last().let { it.copy(games = it.games + game.games) }
    }

    /** The points of one game, and the score before its first point. */
    private class Game(val points: IntRange, val before: ScoringEngine.MatchState)

    /** A game starts when the sets or the games of the score change. The points after the match belong to the last game. */
    private fun games(timeline: ScoringEngine.Timeline): List<Game> {
        val games = mutableListOf<Game>()
        for (index in timeline.statesAfterPoint.indices) {
            val before = timeline.stateBefore(index)
            if (before.matchEnded) break
            val last = games.lastOrNull()
            if (last != null && last.before.sameGame(before)) {
                games[games.lastIndex] = Game(last.points.first..index, last.before)
            } else {
                games += Game(index..index, before)
            }
        }
        return games
    }

    private fun ScoringEngine.MatchState.sameGame(other: ScoringEngine.MatchState) =
        setsP1 == other.setsP1 && setsP2 == other.setsP2 && gamesP1 == other.gamesP1 && gamesP2 == other.gamesP2

    /** The start of the point at [index] in the exported video, or null when the video does not show the point. */
    private fun outputStart(videos: List<ExportPreviewTimeline.Video>, report: StatsReport, index: Int): Long? {
        val point = report.points[index]
        val video = videos.firstOrNull { video ->
            if (video.pointId != null) video.pointId == point.id else point.startMs < video.sourceEndMs && point.endMs > video.sourceStartMs
        }
        return video?.outMsAt(point.startMs.toLong())
    }
}
