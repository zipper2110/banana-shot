package org.litvin.ui.tabs.export

import org.litvin.export.ExportPointSummary
import org.litvin.ui.commons.Palette
import javax.swing.SwingUtilities
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ExportContentCardsTest {
    @Test
    fun `the Only points card names the points that overlap in yellow (the user, 2026-12-17)`() = SwingUtilities.invokeAndWait {
        val cards = ExportContentCards()
        val summary = ExportPointSummary(pointCount = 4, favoriteCount = 0, totalMs = 40_000, favoriteTotalMs = 0)
        cards.show(summary.copy(overlaps = listOf(1 to 2, 3 to 4)), 600_000)
        val run = cards.points.subText.runs.single()
        assertEquals("Some points overlap (1 and 2, 3 and 4). Each clip is complete, so the video shows the shared part two times.", run.text)
        assertEquals(Palette.YELLOW, run.color)
        cards.show(summary, 600_000)
        assertEquals("The marked points, without the time between them", cards.points.subText.runs.single().text)
    }
}
