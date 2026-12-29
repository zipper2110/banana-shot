package org.litvin.ui.help

import org.litvin.ui.commons.AppShortcut
import org.litvin.ui.commons.AppShortcuts
import org.litvin.i18n.tr
import org.litvin.scoring.ScoringMode

/**
 * The pages of the Help window. [titleKey] is the catalog key of the page title. [paid] is true for a page about a paid
 * feature (docs/paid-features.md). The free version does not show it.
 */
enum class HelpPage(private val titleKey: String, private val paid: Boolean = false) {
    OVERVIEW("help.page.overview"),
    PROJECTS("tab.projects"),
    DETECT("nav.detect"),
    POINTS("tab.points"),
    ADVANCED_SCORING("help.page.advancedScoring", paid = true),
    STATISTICS("tab.statistics"),
    COLORS("adjust.colors"),
    CROP("adjust.transform"),
    SHARE("tab.thumbnail"),
    EXPORT("tab.export"),
    ;

    val title: String get() = tr(titleKey)

    /** True when this edition of the app has the page. */
    val available: Boolean get() = !paid || ScoringMode.ADVANCED.available

    companion object {
        /** The pages that this edition of the app shows, in their order. */
        val shown: List<HelpPage> get() = entries.filter { it.available }
    }
}

/**
 * A row of the shortcut table. [keys] are the texts of the key chips. [shortcut] is null for a key that is not an
 * [AppShortcut], for example a zoom key of the Points timeline ([timelineZoomKeys]).
 */
data class HelpShortcut(
    val shortcut: AppShortcut?,
    val action: String,
    val keys: List<String> = shortcut?.display?.split('+').orEmpty(),
)

data class HelpContent(
    val page: HelpPage,
    val summary: String,
    val workflow: List<String>,
    val actions: List<String>,
    val goodToKnow: List<String>,
    val shortcuts: List<HelpShortcut>,
)

object HelpCatalog {
    /**
     * The keys of the review of the Detect tab that the Points tab does not have (RoughReview.installKeys). The review
     * binds these key strokes on all systems, also on macOS.
     */
    private val REVIEW_ACCEPT = AppShortcuts.NEXT_POINT
    private val REVIEW_DELETE = AppShortcuts.DELETE
    private val REVIEW_ADD_AFTER = AppShortcut("N")
    private val REVIEW_NEXT_GAP = AppShortcut("G")
    private val REVIEW_START_HERE = AppShortcut("I")
    private val REVIEW_END_HERE = AppShortcut("O")
    private val REVIEW_UNDO = AppShortcuts.UNDO
    private val REVIEW_LATER = AppShortcut("ESCAPE")
    private val REVIEW_ACCEPT_ENTER = AppShortcut("ENTER")

    private val isMac: Boolean = System.getProperty("os.name").orEmpty().startsWith("Mac", ignoreCase = true)

    /**
     * The key chips of a zoom key of the Points timeline (TimelineZoomKeys): Ctrl with [key], or ⌘[key] on macOS, as
     * the other Mac keys of the Help. The zoom keys are not [AppShortcut]s, because "+" and "-" are punctuation keys
     * (KeyboardShortcutScanTest). "ctrl 0" gives the name of Ctrl in the app language ("Strg" in German).
     */
    internal fun timelineZoomKeys(key: String): List<String> =
        if (isMac) listOf("\u2318$key") else listOf(AppShortcuts.displayName("ctrl 0").substringBefore('+'), key)

    /** The help pages in the app language. The texts are in the help catalog files. */
    val pages: List<HelpContent>
        get() = pages(advanced = ScoringMode.ADVANCED.available)

