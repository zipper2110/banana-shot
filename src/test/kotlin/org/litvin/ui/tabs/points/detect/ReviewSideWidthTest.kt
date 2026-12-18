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
            // The side is the rows, the scroll bar of the list (the list and its scroll pane have no border) and 1 px,
            // as RoughReview.sideWidth adds them. The fonts of macOS are wider: pt needs 344 px there (340 on Windows).
            val side = need + javax.swing.JScrollBar(javax.swing.JScrollBar.VERTICAL).preferredSize.width + 1
            assertTrue(side < OLD_SIDE_WIDTH, "${language.code}: the rows need $need px, the side $side px")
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
