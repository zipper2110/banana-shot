package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.litvin.i18n.AppLanguage
import org.litvin.i18n.I18n
import org.litvin.i18n.Messages
import kotlin.test.assertTrue

/**
 * The user (2026-12-18): the review list gets the smallest width where its rows fit, and the video gets the rest. The
 * side panel was 372 px before; the rows must need less in each language, so that the video gets more width.
 */
class ReviewSideWidthTest {
    @AfterEach
    fun tearDown() = I18n.install(Messages.english())

    @Test
    fun `the rows of the list need less than the old side width in each language`() {
        for (language in AppLanguage.entries) {
            I18n.install(Messages.of(language))
            val need = RoughReview.listNeed()
            // 30 px: the scroll bar and the border of the list, with a margin for the wider fonts of macOS
            assertTrue(need + 30 < OLD_SIDE_WIDTH, "${language.code}: the rows need $need px")
            assertTrue(need > RoughReview.WHO_X, "${language.code}: $need px")
        }
    }

    @Test
    fun `the list uses the short serve side names`() {
        for (language in AppLanguage.entries) {
            I18n.install(Messages.of(language))
            ServeSide.entries.forEach { side ->
                assertTrue(side.listLabel.isNotBlank() && side.listLabel.length <= side.label.length, "${language.code}: ${side.listLabel}")
            }
        }
    }

    private companion object {
        const val OLD_SIDE_WIDTH = 372
    }
}
