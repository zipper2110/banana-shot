package org.litvin.export.description

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.io.TempDir
import org.litvin.ExportPreset
import org.litvin.RenderJob
import org.litvin.export.ExportPlanner
import org.litvin.export.ExportRenderPlanRequest
import org.litvin.export.ExportResolution
import org.litvin.export.FileCompletedRendersRepository
import org.litvin.export.preview.ExportPreviewTimeline
import org.litvin.i18n.AppLanguage
import org.litvin.i18n.I18n
import org.litvin.i18n.Messages
import org.litvin.points.EdlV1
import org.litvin.points.PointV1
import org.litvin.scoring.MatchRulesV1
import org.litvin.scoring.MatchStructure
import org.litvin.scoring.Outcome
import org.litvin.scoring.ScoreV1
import org.litvin.scoring.ScoreboardSettingsV1
import org.litvin.scoring.Sport
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The text for the description of an exported video. */
class VideoDescriptionTest {
    @TempDir
    lateinit var dir: File

    @AfterEach
    fun restore() {
        I18n.install(Messages.english())
    }

    /** The winners of the points, for example "1111 2222". A space has no meaning. "-" is a point with no winner. */
    private fun match(
        winners: String,
        lengthMs: Int = 5_000,
        sport: Sport = Sport.TENNIS,
        rules: MatchRulesV1 = MatchRulesV1(),
        names: Pair<String, String> = "Ann" to "Ben",
        favorites: Set<Int> = emptySet(),
        title: String = "",
    ): Pair<EdlV1, ScoreV1> {
        val marks = winners.filterNot { it == ' ' }
        // The first point starts at 0:30, and a point starts each 20 seconds of the source.
        val points = marks.indices.map { PointV1(id = "p$it", startMs = 30_000 + it * 20_000, endMs = 30_000 + it * 20_000 + lengthMs, favorite = it in favorites) }
        val outcomes = marks.mapIndexed { index, mark ->
            "p$index" to when (mark) { '1' -> Outcome.P1; '2' -> Outcome.P2; else -> Outcome.NONE }
        }.toMap()
        val score = ScoreV1(
            outcomes = outcomes, rules = rules, sport = sport, player1Name = names.first, player2Name = names.second,
            scoreboard = ScoreboardSettingsV1(title = title),
        )
        return EdlV1(points = points) to score
    }

    private fun job(
        match: Pair<EdlV1, ScoreV1>,
        onlyPoints: Boolean = true,
        favorites: Boolean = false,
        cards: Boolean = false,
        separate: Boolean = false,
        language: AppLanguage = AppLanguage.SOURCE,
    ): RenderJob = ExportPlanner.buildRenderPlan(
        ExportRenderPlanRequest(
            manifest = null, sourcePath = "input.mp4", edl = match.first, score = match.second,
            preset = ExportPreset(id = "balanced", label = "Balanced"), resolution = ExportResolution("1080p", 1920, 1080),
            encoderLabel = "H.264 (libx264)", idleTrim = onlyPoints, favoriteOnly = favorites, includeScoreboard = true,
            outputPath = dir.resolve("out.mp4").path, includeStatsCard = cards, includeSetSummaries = cards,
            sourceDurationMs = SOURCE_MS, videoLanguage = language, separateVideos = separate,
        ),
    ).job

    private fun chapters(text: String) = text.lines().filter { it.matches(Regex("""\d+:\d\d.*""")) }

    @Test
    fun `a match gives the players, the title, the score, a chapter for each game, and the credit`() {
        val texts = job(match("1111 2222 11", title = "Friday league")).description!!

        assertEquals(
            """
            Ann vs Ben · Tennis
            Friday league
            Score: 1–1

            0:00 Set 1 · 0–0 · Game: Ann
            0:20 Set 1 · 1–0 · Game: Ben
            0:40 Set 1 · 1–1

            Made with BananaShot: https://banana-shot-editor.app/
            """.trimIndent(),
            texts.withResult,
        )
        assertEquals(
            """
            Ann vs Ben · Tennis
            Friday league

            0:00 Set 1 · Game 1
            0:20 Set 1 · Game 2
            0:40 Set 1 · Game 3

            Made with BananaShot: https://banana-shot-editor.app/
            """.trimIndent(),
            texts.withoutResult,
        )
    }

    @Test
    fun `a project without a score has one text with no score and no chapters`() {
        val texts = job(match("------------")).description!!

        assertEquals("Ann vs Ben · Tennis\n\nMade with BananaShot: https://banana-shot-editor.app/", texts.withResult)
        assertNull(texts.withoutResult)
    }

    @Test
    fun `default names do not show in the first line, but a chapter names the winner`() {
        val texts = job(match("1111 2222 1111", names = "Player 1" to "Jugador 2")).description!!

        assertEquals("Tennis", texts.withResult.lines().first())
        assertEquals("0:20 Set 1 · 1–0 · Game: Player 2", chapters(texts.withResult)[1])
    }

    @Test
    fun `one typed name shows with the default name of the other side`() {
        assertTrue(job(match("1111", names = "Ann" to "")).description!!.withResult.startsWith("Ann vs Player 2 · Tennis\n"))
    }

    @Test
    fun `a full video has the times of the source, and the first game starts at 0`() {
        val texts = job(match("1111 2222 1111"), onlyPoints = false).description!!

        // The games start at 0:30, 1:50 and 3:10 of the source.
        assertEquals(listOf("0:00", "1:50", "3:10"), chapters(texts.withResult).map { it.substringBefore(' ') })
    }

