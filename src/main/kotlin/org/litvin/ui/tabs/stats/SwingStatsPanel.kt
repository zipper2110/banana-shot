package org.litvin.ui.tabs.stats

import org.litvin.projects.ProjectSource
import org.litvin.media.SourceVideo
import org.litvin.ui.commons.ErrorTexts
import io.github.oshai.kotlinlogging.KotlinLogging
import org.litvin.adjustments.AdjustmentsIO
import org.litvin.adjustments.AdjustmentsV1
import org.litvin.projects.ManifestIO
import org.litvin.scoring.PerPlayer
import org.litvin.scoring.RallyStats
import org.litvin.scoring.Sport
import org.litvin.stats.CardStyle
import org.litvin.stats.MatchStat
import org.litvin.stats.Momentum
import org.litvin.stats.StatRows
import org.litvin.stats.StatsCard
import org.litvin.stats.StatsIO
import org.litvin.stats.StatsReport
import org.litvin.stats.StatsSettingsV1
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.UserDialogService
import org.litvin.ui.commons.VideoFrameLoader
import org.litvin.ui.commons.VideoFrameRequest
import org.litvin.ui.commons.applyDarkScrollbar
import java.awt.BorderLayout
import java.awt.CardLayout
import java.awt.Color
import java.awt.Dimension
import java.awt.GridLayout
import java.io.File
import javax.swing.BorderFactory
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.ScrollPaneConstants
import org.litvin.i18n.AppLanguage
import org.litvin.i18n.I18n
import org.litvin.projects.ProjectVideoLanguage
import org.litvin.i18n.tr

/**
 * The Stats tab: the match statistics of the project, for the full match or for one set.
 * The user also selects here the rows that the exported video shows.
 *
 * The left side shows the statistics: the player names, the Match / Set control, the momentum chart
 * and the rows in groups, each with an "In video" checkbox in the last column.
 * The right side shows the statistics card of the exported video. The two sides have the same width.
 * The layout comes from design/stats-redesign/final.html.
 *
 * The tab reads edl.json and score.json each time it opens, so it always shows the latest scoring.
 */