    /** The help pages. [advanced] is true when this edition of the app has advanced scoring (a paid feature). */
    fun pages(advanced: Boolean): List<HelpContent> = listOf(
        HelpContent(
            page = HelpPage.OVERVIEW,
            summary = tr("help.overview.summary"),
            workflow = listOf(
                tr("help.overview.workflow.1"),
                tr("help.overview.workflow.2"),
                tr("help.overview.workflow.3"),
                tr("help.overview.workflow.4"),
                tr("help.overview.workflow.5"),
                tr("help.overview.workflow.6"),
                tr("help.overview.workflow.7"),
            ),
            actions = listOf(
                tr("help.overview.action.1", "key" to AppShortcuts.helpKey),
                tr("help.overview.action.2"),
                tr("help.overview.action.3"),
                tr("help.overview.action.4"),
                tr("help.overview.action.5"),
            ),
            goodToKnow = listOf(
                tr("help.overview.note.1"),
                tr("help.overview.note.2"),
                tr("help.overview.note.3"),
            ),
            shortcuts = listOf(
                HelpShortcut(AppShortcuts.HELP, tr("help.overview.shortcut.help")),
            ),
        ),
        HelpContent(
            page = HelpPage.PROJECTS,
            summary = tr("help.projects.summary"),
            workflow = listOf(
                tr("help.projects.workflow.1"),
                tr("help.projects.workflow.2"),
                tr("help.projects.workflow.3"),
                tr("help.projects.workflow.4"),
                tr("help.projects.workflow.5"),
            ),
            actions = listOf(
                tr("help.projects.action.1"),
                tr("help.projects.action.2"),
                tr("help.projects.action.3"),
                tr("help.projects.action.4"),
                tr("help.projects.action.5"),
            ),
            goodToKnow = listOf(
                tr("help.projects.note.1"),
                tr("help.projects.note.2"),
                tr("help.projects.note.3"),
                tr("help.projects.note.4"),
                tr("help.projects.note.5"),
            ),
            shortcuts = listOf(
                HelpShortcut(AppShortcuts.HELP, tr("help.projects.shortcut.help")),
            ),
        ),
        HelpContent(
            page = HelpPage.COLORS,
            summary = tr("help.colors.summary"),
            workflow = listOf(
                tr("help.colors.workflow.1"),
                tr("help.colors.workflow.2"),
            ),
            actions = listOf(
                tr("help.colors.action.1"),
                tr("help.colors.action.2"),
                tr("help.colors.action.3"),
            ),
            goodToKnow = listOf(
                tr("help.colors.note.1"),
                tr("help.colors.note.2"),
                tr("help.colors.note.3"),
                tr("help.colors.note.4"),
                tr("help.colors.note.5"),
                tr("help.colors.note.6"),
                tr("help.colors.note.7"),
                tr("help.colors.note.8"),
            ),
            shortcuts = listOf(
                HelpShortcut(AppShortcuts.PLAY_PAUSE, tr("help.colors.shortcut.playPause")),
                HelpShortcut(AppShortcuts.LEFT, tr("help.adjust.shortcut.left")),
                HelpShortcut(AppShortcuts.RIGHT, tr("help.adjust.shortcut.right")),
                HelpShortcut(AppShortcuts.SHIFT_LEFT, tr("help.points.shortcut.shiftLeft")),
                HelpShortcut(AppShortcuts.SHIFT_RIGHT, tr("help.points.shortcut.shiftRight")),
                HelpShortcut(AppShortcuts.HELP, tr("help.colors.shortcut.help")),
            ),
        ),
        HelpContent(
            page = HelpPage.CROP,
            summary = tr("help.crop.summary"),
            workflow = listOf(
                tr("help.crop.workflow.1"),
                tr("help.crop.workflow.2"),
                tr("help.crop.workflow.4"),
                tr("help.crop.workflow.5"),
            ),
            actions = listOf(
                tr("help.crop.action.1"),
                tr("help.crop.action.2"),
                tr("help.crop.action.3"),
                tr("help.crop.action.4"),
            ),
            goodToKnow = listOf(
                tr("help.crop.note.1"),
                tr("help.crop.note.2"),
                tr("help.crop.note.3"),
                tr("help.crop.note.4"),
                tr("help.crop.note.5"),
                tr("help.crop.note.6"),
                // The keys of the Transform page are also the keys of the Trim sub-tab (TrimEditor.installKeys)
                tr("help.crop.note.12"),
                tr("help.crop.note.8"),
                tr("help.crop.note.9"),
                tr("help.crop.note.10"),
                tr("help.crop.note.11"),
            ),
            shortcuts = listOf(
                HelpShortcut(AppShortcuts.PLAY_PAUSE, tr("help.crop.shortcut.playPause")),
                HelpShortcut(AppShortcuts.LEFT, tr("help.adjust.shortcut.left")),
                HelpShortcut(AppShortcuts.RIGHT, tr("help.adjust.shortcut.right")),
                HelpShortcut(AppShortcuts.SHIFT_LEFT, tr("help.points.shortcut.shiftLeft")),
                HelpShortcut(AppShortcuts.SHIFT_RIGHT, tr("help.points.shortcut.shiftRight")),
                HelpShortcut(AppShortcuts.HELP, tr("help.crop.shortcut.help")),
            ),
        ),
        detect(),
        HelpContent(
            page = HelpPage.POINTS,
            summary = tr("help.points.summary"),
            workflow = listOf(
                tr("help.points.workflow.1"),
                tr("help.points.workflow.2"),
                tr("help.points.workflow.3"),
                tr("help.points.workflow.4"),
                tr("help.points.workflow.5"),
                tr("help.points.workflow.6"),
            ),
            actions = listOf(
                tr("help.points.action.1"),
                tr("help.points.action.2"),
                tr("help.points.action.3"),
                tr("help.points.action.4"),
                // The free version has no scoring mode (advanced mode is a paid feature).
                tr(if (advanced) "help.points.action.5" else "help.points.action.5.free"),
                tr("help.points.action.6"),
                tr("help.points.action.7"),
                tr("help.points.action.8"),
                tr("help.points.action.9"),
                tr("help.points.action.10"),
                tr("help.points.action.11"),
                tr("help.points.action.12"),
                tr("help.points.action.13"),
                tr(if (isMac) "help.points.action.14.mac" else "help.points.action.14"),
            ),
            goodToKnow = listOf(
                tr("help.points.note.1"),
                tr("help.points.note.2"),
                tr("help.points.note.3"),
                tr("help.points.note.4"),
                tr("help.points.note.5"),
                tr("help.points.note.6"),
                tr("help.points.note.7"),
                tr("help.points.note.8"),
                tr("help.points.note.9"),
                tr("help.points.note.10"),
                tr("help.points.note.11"),
                tr("help.points.note.12"),
                tr("help.points.note.13", "key" to AppShortcuts.DELETE.display),
                tr("help.points.note.14"),
                tr("help.points.note.15"),
                tr("help.points.note.16"),
                tr("help.points.note.17"),
                tr("help.points.note.18"),
                tr("help.points.note.19"),
                tr("help.points.note.20"),
                tr("help.points.note.22"),
                tr("help.points.note.23"),
            ),
            shortcuts = listOf(
                HelpShortcut(AppShortcuts.PLAY_PAUSE, tr("help.points.shortcut.playPause")),
                HelpShortcut(AppShortcuts.POINT_START, tr("help.points.shortcut.pointStart")),
                HelpShortcut(AppShortcuts.CANCEL_PENDING, tr("help.points.shortcut.cancelPending")),
                HelpShortcut(AppShortcuts.SCORE_PLAYER_1, tr("help.points.shortcut.scorePlayer1")),
                HelpShortcut(AppShortcuts.SCORE_NO_POINT, tr("help.points.shortcut.scoreNoPoint")),
                HelpShortcut(AppShortcuts.SCORE_PLAYER_2, tr("help.points.shortcut.scorePlayer2")),
                HelpShortcut(AppShortcuts.NEXT_POINT, tr("help.points.shortcut.nextPoint")),
                HelpShortcut(AppShortcuts.PREVIOUS_POINT, tr("help.points.shortcut.previousPoint")),
            ) + listOfNotNull(
                // In basic mode, these keys do the same as the next and the previous point. Only the paid version
                // has advanced mode, so the free version does not show them.
                HelpShortcut(AppShortcuts.NEXT_PACK, tr("help.points.shortcut.nextPack")).takeIf { advanced },
                HelpShortcut(AppShortcuts.PREVIOUS_PACK, tr("help.points.shortcut.previousPack")).takeIf { advanced },
            ) + listOf(
                HelpShortcut(AppShortcuts.SWITCH_SERVE, tr("help.points.shortcut.switchServe")),
                HelpShortcut(AppShortcuts.TOGGLE_FAVORITE, tr("help.points.shortcut.toggleFavorite")),
                HelpShortcut(AppShortcuts.DELETE, tr("help.points.shortcut.delete")),
                HelpShortcut(AppShortcuts.TOGGLE_FRAME_STEP, tr("help.points.shortcut.toggleFrameStep")),
                HelpShortcut(AppShortcuts.LEFT, tr("help.points.shortcut.left")),
                HelpShortcut(AppShortcuts.RIGHT, tr("help.points.shortcut.right")),
                HelpShortcut(AppShortcuts.SHIFT_LEFT, tr("help.points.shortcut.shiftLeft")),
                HelpShortcut(AppShortcuts.SHIFT_RIGHT, tr("help.points.shortcut.shiftRight")),
                HelpShortcut(AppShortcuts.UP, tr("help.points.shortcut.up")),
                HelpShortcut(AppShortcuts.DOWN, tr("help.points.shortcut.down")),
                HelpShortcut(null, tr("help.points.shortcut.zoomIn"), timelineZoomKeys("+")),
                HelpShortcut(null, tr("help.points.shortcut.zoomOut"), timelineZoomKeys("-")),
                HelpShortcut(null, tr("help.points.shortcut.zoomFit"), timelineZoomKeys("0")),
                HelpShortcut(AppShortcuts.HELP, tr("help.points.shortcut.help")),
            ),
        ),
        advancedScoring(),
        HelpContent(
            page = HelpPage.STATISTICS,
            summary = tr("help.statistics.summary"),
            workflow = listOf(
                tr("help.statistics.workflow.1"),
                tr("help.statistics.workflow.2"),
                tr("help.statistics.workflow.3"),
            ),
            actions = listOf(
                tr("help.statistics.action.1"),
                tr("help.statistics.action.2"),
                tr("help.statistics.action.3"),
                tr("help.statistics.action.4"),
                tr("help.statistics.action.5"),
                tr("help.statistics.action.6"),
                tr("help.statistics.action.7"),
                tr("help.statistics.action.8"),
                tr("help.statistics.action.9"),
                tr("help.statistics.action.10"),
            ),
            goodToKnow = listOf(
                tr("help.statistics.note.1"),
                tr("help.statistics.note.2"),
                tr("help.statistics.note.3"),
                // The free version has no serve faults and no lets (advanced mode is a paid feature).
                tr(if (advanced) "help.statistics.note.4" else "help.statistics.note.4.free"),
                tr("help.statistics.note.5"),
                tr("help.statistics.note.6"),
                tr("help.statistics.note.7"),
                tr("help.statistics.note.8"),
                tr("help.statistics.note.9"),
                tr("help.statistics.note.10"),
                tr("help.statistics.note.11"),
                tr("help.statistics.note.12"),
                tr("help.statistics.note.13"),
                tr("help.statistics.note.14"),
                tr("help.statistics.note.15"),
                tr("help.statistics.note.16"),
                tr("help.statistics.note.17"),
            ),
            shortcuts = listOf(
                HelpShortcut(AppShortcuts.HELP, tr("help.statistics.shortcut.help")),
            ),
        ),
        HelpContent(
            page = HelpPage.EXPORT,
            summary = tr("help.export.summary"),
            workflow = listOf(
                tr("help.export.workflow.1"),
                tr("help.export.workflow.2"),
                tr("help.export.workflow.3"),
                tr("help.export.workflow.4"),
                tr("help.export.workflow.videoLanguage"),
                tr("help.export.workflow.5"),
                tr("help.export.workflow.6"),
                tr("help.export.workflow.7"),
                tr("help.export.workflow.separateVideos"),
            ),
            actions = listOf(
                tr("help.export.action.1"),
                tr("help.export.action.2"),
                tr("help.export.action.copyDescription"),
                tr("help.export.action.3"),
            ),
            goodToKnow = listOf(
                tr("help.export.note.1"),
                tr("help.export.note.2"),
                tr("help.export.note.3"),
                tr("help.export.note.4"),
                tr("help.export.note.5"),
                tr("help.export.note.6"),
                tr("help.export.note.7"),
                tr("help.export.note.8"),
                tr("help.export.note.9"),
                tr("help.export.note.10"),
                tr("help.export.note.11"),
                tr("help.export.note.12"),
                tr("help.export.note.13"),
                tr("help.export.note.14"),
                tr("help.export.note.15"),
            ),
            shortcuts = listOf(
                HelpShortcut(AppShortcuts.HELP, tr("help.export.shortcut.help")),
            ),
        ),
        HelpContent(
            page = HelpPage.SHARE,
            summary = tr("help.share.summary"),
            workflow = listOf(
                tr("help.share.workflow.1"),
                tr("help.share.workflow.2"),
                tr("help.share.workflow.3"),
                tr("help.share.workflow.4"),
                tr("help.share.workflow.5"),
                tr("help.share.workflow.6"),
                tr("help.share.workflow.7"),
            ),
            actions = listOf(
                tr("help.share.action.1"),
                tr("help.share.action.2"),
                tr("help.share.action.3"),
                tr("help.share.action.4"),
                tr("help.share.action.5"),
                tr("help.share.action.6"),
            ),
            goodToKnow = listOf(
                tr("help.share.note.1"),
                tr("help.share.note.2"),
                tr("help.share.note.3"),
                tr("help.share.note.4"),
                tr("help.share.note.5"),
                tr("help.share.note.6"),
                tr("help.share.note.7"),
                tr("help.share.note.8"),
                tr("help.share.note.9"),
            ),
            shortcuts = listOf(
                HelpShortcut(AppShortcuts.LEFT, tr("help.share.shortcut.left")),
                HelpShortcut(AppShortcuts.RIGHT, tr("help.share.shortcut.right")),
                HelpShortcut(AppShortcuts.HELP, tr("help.share.shortcut.help")),
            ),
        ),
    )

