package org.litvin.ui.tabs.stats

import org.litvin.projects.ProjectSource
import org.litvin.media.SourceVideo
import org.litvin.ui.commons.ErrorTexts
import io.github.oshai.kotlinlogging.KotlinLogging
import org.litvin.adjustments.AdjustmentsIO
import org.litvin.adjustments.AdjustmentsV1
import org.litvin.projects.ManifestIO
import org.litvin.scoring.MatchStats
import org.litvin.scoring.Outcome
import org.litvin.scoring.PointDetails
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoreV1
import org.litvin.scoring.ServerChanges
import org.litvin.scoring.PerPlayer
import org.litvin.scoring.RallyStats
import org.litvin.scoring.Sport
import org.litvin.stats.CardMap
import org.litvin.stats.AdvancedStats
import org.litvin.stats.CardStyle
import org.litvin.stats.DetectedRules
import org.litvin.stats.DetectedMaps
import org.litvin.stats.DetectedServers
import org.litvin.stats.DetectedStats
import org.litvin.stats.MapFilter
import org.litvin.stats.DetectionFacts
import org.litvin.stats.StatsFactsMaker
import org.litvin.stats.MatchStat
import org.litvin.stats.MatchSummary
import org.litvin.stats.ServerMarkFix
import org.litvin.stats.SummaryPoints
import org.litvin.stats.WorkAreas
import org.litvin.stats.StatRow
import org.litvin.stats.Momentum
import org.litvin.stats.StatRows
import org.litvin.stats.StatSection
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
import java.awt.Component
import java.awt.Container
import java.awt.Dimension
import java.awt.Graphics
import java.awt.GridLayout
import java.awt.LayoutManager
import java.awt.Point
import java.io.File
import javax.swing.BorderFactory
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.ScrollPaneConstants
import javax.swing.SwingUtilities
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
 * In the paid app, a project with an Advanced result shows the tab with the Advanced numbers
 * (design/stats-advanced/options-3.html): 60 % numbers and 40 % card, the rows in one column in the center, other
 * groups, and a row of group names under the player names. Without an Advanced result the tab stays the classic tab.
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
    /** Makes the facts of an Advanced result that has none ([StatsFactsMaker]); null with no lab. */
    private val factsMaker: StatsFactsMaker? = null,
    /** Runs [block] on the Swing thread (tests can run it at once). */
    private val onSwing: (() -> Unit) -> Unit = { block -> SwingUtilities.invokeLater(block) },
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

    /** True when the tab shows the Advanced numbers ([AdvancedStats.applies]). */
    private var advanced = false

    /** The facts of the Advanced result, or null without a facts file. The sums follow the points of the user. */
    private var facts: DetectionFacts? = null

    /**
     * The one filter of the bounce map and of the positions map. It stays while the app runs, for all projects (the
     * stats file does not keep it yet).
     */
    private var mapFilter = MapFilter.ALL

    /** Why the rows from the detection have no numbers: for example, the app still makes the facts. */
    private var factsReason: String? = null

    /** The projects for which [factsMaker] ran or runs in this session: one call for each project. */
    private val factsCalls = mutableMapOf<String, StatsFactsMaker.Outcome?>()

    private val cards = CardLayout()
    private val body = JPanel(cards)
    private val header = StatsTableHeader()
    private val coverage = CoverageNote()
    /** A separate note: the score has typed changes, so some statistics can be wrong. */
    private val overridesNote = CoverageNote("stats-overrides")

    /** A separate note: the detection sees the other player serving from a point on. A click opens that point. */
    private val serversNote = CoverageNote("stats-servers").apply {
        cursor = java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR)
        addMouseListener(object : java.awt.event.MouseAdapter() {
            override fun mouseClicked(e: java.awt.event.MouseEvent) {
                serversPointId?.let(onOpenPoint)
            }
        })
    }
    private var serversPointId: String? = null

    /** The index of the first point of the servers note ([DetectedServers.swapFrom]), or null without the note. */
    private var serveCheckFrom: Int? = null

    /**
     * The last server mark that the button of the servers note set, for its Undo: the point, the name of the server,
     * and the server marks before and after the change. Null when there is nothing to undo.
     */
    private data class ServerFix(val index: Int, val pointId: String, val name: String, val before: Map<String, Outcome>, val after: Map<String, Outcome>)

    private var serverFix: ServerFix? = null
    private val table = StatsTable(
        onScope = ::selectScope,
        onMomentumInVideo = ::setMomentumInVideo,
        onInVideo = ::setInVideo,
        onShortLimit = { value -> setPointLimits(settings.copy(shortPointMaxSeconds = value)) },
        onLongLimit = { value -> setPointLimits(settings.copy(longPointMinSeconds = value)) },
        onOpenPoint = { pointId -> onOpenPoint(pointId) },
        onMapFilter = ::setMapFilter,
        onMapInVideo = ::setMapInVideo,
    )
    private val jumpRow = SectionJumpRow(::jumpTo).apply { isVisible = false }
    private lateinit var tableScroll: JScrollPane
    private lateinit var sides: JPanel

    /** The group of the last click in the row of group names, and the scroll place that the click gave. */
    private var jump: Pair<StatSection, Int>? = null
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
        serverFix = null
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
        advanced = try {
            AdvancedStats.applies(File(dir))
        } catch (failure: Exception) {
            logger.warn(failure) { "Cannot read the detection result of $dir" }
            false
        }
        loadFacts(dir)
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

    /**
     * Reads the facts of the Advanced result of [dir]. When the file is not there, the maker makes it on its own thread
     * (one time for each project), and the rows from the detection show the reason meanwhile. No error window.
     */
    private fun loadFacts(dir: String) {
        factsReason = null
        facts = if (!advanced) null else try {
            DetectionFacts.forProject(File(dir))
        } catch (failure: Exception) {
            logger.warn(failure) { "Cannot read the detection facts of $dir" }
            factsReason = tr("stats.reason.factsFailed")
            return
        }
        if (!advanced || facts != null) return
        val maker = factsMaker
        if (maker == null) {
            factsReason = tr("stats.reason.noFacts")
            return
        }
        if (dir in factsCalls) {
            factsReason = reasonOf(factsCalls[dir])
            return
        }
        factsCalls[dir] = null
        factsReason = tr("stats.reason.readingShots")
        maker.makeLater(File(dir)) { outcome ->
            onSwing {
                factsCalls[dir] = outcome
                if (outcome is StatsFactsMaker.Outcome.Failed) logger.info { "No stats facts for $dir: ${outcome.missing} ${outcome.detail}" }
                // The user can be on another project or tab now: show the new numbers only on the same project
                if (projectDir == dir && report != null && isShowing) onActivated()
            }
        }
    }

    /** The reason of the rows from the detection after a call of the maker ([outcome] null: it still runs). */
    private fun reasonOf(outcome: StatsFactsMaker.Outcome?): String = when (outcome) {
        null -> tr("stats.reason.readingShots")
        is StatsFactsMaker.Outcome.Made -> tr("stats.reason.factsFailed")
        is StatsFactsMaker.Outcome.Failed -> when (outcome.missing) {
            StatsFactsMaker.Missing.NO_WORK, StatsFactsMaker.Missing.NO_SCRIPT, StatsFactsMaker.Missing.NO_RESULT -> tr("stats.reason.noFacts")
            StatsFactsMaker.Missing.FAILED -> tr("stats.reason.factsFailed")
        }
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
            setColumnHeaderView(StatsTableTop(header, table.scopeRow, jumpRow))
            columnHeader.background = Palette.BG
            setCorner(ScrollPaneConstants.UPPER_RIGHT_CORNER, HeaderCorner())
            horizontalScrollBarPolicy = ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED
            verticalScrollBar.unitIncrement = 16
            try { applyDarkScrollbar(this, Palette.BG) } catch (_: Throwable) { }
            viewport.addChangeListener { markSectionInView() }
        }
        tableScroll = scroll
        // The notes are above the table, so they stay visible: the values below are wrong when a note applies. One note
        // has its own box; two or more notes share one box with compact lines, so that the rows keep their room at a
        // window height of 700 (the manager, 2026-12-31).
        val notes = object : JPanel(null) {
            private fun shown() = listOf(coverage, overridesNote, serversNote).filter { it.isVisible }

            private fun shared(shown: List<CoverageNote>) = shown.size > 1

            private fun notesHeight(shown: List<CoverageNote>, width: Int): Int {
                shown.forEach { it.framed = !shared(shown) }
                return if (shared(shown)) shown.sumOf { it.heightForWidth(width) } + SHARED_PAD * 2
                else shown.sumOf { it.heightForWidth(width) } + NOTE_GAP * (shown.size - 1)
            }

            override fun getPreferredSize(): Dimension {
                val shown = shown()
                if (shown.isEmpty()) return Dimension(0, 0)
                val insets = insets
                val width = ((parent?.width ?: 0) - insets.left - insets.right).coerceAtLeast(1)
                return Dimension(width, notesHeight(shown, width) + insets.top + insets.bottom)
            }

            override fun doLayout() {
                val insets = insets
                val width = (this.width - insets.left - insets.right).coerceAtLeast(1)
                val shown = shown()
                notesHeight(shown, width)
                var y = insets.top + if (shared(shown)) SHARED_PAD else 0
                for (note in shown) {
                    val height = note.heightForWidth(width)
                    note.setBounds(insets.left, y, width, height)
                    y += height + if (shared(shown)) 0 else NOTE_GAP
                }
            }

            override fun paintComponent(g: Graphics) {
                super.paintComponent(g)
                if (!shared(shown())) return
                val g2 = UiKit.smooth(g)
                try {
                    val insets = insets
                    UiKit.paintBox(g2, insets.left, insets.top, width - insets.left - insets.right,
                        height - insets.top - insets.bottom, 6, Palette.YELLOW_TINT, Palette.YELLOW_LINE)
                } finally {
                    g2.dispose()
                }
            }
        }.apply {
            isOpaque = false
            border = BorderFactory.createEmptyBorder(12, StatsTable.PAD_LEFT, 8, 12)
            add(coverage)
            add(overridesNote)
            add(serversNote)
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
        // The two sides have the same width. The tab with the Advanced numbers gives 60 % to the numbers (setSides).
        sides = JPanel(GridLayout(1, 2)).apply {
            background = Palette.BG
            add(left)
            add(right)
        }
        return sides
    }

    /** Sets the layout of the two sides: the same width, or 60 % numbers and 40 % card for the Advanced numbers. */
    private fun setSides(advanced: Boolean) {
        if ((sides.layout is AdvancedSides) == advanced) return
        sides.layout = if (advanced) AdvancedSides() else GridLayout(1, 2)
        sides.revalidate()
    }

    /** The two sides of the tab with the Advanced numbers: 60 % numbers on the left, 40 % card on the right. */
    private class AdvancedSides : LayoutManager {
        override fun addLayoutComponent(name: String?, comp: Component?) = Unit
        override fun removeLayoutComponent(comp: Component?) = Unit

        private fun size(parent: Container, of: (Component) -> Dimension): Dimension {
            val parts = parent.components.map(of)
            val insets = parent.insets
            val width = parts.maxOfOrNull { it.width }?.let { it * 2 } ?: 0
            return Dimension(width + insets.left + insets.right, (parts.maxOfOrNull { it.height } ?: 0) + insets.top + insets.bottom)
        }

        override fun preferredLayoutSize(parent: Container) = size(parent) { it.preferredSize }
        override fun minimumLayoutSize(parent: Container) = size(parent) { it.minimumSize }

        override fun layoutContainer(parent: Container) {
            val insets = parent.insets
            val width = parent.width - insets.left - insets.right
            val height = parent.height - insets.top - insets.bottom
            val parts = parent.components
            if (parts.size < 2) return
            val left = Math.round(width * NUMBERS_SHARE).toInt()
            parts[0].setBounds(insets.left, insets.top, left, height)
            parts[1].setBounds(insets.left + left, insets.top, width - left, height)
        }

        private companion object {
            const val NUMBERS_SHARE = 0.6
        }
    }

    /** Scrolls the rows to the group [section] after a click on its name. */
    private fun jumpTo(section: StatSection) {
        val top = table.sectionTop(section) ?: return
        val viewport = tableScroll.viewport
        val max = (table.height - viewport.extentSize.height).coerceAtLeast(0)
        val y = top.coerceIn(0, max)
        jump = section to y
        jumpRow.select(section)
        viewport.viewPosition = Point(viewport.viewPosition.x, y)
    }

    /**
     * Marks the name of the group in view: the last group whose title is at the top of the rows or above it. At the end of
     * the rows, the last group. After a click on a name, the clicked name stays marked until the rows scroll again.
     */
    private fun markSectionInView() {
        if (!advanced) return
        val sections = table.shownSections()
        if (sections.isEmpty()) return
        val viewport = tableScroll.viewport
        val y = viewport.viewPosition.y
        jump?.let { (section, jumpY) ->
            if (y == jumpY) {
                jumpRow.select(section)
                return
            }
        }
        jump = null
        var current = sections.first()
        for (section in sections) {
            val top = table.sectionTop(section) ?: continue
            if (top - y <= SECTION_MARK_OFFSET) current = section
        }
        if (y > 0 && y + viewport.extentSize.height >= table.height - 2) current = sections.last()
        jumpRow.select(current)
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
        table.useAdvancedLayout(advanced)
        cardColumn.showStrip = advanced
        // The narrow "In video" lane of the mockup, for the header and the rows (columnsAt)
        putClientProperty(COMPACT_LANE_PROPERTY, advanced)
        header.maxRowWidth = table.maxRowWidth
        jumpRow.isVisible = advanced
        setSides(advanced)
        // One set is the same as the match, so the Match / Set control shows only when there are two sets or more.
        if (report.sets.size < 2) scope = 0
        table.showScopes(report.setScores(), scope, report.hasRallyGames)
        val stats = if (scope == 0) report.match else report.sets[scope - 1]
        coverage.lines = listOfNotNull(
            // The points as the Points tab counts them: a serve fault clip is a part of its point, not a point with no winner
            report.pointCount(scopeRange(report)).let { total ->
                tr("stats.coverage.scored", "scored" to stats.scoredPoints, "total" to total).takeIf { stats.scoredPoints < total }
            },
            report.pointCount(report.points.size - report.pointsAfterMatchEnd until report.points.size).let { count ->
                tr("stats.coverage.afterEnd", "count" to count).takeIf { count > 0 }
            },
        )
        overridesNote.lines = listOfNotNull(tr("stats.coverage.overrides").takeIf { report.hasScoreOverrides })
        // The app only suggests: the note changes nothing in the score
        // The note compares the detection with the servers of the scoreboard (the score as ScoringEngine counts it).
        // The statistics use their own servers, corrected at the typed scores: the summary waits for a check only when
        // those servers disagree with the detection too.
        val swapFrom = facts?.let { DetectedServers.of(it, report.points, report.scoreTimeline).swapFrom }
        serveCheckFrom = facts?.let { DetectedServers.of(it, report.points, report.timeline).swapFrom }
        showServersNote(report, swapFrom, names)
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
        val detected = facts?.let { DetectedStats.of(it, report.points, report.score.outcomes, report.score.details, scopeRange(report)) }
        val rows = StatRows.build(
            stats, report.score.rules.normalized(), settings, report.score.sport, detected, factsReason,
            ratingsWait = report.ratingsWait(scopeRange(report), facts),
        )
        table.sport = report.score.sport
        table.showStats(rows.map { it.stat })
        jumpRow.show(table.shownSections(), report.score.sport)
        for (row in rows) {
            table.rows[row.stat]?.show(row, description(row.stat, report.score.sport), settings.inVideo(row.stat), colors)
        }
        table.showGroupCounts(settings::inVideo)
        showSummary(report, stats, rows, detected, colors)
        showMaps(report, colors)
        table.revalidate()
        table.repaint()
        tableScroll.columnHeader?.view?.revalidate()
        if (advanced) SwingUtilities.invokeLater { markSectionInView() }
    }

    /**
     * The note about the servers. With [swapFrom], the note says that the detection sees the other player serving from
     * that point on, and a button sets that player as the server of the point (the manager, 2027-01-01). After a click,
     * the note says who serves now and has an Undo button. Nothing changes without a click.
     */
    private fun showServersNote(report: StatsReport, swapFrom: Int?, names: PerPlayer<String>) {
        val fix = serverFix
        val scoreServer = swapFrom?.let { report.scoreTimeline.serverOfPoint.getOrNull(it) }
        when {
            swapFrom != null -> {
                serversPointId = report.points.getOrNull(swapFrom)?.id
                // The statistics already have the server of the detection: only the scoreboard is wrong
                val statsServer = report.timeline.serverOfPoint.getOrNull(swapFrom)
                val key = if (statsServer != null && statsServer != scoreServer) "stats.coverage.scoreboardServer" else "stats.coverage.otherServer"
                serversNote.lines = listOf(tr(key, "point" to report.pointNumber(swapFrom)))
                if (scoreServer == null) {
                    serversNote.setAction(null)
                } else {
                    val server = 3 - scoreServer
                    serversNote.setAction(tr("stats.coverage.setServer", "name" to names[server])) { setServer(swapFrom, server, names[server]) }
                }
            }
            fix != null -> {
                serversPointId = fix.pointId
                serversNote.lines = listOf(tr("stats.coverage.serverSet", "name" to fix.name, "point" to report.pointNumber(fix.index)))
                serversNote.setAction(tr("stats.coverage.undo")) { undoServer(fix) }
            }
            else -> {
                serversPointId = null
                serversNote.lines = emptyList()
                serversNote.setAction(null)
            }
        }
    }

    /**
     * Sets [server] as the server of the point at [index]: a normal server mark ([ServerMarkFix]), as the serve button
     * of the Points tab sets it. When points then get another winner (an ace or a double fault), the user confirms first.
     */
    private fun setServer(index: Int, server: Int, name: String) {
        val dir = projectDir ?: return
        val report = report ?: return
        val current = readScore(dir) ?: return
        val updated = ServerMarkFix.withServer(report.points, current, index, server)
        if (updated != current) {
            val preview = runCatching { ServerChanges.preview(report.points, current, updated) }.getOrNull()
            if (preview != null && !dialogs.confirm(this, tr("stats.coverage.setServer.confirm"), tr("points.serverChange.title"))) return
            if (!writeScore(dir, updated)) return
            serverFix = ServerFix(index, report.points[index].id, name, current.serverMarks, updated.serverMarks)
        }
        onActivated()
    }

    /** Puts back the server marks from before [fix], when nothing changed them since. */
    private fun undoServer(fix: ServerFix) {
        val dir = projectDir ?: return
        val report = report ?: return
        serverFix = null
        val current = readScore(dir) ?: return
        if (current.serverMarks == fix.after) {
            writeScore(dir, PointDetails.resolve(report.points, current.copy(serverMarks = fix.before)))
        }
        onActivated()
    }

    private fun readScore(dir: String): ScoreV1? = try {
        ScoreIO.readForProjectDir(dir)
    } catch (failure: Exception) {
        logger.warn(failure) { "Cannot read the score of $dir" }
        dialogs.showError(this, ErrorTexts.of(failure))
        null
    }

    private fun writeScore(dir: String, score: ScoreV1): Boolean = try {
        ScoreIO.writeForProjectDir(dir, score)
        true
    } catch (failure: Exception) {
        logger.warn(failure) { "Cannot write the score of $dir" }
        dialogs.showError(this, ErrorTexts.of(failure))
        false
    }

    /**
     * Shows the match summary in words (B-74) of the scope, only on the tab with the Advanced numbers. With too little
     * data, the summary is hidden.
     */
    private fun showSummary(report: StatsReport, stats: MatchStats, rows: List<StatRow>, detected: DetectedStats?, colors: PerPlayer<Color>) {
        val setScores = report.setScores()
        val score = report.score
        // A set before the note keeps its serve numbers
        val serveCheck = serveCheckFrom?.takeIf { it <= scopeRange(report).last }
        val pointsOf = SummaryPoints(
            report.points, score.outcomes, score.details, report.timeline, score.rules.normalized(), scopeRange(report), settings, detected,
        )
        val summary = if (!advanced) null else {
            val areas = WorkAreas(
                report.points, score.outcomes, score.details, report.timeline, score.rules.normalized(), scopeRange(report),
                report.setRanges, settings, detected, serveCheck = serveCheck != null,
            )
            MatchSummary.of(
                stats, rows, if (scope == 0) setScores else listOfNotNull(setScores.getOrNull(scope - 1)), scope > 0, settings, detected,
                serveCheck, work = areas.lines(1) + areas.lines(2), ended = report.scopeEnded(scope),
                // A table tennis game is an engine set: the sentence of the sets is only for sets
                setWinners = if (report.hasRallyGames) emptyList() else report.setWinners(),
                unsure = pointsOf.unsureTopics(),
            )
        }
        val names = PerPlayer(
            displayName(score.player1Name, score.sport.defaultSideName(1)),
            displayName(score.player2Name, score.sport.defaultSideName(2)),
        )
        val title = tr(if (scope == 0) "stats.summary.title" else "stats.summary.title.set")
        fun open(index: Int): (() -> Unit)? = report.points.getOrNull(index)?.id?.let { id -> { onOpenPoint(id) } }
        table.summary.show(
            title,
            summary?.lines(names, pointsOf, report::pointNumber).orEmpty().map { line ->
                SummaryRow.Item(
                    line.text, if (line.player == 0) null else colors[line.player], ring = line.weak,
                    onClick = line.pointIndex?.let(::open),
                    // The line of the serve check opens its one point; a sentence about a player shows its points
                    points = if (line.player == 0) emptyList() else line.points.mapNotNull { index ->
                        open(index)?.let { SummaryRow.PointLink(report.pointNumber(index), it) }
                    },
                    heading = line.heading,
                )
            },
            tr("stats.summary.points"),
        )
    }

    /** Shows the maps of the scope with [mapFilter], or hides them without facts. */
    private fun showMaps(report: StatsReport, colors: PerPlayer<Color>) {
        val score = report.score
        val names = PerPlayer(
            displayName(score.player1Name, score.sport.defaultSideName(1)),
            displayName(score.player2Name, score.sport.defaultSideName(2)),
        )
        val range = scopeRange(report)
        val maps = facts?.let { DetectedMaps.of(it, report.points, score.outcomes, score.details, range, mapFilter,
            DetectedServers.of(it, report.points, report.timeline).servers) }
        val directions = facts?.let { DetectedStats.of(it, report.points, score.outcomes, score.details, range).serveDirections }
        // The scope before the filter: "Match", or "Set 1 6-4"
        val scopeText = if (scope == 0) tr("stats.scope.match") else
            listOf(tr("override.set", "number" to scope), report.setScores().getOrElse(scope - 1) { "" }).filter { it.isNotEmpty() }.joinToString(" ")
        table.showMaps(names, colors, maps, directions, mapFilter, settings::inVideo, scopeText)
    }

    private fun setMapFilter(filter: MapFilter) {
        if (mapFilter == filter) return
        mapFilter = filter
        val report = report ?: return
        showMaps(report, playerColors())
        table.repaint()
    }

    /** The clips of the scope: the match without the points after its end, or one set. */
    private fun scopeRange(report: StatsReport): IntRange = StatsCard.range(report, scope)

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
        MatchStat.AVERAGE_SERVE_SPEED -> tr("stats.description.serveSpeed", "min" to DetectedRules.MIN_VALUES)
        MatchStat.AVERAGE_SHOT_SPEED -> tr("stats.description.shotSpeed", "min" to DetectedRules.MIN_VALUES)
        MatchStat.SERVES_WIDE, MatchStat.SERVES_BODY, MatchStat.SERVES_T ->
            tr("stats.description.serveDirection", "points" to DetectedRules.MIN_POINTS_FOR_WIN)
        MatchStat.AVERAGE_DEPTH -> tr("stats.description.depth")
        MatchStat.DEEP_BALLS -> tr("stats.description.deepBalls", "metres" to DetectedStats.DEEP_METRES.toInt())
        MatchStat.AVERAGE_RALLY_LENGTH -> tr("stats.description.rallyLength", "min" to DetectedRules.MIN_VALUES)
        MatchStat.POINTS_WON_1_4_SHOTS, MatchStat.POINTS_WON_5_8_SHOTS, MatchStat.POINTS_WON_9_SHOTS ->
            tr("stats.description.lengthGroup", "min" to DetectedRules.MIN_POINTS_FOR_WIN)
        MatchStat.ERRORS_NET, MatchStat.ERRORS_LONG, MatchStat.ERRORS_WIDE -> tr("stats.description.errorKindDetected").takeIf { facts != null }
        else -> null
    }

    /** The table tennis explanation of a row (TT-9, TT-20, TT-21), or null when the tennis text is correct. */
    private fun tableTennisDescription(stat: MatchStat): String? = when (stat) {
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
            StatsCard.content(report, settings, scope, facts).let { it to StatsCard.pages(it) }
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

    /** Puts the map [map] on a card page of its own, or takes it off. */
    private fun setMapInVideo(map: CardMap, selected: Boolean, check: InVideoCheck) {
        val dir = projectDir ?: return
        val updated = settings.withInVideo(map, selected)
        try {
            StatsIO.writeForProjectDir(dir, updated)
            settings = updated
            updatePreview()
        } catch (failure: Exception) {
            logger.warn(failure) { "Cannot save stats.json in $dir" }
            check.isSelected = !selected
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
        const val SHARED_PAD = 4
        /** A group is in view when its title is at most this far under the top of the rows (the mockup: 40 px). */
        const val SECTION_MARK_OFFSET = 40
    }
}
