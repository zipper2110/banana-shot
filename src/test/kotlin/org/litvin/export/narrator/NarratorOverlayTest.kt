package org.litvin.export.narrator

import org.litvin.AssOverlayWriter
import org.litvin.OverlaySpan
import org.litvin.export.SavedRenderQueue
import org.litvin.narration.NarrationCue
import org.litvin.narration.NarrationLine
import org.litvin.narration.NarrationPlace
import org.litvin.scoring.NarratorLevel
import org.litvin.scoring.NarratorPopupStyle
import org.litvin.scoring.NarratorTagStyle
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoreboardPosition
import org.litvin.scoring.ScoreboardSettingsV1
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The narrator in the export file and in the saved settings (B-71). */
class NarratorOverlayTest {
    private val tag = NarrationCue(NarrationPlace.TAG, NarrationLine("BREAK POINT", "2", player = 2), 0, 4_500)
    private val popup = NarrationCue(NarrationPlace.POPUP, NarrationLine("5 points in a row", "5", "Maria", 2), 300, 4_300)
    private val plain = OverlaySpan(
        10_000, 20_000, "", p1Name = "Anna", p2Name = "Maria", p1Pts = 2, p2Pts = 3, gamesP1 = 3, gamesP2 = 4, server = 1,
    )
    private val span = plain.copy(narration = listOf(tag, popup))

    private fun ass(span: OverlaySpan, settings: ScoreboardSettingsV1): List<String> {
        val file = File.createTempFile("narrator", ".ass")
        return try {
            AssOverlayWriter.write(file, listOf(span), 1920, 1080, settings)
            file.readLines().filter { it.startsWith("Dialogue:") }
        } finally {
            file.delete()
        }
    }

    @Test
    fun `the tag and the pop-up have their own times in the export file`() {
        for (style in NarratorTagStyle.entries) for (popupStyle in NarratorPopupStyle.entries) {
            val lines = ass(span, ScoreboardSettingsV1(narratorTag = style, narratorPopup = popupStyle))
            val text = lines.single { "BREAK POINT" in it }
            assertTrue(",0:00:10.00,0:00:14.50," in text, text)
            assertTrue("\\fad(" in text, text)
            val row = lines.single { "points in a row" in it }
            assertTrue(row.startsWith("Dialogue: 95"), row)
            assertTrue(",0:00:10.30,0:00:14.30," in row, row)
            // After the tag, the board goes on without it.
            assertTrue(lines.any { ",0:00:14.50,0:00:20.00," in it && "ANNA" in it })
        }
    }

    @Test
    fun `the board does not move when the tag comes`() {
        for (position in ScoreboardPosition.entries) for (style in NarratorTagStyle.entries) {
            val settings = ScoreboardSettingsV1(position = position, narratorTag = style)
            val names = ass(span, settings).filter { it.endsWith("ANNA") }.map { it.substringAfter("\\pos(").substringBefore(')') }
            assertEquals(2, names.size)
            assertEquals(names[0], names[1], "$position $style")
        }
    }

    @Test
    fun `the preview has no movement at the end of the animation`() {
        val settings = ScoreboardSettingsV1()
        val still = AssOverlayWriter.popupEvents(span, popup, settings, 0.0, 0.0, 1920.0, 1080.0, null)
        assertEquals(still, AssOverlayWriter.popupEvents(span, popup, settings, 0.0, 0.0, 1920.0, 1080.0, popup.clockAt(2_000)))
        assertTrue(still != AssOverlayWriter.popupEvents(span, popup, settings, 0.0, 0.0, 1920.0, 1080.0, popup.clockAt(400)))
    }

    @Test
    fun `a saved export job keeps the lines, and a job without them has no narrator`() {
        val mapper = SavedRenderQueue.mapper
        assertEquals(span, mapper.readValue(mapper.writeValueAsString(span), OverlaySpan::class.java))
        assertEquals(plain, mapper.readValue("""{"startMs":10000,"endMs":20000,"text":"","p1Name":"Anna","p2Name":"Maria","p1Pts":2,"p2Pts":3,"gamesP1":3,"gamesP2":4,"server":1}""", OverlaySpan::class.java))
    }

    @Test
    fun `the settings file keeps the narrator, and an older file has no narrator`() {
        val settings = ScoreboardSettingsV1(
            narratorLevel = NarratorLevel.PRO, narratorTag = NarratorTagStyle.FLAG, narratorPopup = NarratorPopupStyle.NUMBER_CARD,
        )
        assertEquals(settings, ScoreIO.scoreboardFromJson(ScoreIO.scoreboardToJson(settings)))
        val old = assertNotNull(ScoreIO.scoreboardFromJson("""{"style":"STADIUM"}"""))
        assertEquals(NarratorLevel.OFF, old.narratorLevel)
        // A value of a newer build.
        assertEquals(NarratorLevel.OFF, ScoreIO.scoreboardFromJson("""{"narratorLevel":"GURU"}""")?.narratorLevel)
    }
}