    /**
     * Advanced scoring (B-68): the ending keys, the decision rules of the ATP and WTA statisticians, and the error kind
     * question. The shortcut texts use the labels of the ending buttons with the default names of the players.
     */
    /** The page of the Detect tab: the steps of the detection, the review, and the filming tips. */
    private fun detect() = HelpContent(
        page = HelpPage.DETECT,
        summary = tr("help.detect.summary"),
        workflow = listOf(
            tr("help.detect.workflow.1"),
            tr("help.detect.workflow.2"),
            tr("help.detect.workflow.3"),
            tr("help.detect.workflow.4"),
            tr("help.detect.workflow.5"),
            tr("help.detect.workflow.6"),
        ),
        actions = listOf(
            tr("help.detect.action.1"),
            tr("help.detect.action.2"),
            tr("help.detect.action.3", "key" to AppShortcuts.DELETE.display, "undo" to AppShortcuts.UNDO.display),
            tr("help.detect.action.4"),
            tr("help.detect.action.5"),
            tr("help.detect.action.6"),
            tr("help.detect.action.7"),
        ),
        goodToKnow = listOf(
            tr("help.detect.onlyTennis"),
            tr("help.detect.note.1"),
            tr("help.detect.note.2"),
            tr("help.detect.note.3"),
            tr("help.detect.note.4"),
            tr("help.detect.note.5"),
            tr("help.detect.note.6"),
            tr("help.detect.note.7"),
            tr("help.detect.note.8"),
            tr("help.detect.note.9"),
            // The keys of the match range step (TrimEditor.installKeys in BeforeDetection)
            tr(
                "help.detect.note.10",
                "play" to AppShortcuts.PLAY_PAUSE.display,
                "left" to AppShortcuts.LEFT.display,
                "right" to AppShortcuts.RIGHT.display,
                "shiftLeft" to AppShortcuts.SHIFT_LEFT.display,
                "shiftRight" to AppShortcuts.SHIFT_RIGHT.display,
            ),
        ),
        shortcuts = listOf(
            HelpShortcut(AppShortcuts.PLAY_PAUSE, tr("help.detect.shortcut.playPause")),
            HelpShortcut(REVIEW_ACCEPT, tr("help.detect.shortcut.accept")),
            HelpShortcut(REVIEW_ACCEPT_ENTER, tr("help.detect.shortcut.accept")),
            HelpShortcut(AppShortcuts.PREVIOUS_POINT, tr("help.detect.shortcut.previous")),
            HelpShortcut(REVIEW_DELETE, tr("help.detect.shortcut.delete")),
            HelpShortcut(REVIEW_ADD_AFTER, tr("help.detect.shortcut.addAfter")),
            HelpShortcut(REVIEW_NEXT_GAP, tr("help.detect.shortcut.nextGap")),
            HelpShortcut(REVIEW_START_HERE, tr("help.detect.shortcut.startHere")),
            HelpShortcut(REVIEW_END_HERE, tr("help.detect.shortcut.endHere")),
            HelpShortcut(AppShortcuts.SCORE_PLAYER_1, tr("help.detect.shortcut.scorePlayer1")),
            HelpShortcut(AppShortcuts.SCORE_NO_POINT, tr("help.detect.shortcut.scoreNoPoint")),
            HelpShortcut(AppShortcuts.SCORE_PLAYER_2, tr("help.detect.shortcut.scorePlayer2")),
            HelpShortcut(AppShortcuts.SWITCH_SERVE, tr("help.detect.shortcut.switchServe")),
            HelpShortcut(AppShortcuts.TOGGLE_FAVORITE, tr("help.points.shortcut.toggleFavorite")),
            // The keys of the playback of the review: the same keys and texts as on the Points tab
            HelpShortcut(AppShortcuts.LEFT, tr("help.points.shortcut.left")),
            HelpShortcut(AppShortcuts.RIGHT, tr("help.points.shortcut.right")),
            HelpShortcut(AppShortcuts.SHIFT_LEFT, tr("help.points.shortcut.shiftLeft")),
            HelpShortcut(AppShortcuts.SHIFT_RIGHT, tr("help.points.shortcut.shiftRight")),
            HelpShortcut(AppShortcuts.UP, tr("help.points.shortcut.up")),
            HelpShortcut(AppShortcuts.DOWN, tr("help.points.shortcut.down")),
            HelpShortcut(AppShortcuts.TOGGLE_FRAME_STEP, tr("help.points.shortcut.toggleFrameStep")),
            HelpShortcut(REVIEW_UNDO, tr("help.detect.shortcut.undo")),
            HelpShortcut(REVIEW_LATER, tr("help.detect.shortcut.later")),
            HelpShortcut(AppShortcuts.HELP, tr("help.detect.shortcut.help")),
        ),
    )