class SwingStatsPanel(
    private val dialogs: UserDialogService,
    /** Opens the Points tab, where the user scores the points. */
    private val onOpenPoints: () -> Unit = {},
    /** Opens the point with this id in the Points tab. */
    private val onOpenPoint: (String) -> Unit = {},
    /** The Match / Set control moves between many card frames, so the cache keeps more frames than the default. */
    private val frameLoader: VideoFrameLoader = VideoFrameLoader(cacheSize = 8),
) : JPanel(BorderLayout()) {
    private val logger = KotlinLogging.logger {}

    private var projectDir: String? = null
    private var manifestPath: String? = null
    /** The video frame that the preview shows or waits for. */
    private var frameRequest: VideoFrameRequest? = null
    private var report: StatsReport? = null
    private var settings = StatsSettingsV1()

    /** The language of the texts in the video. The card preview shows it (B-11 E5-T4). */
    private var videoLanguage: AppLanguage = I18n.language

    /** 0 is the full match. 1 and more are the sets. */
    private var scope = 0

    private val cards = CardLayout()
    private val body = JPanel(cards)
    private val header = StatsTableHeader()
    private val coverage = CoverageNote()
    /** A separate note: the score has typed changes, so some statistics can be wrong. */
    private val overridesNote = CoverageNote("stats-overrides")
    private val table = StatsTable(
        onScope = ::selectScope,
        onMomentumInVideo = ::setMomentumInVideo,
        onInVideo = ::setInVideo,
        onShortLimit = { value -> setPointLimits(settings.copy(shortPointMaxSeconds = value)) },
        onLongLimit = { value -> setPointLimits(settings.copy(longPointMinSeconds = value)) },
        onOpenPoint = { pointId -> onOpenPoint(pointId) },
    )
    private val preview = StatsCardPreview()
    private val cardColumn = StatsCardColumn(preview, ::showPreviewPage, ::setCardTransparency, ::setCompactCard, ::setCardGroupTitles, ::setCardStyle, ::setLightCard)
    private val emptyView = StatsEmptyView { onOpenPoints() }

    init {
        background = Palette.BG
        body.background = Palette.BG
        body.add(statsView(), CARD_STATS)
        body.add(emptyView, CARD_EMPTY)
        add(body, BorderLayout.CENTER)
        showEmpty(StatsEmptyView.Kind.NO_PROJECT, tr("stats.empty.noProject"), tr("stats.empty.noProject.text"))
    }

    fun setProjectManifest(path: String?) {
        projectDir = path?.let { File(it).parentFile.absolutePath }
        manifestPath = path
        scope = 0
        // The frame of another project is not correct for this project.
        frameRequest = null
        preview.background = null
    }

    /** Reads the project again and shows the latest statistics. */
    fun onActivated() {
        val dir = projectDir ?: return showEmpty(StatsEmptyView.Kind.NO_PROJECT, tr("stats.empty.noProject"), tr("stats.empty.noProject.text"))
        videoLanguage = ProjectVideoLanguage.read(manifestPath)
        val loaded = try {
            settings = StatsIO.readForProjectDir(dir)
            StatsReport.load(dir)
        } catch (failure: Exception) {
            logger.warn(failure) { "Cannot read the statistics of $dir" }
            return showEmpty(StatsEmptyView.Kind.ERROR, tr("stats.error.read"), ErrorTexts.of(failure))
        }
        report = loaded
        if (!loaded.hasScoredPoints) {
            return showEmpty(
                StatsEmptyView.Kind.NO_SCORED_POINTS,
                tr("stats.empty.noScoredPoints"),
                tr("stats.empty.noScoredPoints.text"),
            )
        }
        if (scope > loaded.sets.size) scope = 0
        rebuild()
        cards.show(body, CARD_STATS)
    }

    private fun showEmpty(kind: StatsEmptyView.Kind, title: String, text: String) {
        report = null
        emptyView.show(kind, title, text)
        cards.show(body, CARD_EMPTY)
    }

    private fun statsView(): JComponent {
        val scroll = JScrollPane(table).apply {
            border = BorderFactory.createEmptyBorder()
            background = Palette.BG
            viewport.background = Palette.BG
            // The header with the player names and the Match / Set control stay at the top while the table scrolls.
            setColumnHeaderView(StatsTableTop(header, table.scopeRow))
            columnHeader.background = Palette.BG
            setCorner(ScrollPaneConstants.UPPER_RIGHT_CORNER, HeaderCorner())
            horizontalScrollBarPolicy = ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED
            verticalScrollBar.unitIncrement = 16
            try { applyDarkScrollbar(this, Palette.BG) } catch (_: Throwable) { }
        }
        // The notes are above the table, so they stay visible. Each visible note is a separate box.
        val notes = object : JPanel(null) {
            private fun shown() = listOf(coverage, overridesNote).filter { it.isVisible }

            override fun getPreferredSize(): Dimension {
                val shown = shown()
                if (shown.isEmpty()) return Dimension(0, 0)
                val insets = insets
                val width = ((parent?.width ?: 0) - insets.left - insets.right).coerceAtLeast(1)
                val height = shown.sumOf { it.heightForWidth(width) } + NOTE_GAP * (shown.size - 1)
                return Dimension(width, height + insets.top + insets.bottom)
            }

            override fun doLayout() {
                val insets = insets
                val width = (this.width - insets.left - insets.right).coerceAtLeast(1)
                var y = insets.top
                for (note in shown()) {
                    val height = note.heightForWidth(width)
                    note.setBounds(insets.left, y, width, height)
                    y += height + NOTE_GAP
                }
            }
        }.apply {
            isOpaque = false
            border = BorderFactory.createEmptyBorder(12, StatsTable.PAD_LEFT, 8, 12)
            add(coverage)
            add(overridesNote)
        }
        val left = JPanel(BorderLayout()).apply {
            background = Palette.BG
            add(notes, BorderLayout.NORTH)
            add(scroll, BorderLayout.CENTER)
        }
        val right = JScrollPane(cardColumn).apply {
            border = BorderFactory.createMatteBorder(0, 1, 0, 0, Palette.LINE)
            background = Palette.CARD
            viewport.background = Palette.CARD
            horizontalScrollBarPolicy = ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER
            verticalScrollBar.unitIncrement = 16
            try { applyDarkScrollbar(this, Palette.CARD) } catch (_: Throwable) { }
        }
        // The two sides have the same width.
        return JPanel(GridLayout(1, 2)).apply {
            background = Palette.BG
            add(left)
            add(right)
        }
    }

    /** The corner above the vertical scroll bar, next to the table header. */
    private class HeaderCorner : JComponent() {
        override fun paintComponent(g: java.awt.Graphics) {
            g.color = Palette.BG
            g.fillRect(0, 0, width, height)
            g.color = Palette.LINE
            g.fillRect(0, height - 1, width, 1)
        }
    }

    private fun rebuild() {
        val report = report ?: return
        val score = report.score
        val names = PerPlayer(
            displayName(score.player1Name, score.sport.defaultSideName(1)),
            displayName(score.player2Name, score.sport.defaultSideName(2)),
        )
        val colors = PerPlayer(parseColor(score.player1ColorHex), parseColor(score.player2ColorHex))
        header.show(names, colors)
        // One set is the same as the match, so the Match / Set control shows only when there are two sets or more.
        if (report.sets.size < 2) scope = 0
        table.showScopes(report.setScores(), scope, report.hasRallyGames)
        val stats = if (scope == 0) report.match else report.sets[scope - 1]
        coverage.lines = listOfNotNull(
            tr("stats.coverage.scored", "scored" to stats.scoredPoints, "total" to stats.points)
                .takeIf { stats.scoredPoints < stats.points },
            tr("stats.coverage.afterEnd", "count" to report.pointsAfterMatchEnd)
                .takeIf { report.pointsAfterMatchEnd > 0 },
        )
        overridesNote.lines = listOfNotNull(tr("stats.coverage.overrides").takeIf { report.hasScoreOverrides })
        table.chart.names = names
        table.chart.colors = colors
        table.chart.games = report.hasRallyGames
        table.chart.momentum = Momentum.of(report, scope)
        table.momentumCheck.isSelected = settings.videoMomentum
        cardColumn.showTransparency(settings.normalized().cardTransparencyPercent)
        cardColumn.showLayout(CardStyle.ofKey(settings.cardStyle), settings.compactCard, settings.cardGroupTitles, settings.lightCard)
        showRows(colors)
        updatePreview()
        revalidate()
        repaint()
    }

    /** Shows the values of the rows and their "In video" selection. The row components stay the same. */
    private fun showRows(colors: PerPlayer<Color> = playerColors()) {
        val report = report ?: return
        val stats = if (scope == 0) report.match else report.sets[scope - 1]
        val normalized = settings.normalized()
        table.shortLimit.show(normalized.shortPointMaxSeconds)
        table.longLimit.show(normalized.longPointMinSeconds)
        val rows = StatRows.build(stats, report.score.rules.normalized(), settings, report.score.sport)
        table.showStats(rows.map { it.stat })
        for (row in rows) {
            table.rows[row.stat]?.show(row, description(row.stat, report.score.sport), settings.inVideo(row.stat), colors)
        }
        table.showGroupCounts(settings::inVideo)
        table.revalidate()
        table.repaint()
    }

    private fun playerColors(): PerPlayer<Color> {
        val score = report?.score ?: return PerPlayer(Palette.FG, Palette.FG)
        return PerPlayer(parseColor(score.player1ColorHex), parseColor(score.player2ColorHex))
    }

    private fun selectScope(index: Int) {
        if (scope == index) return
        scope = index
        rebuild()
    }

    /** A longer explanation of a row, or null when the label is sufficient. Table tennis has its own texts for some rows. */
    private fun description(stat: MatchStat, sport: Sport): String? =
        (if (sport == Sport.TABLE_TENNIS) tableTennisDescription(stat) else null) ?: when (stat) {
        MatchStat.SHORT_POINTS_WON -> tr("stats.description.short", "seconds" to settings.normalized().shortPointMaxSeconds)
        MatchStat.LONG_POINTS_WON -> tr("stats.description.long", "seconds" to settings.normalized().longPointMinSeconds)
        MatchStat.RETURN_GAMES_WON -> tr("stats.description.returnGames")
        MatchStat.DURATION -> tr("stats.description.duration")
        MatchStat.FIRST_SERVE_IN -> tr("stats.description.firstServeIn")
        MatchStat.UNRETURNED_SERVES -> tr("stats.description.unreturnedServes")
        MatchStat.FIRST_SERVE_RETURN_POINTS_WON -> tr("stats.description.firstServeReturn")
        MatchStat.SECOND_SERVE_RETURN_POINTS_WON -> tr("stats.description.secondServeReturn")
        MatchStat.WINNERS_TO_UNFORCED_ERRORS -> tr("stats.description.winnersToUnforcedErrors")
        MatchStat.RATING_OVERALL -> tr("stats.description.ratingOverall")
        MatchStat.RATING_SERVE -> tr("stats.description.ratingServe")
        MatchStat.RATING_RETURN -> tr("stats.description.ratingReturn")
        MatchStat.RATING_ATTACK -> tr("stats.description.ratingAttack")
        MatchStat.RATING_CONSISTENCY -> tr("stats.description.ratingConsistency")
        MatchStat.RATING_PRESSURE -> tr("stats.description.ratingPressure")
        else -> null
    }

    /** The table tennis explanation of a row (TT-9, TT-20, TT-21), or null when the tennis text is correct. */
    private fun tableTennisDescription(stat: MatchStat): String? = when (stat) {
        MatchStat.UNRETURNED_SERVES -> tr("stats.description.tt.serviceWinners")
        MatchStat.DOUBLE_FAULTS -> tr("stats.description.tt.serveFaults")
        MatchStat.RETURN_POINTS_WON -> tr("stats.description.tt.receivePoints")
        MatchStat.SET_POINTS_WON -> tr("stats.description.tt.gamePointsWon")
        MatchStat.GAME_POINTS_SAVED -> tr("stats.description.tt.gamePointsSaved")
        MatchStat.DEUCE_GAMES_WON -> tr("stats.description.tt.gamesWonFromDeuce")
        MatchStat.LONGEST_RUN -> tr("stats.description.tt.longestRun")
        MatchStat.GAMES_WON_FROM_BEHIND -> tr("stats.description.tt.gamesWonFromBehind", "count" to RallyStats.FROM_BEHIND_LEAD)
        MatchStat.DECIDING_GAME_WON -> tr("stats.description.tt.decidingGame")
        MatchStat.SERVE_TURNS_WON -> tr("stats.description.tt.serveTurns")
        MatchStat.RATING_SERVE -> tr("stats.description.tt.ratingServe")
        MatchStat.RATING_RETURN -> tr("stats.description.tt.ratingReturn")
        MatchStat.RATING_PRESSURE -> tr("stats.description.tt.ratingPressure")
        else -> null
    }

    private fun updatePreview() {
        val report = report ?: return
        updatePreviewPages(report)
        updatePreviewFrame(report)
    }

    private fun updatePreviewPages(report: StatsReport) {
        preview.sport = report.score.sport
        val (content, pages) = I18n.inVideo(videoLanguage) {
            StatsCard.content(report, settings, scope).let { it to StatsCard.pages(it) }
        }
        preview.pages = pages
        val rowCount = content.rows.size
        cardColumn.showSummary(
            if (content.momentum != null) tr("stats.card.summary.momentum", "title" to content.title, "count" to rowCount)
            else tr("stats.card.summary", "title" to content.title, "count" to rowCount),
        )
        showPreviewPage(preview.page)
    }

    /**
     * Loads the video frame under the card: the end of the last point for the match card,
     * or the end of the last point of the set for a set card. The export freezes the same frame
     * when the video has these points.
     */
    private fun updatePreviewFrame(report: StatsReport) {
        val request = try {
            val source = manifestPath?.let { ProjectSource.mediaPath(it) }?.takeIf { SourceVideo.of(it).filesExist() }
            val lastPoint = if (scope == 0) report.points.lastOrNull() else report.setRanges.getOrNull(scope - 1)?.let { report.points[it.last] }
            if (source == null || lastPoint == null) {
                null
            } else {
                val adjustments = projectDir?.let(AdjustmentsIO::readForProjectDir) ?: AdjustmentsV1()
                VideoFrameRequest(source, lastPoint.endMs.toLong(), adjustments)
            }
        } catch (failure: Exception) {
            logger.warn(failure) { "Cannot find the video frame for the statistics preview" }
            null
        }
        if (request == frameRequest) return
        frameRequest = request
        if (request == null) {
            preview.background = null
            return
        }
        // Keep the old frame until the new frame is ready, so the preview does not flash the drawn court.
        frameLoader.cached(request)?.let { preview.background = it }
        frameLoader.load(request) { image ->
            if (frameRequest == request && image != null) preview.background = image
        }
    }

    private fun showPreviewPage(page: Int) {
        val count = preview.pages.size
        preview.page = page.coerceIn(0, (count - 1).coerceAtLeast(0))
        cardColumn.showPage(preview.page, count)
    }

    private fun setPointLimits(requested: StatsSettingsV1) {
        val dir = projectDir ?: return
        val updated = requested.normalized()
        try {
            StatsIO.writeForProjectDir(dir, updated)
            settings = updated
        } catch (failure: Exception) {
            logger.warn(failure) { "Cannot save stats.json in $dir" }
            dialogs.showError(this, ErrorTexts.of(failure), tr("stats.error.save"))
        }
        // The rows update in place, so the steppers keep the focus.
        showRows()
        updatePreview()
    }

    /**
     * Shows the new transparency in the preview while the user moves the slider.
     * Saves stats.json when the user releases the slider.
     */
    private fun setCardTransparency(percent: Int, adjusting: Boolean) {
        val report = report ?: return
        val dir = projectDir ?: return
        settings = settings.copy(cardTransparencyPercent = percent)
        updatePreviewPages(report)
        if (adjusting) return
        try {
            StatsIO.writeForProjectDir(dir, settings)
        } catch (failure: Exception) {
            logger.warn(failure) { "Cannot save stats.json in $dir" }
            dialogs.showError(this, ErrorTexts.of(failure), tr("stats.error.save"))
        }
    }

    private fun setCompactCard(selected: Boolean) {
        saveCardLayout(settings.copy(compactCard = selected)) { cardColumn.compact.isSelected = !selected }
    }

    private fun setCardStyle(style: CardStyle) {
        val previous = CardStyle.ofKey(settings.cardStyle)
        saveCardLayout(settings.copy(cardStyle = style.key)) { cardColumn.style.selected = previous }
    }

    private fun setLightCard(selected: Boolean) {
        saveCardLayout(settings.copy(lightCard = selected)) { cardColumn.light.isSelected = !selected }
    }

    private fun setCardGroupTitles(selected: Boolean) {
        saveCardLayout(settings.copy(cardGroupTitles = selected)) { cardColumn.groupTitles.isSelected = !selected }
    }

    /** Saves stats.json with the [updated] card layout, and shows the new pages. When the save fails, [revert] resets the switch. */
    private fun saveCardLayout(updated: StatsSettingsV1, revert: () -> Unit) {
        val dir = projectDir ?: return
        try {
            StatsIO.writeForProjectDir(dir, updated)
            settings = updated
            updatePreview()
        } catch (failure: Exception) {
            logger.warn(failure) { "Cannot save stats.json in $dir" }
            revert()
            dialogs.showError(this, ErrorTexts.of(failure), tr("stats.error.save"))
        }
    }

    private fun setMomentumInVideo(selected: Boolean) {
        val dir = projectDir ?: return
        val updated = settings.copy(videoMomentum = selected)
        try {
            StatsIO.writeForProjectDir(dir, updated)
            settings = updated
            updatePreview()
        } catch (failure: Exception) {
            logger.warn(failure) { "Cannot save stats.json in $dir" }
            table.momentumCheck.isSelected = !selected
            dialogs.showError(this, ErrorTexts.of(failure), tr("stats.error.save"))
        }
    }

    private fun setInVideo(stat: MatchStat, selected: Boolean, check: InVideoCheck) {
        val dir = projectDir ?: return
        val updated = settings.withInVideo(stat, selected)
        try {
            StatsIO.writeForProjectDir(dir, updated)
            settings = updated
            table.rows[stat]?.showSelected(selected)
            table.showGroupCounts(settings::inVideo)
            updatePreview()
        } catch (failure: Exception) {
            logger.warn(failure) { "Cannot save stats.json in $dir" }
            check.isSelected = !selected
            dialogs.showError(this, ErrorTexts.of(failure), tr("stats.error.save"))
        }
    }

    private fun displayName(name: String, fallback: String) = name.trim().ifEmpty { fallback }

    /**
     * The player color, lighter when it is too dark for a dark theme and darker when it is too light for the Light theme.
     * The card in the video is always dark, so it makes its own color with [StatsCard.onPanel].
     */
    private fun parseColor(hex: String): Color =
        hex.removePrefix("#").toIntOrNull(16)?.let { Palette.readableOnSurface(Color(it)) } ?: Palette.FG

    private companion object {
        const val CARD_STATS = "stats"
        const val CARD_EMPTY = "empty"
        /** The space between two notes above the table. */
        const val NOTE_GAP = 8
    }
}
