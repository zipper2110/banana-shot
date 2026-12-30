package org.litvin.stats

import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoreV1
import org.litvin.scoring.Sport
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class StatsIOTest {
    private val dir = Files.createTempDirectory("stats-io-").toFile()

    @AfterTest
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun aProjectWithoutFilesGetsTheTennisLimits() {
        val settings = StatsIO.readForProjectDir(dir.absolutePath)

        assertEquals(10, settings.shortPointMaxSeconds)
        assertEquals(13, settings.longPointMinSeconds)
    }

    @Test
    fun aPadelProjectWithoutStatsFileGetsThePadelLimits() {
        ScoreIO.writeForProjectDir(dir.absolutePath, ScoreV1(sport = Sport.PADEL))

        val settings = StatsIO.readForProjectDir(dir.absolutePath)

        assertEquals(12, settings.shortPointMaxSeconds)
        assertEquals(18, settings.longPointMinSeconds)
    }

    @Test
    fun theSavedLimitsStayAfterAChangeOfTheSport() {
        ScoreIO.writeForProjectDir(dir.absolutePath, ScoreV1(sport = Sport.PADEL))
        StatsIO.writeForProjectDir(dir.absolutePath, StatsSettingsV1(shortPointMaxSeconds = 7, longPointMinSeconds = 20))
        ScoreIO.writeForProjectDir(dir.absolutePath, ScoreV1(sport = Sport.TENNIS))

        val settings = StatsIO.readForProjectDir(dir.absolutePath)

        assertEquals(7, settings.shortPointMaxSeconds)
        assertEquals(20, settings.longPointMinSeconds)
    }

    @Test
    fun theOldDeucePointsKeyBecomesTheDeuceGamesKey() {
        StatsIO.writeForProjectDir(dir.absolutePath, StatsSettingsV1(videoStats = listOf("points_won", "deuce_points_won")))

        val settings = StatsIO.readForProjectDir(dir.absolutePath)

        assertEquals(listOf("points_won", "deuce_games_won"), settings.videoStats)
        assertEquals(true, settings.inVideo(MatchStat.DEUCE_GAMES_WON))
    }

    @Test
    fun anOldFileHasNoMapsAndKeepsItsRows() {
        java.io.File(dir, "stats.json").writeText("""{"version":1,"videoStats":["points_won","aces"],"shortPointMaxSeconds":9}""")

        val settings = StatsIO.readForProjectDir(dir.absolutePath)

        assertEquals(emptyList(), settings.videoMaps)
        assertEquals(listOf("points_won", "aces"), settings.videoStats)
        assertEquals(9, settings.shortPointMaxSeconds)
    }

    @Test
    fun theMapsInTheVideoAreSavedAndUnknownMapKeysStay() {
        val settings = StatsSettingsV1(videoMaps = listOf("heat_map_of_a_newer_app"))
            .withInVideo(CardMap.POSITIONS, true)
            .withInVideo(CardMap.SERVE, true)
            .withInVideo(CardMap.POSITIONS, false)
        StatsIO.writeForProjectDir(dir.absolutePath, settings)

        val read = StatsIO.readForProjectDir(dir.absolutePath)

        assertEquals(listOf("serve_direction", "heat_map_of_a_newer_app"), read.videoMaps)
        assertEquals(true, read.inVideo(CardMap.SERVE))
        assertEquals(false, read.inVideo(CardMap.POSITIONS))
        assertEquals(settings.videoStats, read.videoStats)
    }
}