    private fun advancedScoring(): HelpContent {
        val player1 = tr("sport.tennis.side", "number" to 1)
        val player2 = tr("sport.tennis.side", "number" to 2)
        return HelpContent(
            page = HelpPage.ADVANCED_SCORING,
            summary = tr("help.advanced.summary"),
            workflow = listOf(
                tr("help.advanced.workflow.1"),
                tr("help.advanced.workflow.2"),
                tr("help.advanced.workflow.3"),
                tr("help.advanced.workflow.4"),
                tr("help.advanced.workflow.5"),
            ),
            actions = listOf(
                tr("help.advanced.action.1"),
                tr("help.advanced.action.2"),
                tr("help.advanced.action.3"),
                tr("help.advanced.action.4"),
                tr("help.advanced.action.5"),
                tr("help.advanced.action.6"),
            ),
            goodToKnow = listOf(
                tr("help.advanced.note.1"),
                tr("help.advanced.note.2"),
                tr("help.advanced.note.3"),
                tr("help.advanced.note.4"),
                tr("help.advanced.note.5"),
                tr("help.advanced.note.6"),
                tr("help.advanced.note.7"),
                tr("help.advanced.note.8", "key" to AppShortcuts.DELETE.display),
                tr("help.advanced.note.9"),
                tr("help.advanced.note.10"),
            ),
            shortcuts = listOf(
                HelpShortcut(AppShortcuts.ENDING_P1_WINNER, tr("points.ending.winner", "name" to player1)),
                HelpShortcut(AppShortcuts.ENDING_P2_FORCED_ERROR, tr("points.ending.forcedError", "name" to player2)),
                HelpShortcut(AppShortcuts.ENDING_P2_UNFORCED_ERROR, tr("points.ending.unforcedError", "name" to player2)),
                HelpShortcut(AppShortcuts.ENDING_P1_ACE, tr("points.ending.ace", "name" to player1)),
                HelpShortcut(AppShortcuts.ENDING_P2_ACE, tr("points.ending.ace", "name" to player2)),
                HelpShortcut(AppShortcuts.ENDING_UNRETURNED_SERVE, tr("help.advanced.shortcut.unreturnedServe")),
                HelpShortcut(AppShortcuts.ENDING_P1_UNFORCED_ERROR, tr("points.ending.unforcedError", "name" to player1)),
                HelpShortcut(AppShortcuts.ENDING_P1_FORCED_ERROR, tr("points.ending.forcedError", "name" to player1)),
                HelpShortcut(AppShortcuts.ENDING_P2_WINNER, tr("points.ending.winner", "name" to player2)),
                HelpShortcut(AppShortcuts.SCORE_PLAYER_1, tr("help.advanced.shortcut.winnerOnly1")),
                HelpShortcut(AppShortcuts.SCORE_PLAYER_2, tr("help.advanced.shortcut.winnerOnly2")),
                HelpShortcut(AppShortcuts.SERVE_FAULT, tr("help.advanced.shortcut.fault")),
                HelpShortcut(AppShortcuts.LET, tr("help.advanced.shortcut.let")),
                HelpShortcut(AppShortcuts.HELP, tr("help.advanced.shortcut.help")),
            ),
        )
    }

    fun content(page: HelpPage): HelpContent = pages.first { it.page == page }
}