    @Test
    fun `only favorites has the games with a favorite, and the winner of the full game`() {
        // One favorite of 12 seconds in the games 1, 3 and 4. It is not the last point of the game.
        val texts = job(match("1111 2222 1111 2222", lengthMs = 12_000, favorites = setOf(1, 8, 13)), favorites = true).description!!

        assertEquals(
            listOf("0:00 Set 1 · 0–0 · Game: Ann", "0:12 Set 1 · 1–1 · Game: Ann", "0:24 Set 1 · 2–1 · Game: Ben"),
            chapters(texts.withResult),
        )
    }

    @Test
    fun `a set card moves the chapters after it`() {
        val job = job(match("1111 ".repeat(6) + "2222 2222"), cards = true)
        val cardMs = job.setSummaries.single().card.durationMs

        assertTrue(cardMs > 0)
        val secondSet = 6 * 4 * 5_000 + cardMs
        val clock = "${secondSet / 60_000}:${"%02d".format(java.util.Locale.ROOT, secondSet / 1000 % 60)}"
        assertEquals("$clock Set 2 · 0–0 · Game: Ben", chapters(job.description!!.withResult)[6])
        // The last chapter does not start in the card at the end of the match.
        val total = ExportPreviewTimeline.of(job, SOURCE_MS).durationMs
        assertEquals(secondSet + 2 * 20_000 + job.statsCard!!.durationMs, total)
    }

    @Test
    fun `short games share a chapter, and each chapter has 10 seconds`() {
        // Each game has 4 seconds in the video.
        val texts = job(match("1111 2222 1111 2222 1111 2222 1111 1111 1111", lengthMs = 1_000)).description!!

        assertEquals(
            listOf(
                "0:00 Set 1 · 0–0 · Games: Ann, Ben, Ann",
                "0:12 Set 1 · 2–1 · Games: Ben, Ann, Ben",
                "0:24 Set 1 · 3–3 · Games: Ann, Ann, Ann",
            ),
            chapters(texts.withResult),
        )
        assertEquals("0:12 Set 1 · Games 4, 5, 6", chapters(texts.withoutResult!!)[1])
    }

    @Test
    fun `a last chapter that is too short joins the chapter before it, also in the next set`() {
        val texts = job(match("1111 ".repeat(6) + "2", lengthMs = 5_000)).description!!

        assertEquals("1:40 Set 1 · 5–0 · Game: Ann", chapters(texts.withResult).last())
        assertEquals("1:40 Set 1 · Game 6, Set 2 · Game 1", chapters(texts.withoutResult!!).last())
    }

    @Test
    fun `less than three chapters give no chapters`() {
        assertEquals(emptyList(), chapters(job(match("1111 2222")).description!!.withResult))
    }

    @Test
    fun `separate videos have no chapters`() {
        val text = job(match("1111 2222 1111"), separate = true).description!!.withResult

        assertEquals(emptyList(), chapters(text))
        assertTrue("Score: 2–1" in text)
    }

    @Test
    fun `the points after the match belong to the last game`() {
        val rules = MatchRulesV1(bestOfSets = 1)
        val texts = job(match("1111 ".repeat(6) + "2222 2222", rules = rules)).description!!

        assertEquals(6, chapters(texts.withResult).size)
        assertEquals("1:40 Set 1 · 5–0 · Game: Ann", chapters(texts.withResult).last())
    }

    @Test
    fun `a set tiebreak has its winner`() {
        val texts = job(match("1111 2222 ".repeat(6) + "1111111 2222")).description!!

        assertEquals("4:00 Set 1 · 6–6 · Game: Ann", chapters(texts.withResult)[12])
        assertEquals("4:35 Set 2 · 0–0 · Game: Ben", chapters(texts.withResult)[13])
    }

    @Test
    fun `table tennis has a chapter for each game of the match`() {
        val rules = Sport.TABLE_TENNIS.let { MatchRulesV1(structure = MatchStructure.RALLY_GAMES, bestOfSets = 5, tiebreakPoints = 11) }
        val texts = job(match("1".repeat(11) + "2".repeat(11) + "1", lengthMs = 10_000, sport = Sport.TABLE_TENNIS, rules = rules)).description!!

        assertEquals(
            listOf("0:00 Game 1 · 0–0 · Won by: Ann", "1:50 Game 2 · 1–0 · Won by: Ben", "3:40 Game 3 · 1–1"),
            chapters(texts.withResult),
        )
        assertEquals(listOf("0:00 Game 1", "1:50 Game 2", "3:40 Game 3"), chapters(texts.withoutResult!!))
    }

    @Test
    fun `the text without the result has no score and no winner`() {
        val text = job(match("1111 2222 1111")).description!!.withoutResult!!

        assertFalse("–" in text)
        assertFalse("Game:" in text)
        assertFalse("Score" in text)
    }

    @Test
    fun `the texts have the video language`() {
        val text = job(match("1111 2222 1111"), language = AppLanguage.SPANISH_SPAIN).description!!.withResult

        assertEquals("0:20 Set 1 · 1–0 · Juego: Ben", chapters(text)[1])
        assertEquals("Hecho con BananaShot: https://banana-shot-editor.app/", text.lines().last())
    }

    @Test
    fun `the completed export keeps the texts`() {
        val job = job(match("1111 2222 1111"))
        val repository = FileCompletedRendersRepository(dir.resolve("completed.json"))

        repository.append(job)

        assertEquals(job.description, repository.loadAll().single().description)
    }

    private companion object {
        const val SOURCE_MS = 3_600_000L
    }
}
