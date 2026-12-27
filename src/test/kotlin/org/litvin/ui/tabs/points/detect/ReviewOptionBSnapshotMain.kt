package org.litvin.ui.tabs.points.detect

import org.litvin.adjustments.AdjustmentsV1
import org.litvin.autodetect.DeclinedPoint
import org.litvin.autodetect.DetectDeclined
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectJson
import org.litvin.autodetect.DetectResult
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.DetectedRally
import org.litvin.autodetect.EndsRecord
import org.litvin.autodetect.ImportRecord
import org.litvin.autodetect.ImportRow
import org.litvin.i18n.AppLanguage
import org.litvin.i18n.I18n
import org.litvin.i18n.Messages
import org.litvin.media.MediaScreen
import org.litvin.points.AutoKind
import org.litvin.points.AutoMarkV1
import org.litvin.points.PointV1
import org.litvin.scoring.Outcome
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoreV1
import org.litvin.ui.flow.fakes.FakeMediaPlayer
import org.litvin.ui.tabs.points.PointsScoring
import org.litvin.ui.tabs.points.ui.ScoreSettingsEditor
import org.litvin.ui.tabs.points.ui.ScorePlayers
import java.awt.Component
import java.awt.Container
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import javax.swing.JFrame
import javax.swing.JList
import javax.swing.SwingUtilities

/**
 * S2 (option B "Focus card" of the review, the user, 2026-12-16): the review in each state of the design
 * (design/detect-wizard-redesign/step-6-review.html: point, gap-row, ends-question, all-reviewed), in each language
 * and work area, at the scale of this JVM (start it with -Dsun.java2d.uiScale=1.25).
 *
 * The review has the size of the Detect tab in a maximized main window: the work area less the sidebar and the title
 * bar ([SIDEBAR], [FRAME_Y]). A match of 38 points with a scoring, one point removed as a fault serve, and sure serves of
 * the run (for the first-server question). For each page it writes `<out>/review-<w>x<h>-<lang>-<state>.png` and lists
 * the texts that do not fit ([WizardFit.fitProblems]) and a list with less than [MIN_ROWS] rows. The exit code is 1 on a
 * problem.
 *
 * Usage: ReviewOptionBSnapshotMain <out> [<w>x<h> ...]; -Dwizard.languages=en,ru,... (default: en).
 *
 * With -Dreview.minSide=true it also finds, for each page, the smallest width of the side panel (the list and its
 * buttons) where all its parts fit ([minSide]), and prints the largest of them (the user, 2026-12-18: the list gets the
 * smallest width that fits in all languages, and the video gets the rest).
 */
object ReviewOptionBSnapshotMain {
    /** The work areas of the check, as in [WizardScaleSnapshotMain]. */
    private val AREAS = listOf(1536 to 912, 1440 to 780, 1280 to 700)

    /** The Detect tab of a maximized main window is this much smaller than the work area (the sidebar, the title bar). */
    private const val SIDEBAR = 95
    private const val FRAME_Y = 67
    /** The manager (2026-12-18): at least about 5 list rows at 1280x700, also with a run warning and a warning card. */
    private const val MIN_ROWS = 5
    private val MIN_SIDE = System.getProperty("review.minSide") == "true"
    private val minSides = LinkedHashMap<String, Int>()
    private val rowNotes = HashMap<String, String>()

    /** The least space between the serve side and the gap of a row. */
    private const val SIDE_TO_GAP = 8

    /** "overlap" (the user, 2026-12-17): point 11 goes over point 12, and point 11 is selected (it has no serve warning). */
    /**
     * "warning-end" and "warning-ends" (the user, 2026-12-17): the warning card of the selected point, with the warning
     * on the server end inside the game, or with the warning across games (and its answer and Dismiss buttons, the
     * user, 2026-12-27). "collapsed-warning-ends": the warning across games with the list collapsed.
     */
    /**
     * "collapsed" (the user, 2026-12-18): the list is collapsed, and its buttons are under the video. "warning-side" and
     * "warning-side-dismissed": the serve side warning of the selected point, before and after its Dismiss.
     */
    /**
     * "warning-row" (the user, 2026-12-27; design/review-warning-row): the point after the point with the warning is
     * selected, and the pointer is over the row with the warning. -Dreview.theme=LIGHT: the page in this theme of the app.
     */
    /**
     * "finish-..." (the user, 2026-12-27; design/review-finish): all points are reviewed and 3 possible points are open.
     * "finish-clean" and "finish-warnings" have the window of the end of the review over the page. "finish-after" is the
     * page after "Check possible points", "finish-point" with a point selected, "finish-collapsed" with the list hidden.
     */
    private val STATES = listOf(
        "point", "gap-row", "ends-question", "all-reviewed", "overlap", "warning-end", "warning-ends",
        "finish-clean", "finish-warnings", "finish-after", "finish-point", "finish-collapsed",
        "collapsed", "warning-side", "warning-row", "warning-side-dismissed", "collapsed-warning", "collapsed-warning-board-top", "collapsed-warning-board-bottom",
        "collapsed-warning-ends",
    ).filter { state -> System.getProperty("review.states")?.split(",")?.contains(state) ?: true }

    @JvmStatic
    fun main(args: Array<String>) {
        // The look of the app (FlatLaf), as SwingMainApp sets it: with no look, a list is a default Swing list
        SwingUtilities.invokeAndWait { org.litvin.ui.commons.AppLook.start(System.getProperty("review.theme")?.let(org.litvin.ui.commons.AppTheme::valueOf) ?: org.litvin.ui.commons.AppTheme.DEFAULT) }
        val out = File(args[0]).apply { mkdirs() }
        val areas = args.drop(1).map { a -> a.split('x').let { it[0].toInt() to it[1].toInt() } }.ifEmpty { AREAS }
        val languages = System.getProperty("wizard.languages")?.split(",")?.map(String::trim) ?: listOf("en")
        var problems = 0
        for (code in languages) {
            I18n.install(Messages.of(AppLanguage.entries.first { it.code == code }))
            println("language $code")
            for ((w, h) in areas) for (state in STATES) problems += page(out, w, h, code, state)
        }
        if (MIN_SIDE) {
            minSides.entries.groupBy { it.key.substringBefore(' ') }.forEach { (code, pages) ->
                val worst = pages.maxBy { it.value }
                println("min side $code: ${worst.value} px (${worst.key}); ${rowNotes[code]}")
            }
            minSides.maxByOrNull { it.value }?.let { println("MIN SIDE ALL LANGUAGES: ${it.value} px (${it.key})") }
        }
        println(if (problems == 0) "ALL PAGES FIT" else "$problems FIT PROBLEMS")
        System.exit(if (problems == 0) 0 else 1)
    }

    /** The 38 points of the design: a seeded match, about 5 to 14 s each, with gaps of 5 to 14 s. */
    internal fun points(): List<PointV1> {
        val random = java.util.Random(7)
        var t = 9_000
        return (1..38).map { n ->
            val length = if (n == 1) 13_000 else 4_000 + random.nextInt(10) * 1_000
            if (n > 1) t += if (n == 3) 38_000 else if (n == 2) 24_000 else 5_000 + random.nextInt(9) * 1_000
            PointV1(id = "p$n", startMs = t, endMs = t + length, favorite = n % 5 == 1, auto = AutoMarkV1(AutoKind.RALLY, null, false)).also { t += length }
        }
    }

    internal class Host(var list: List<PointV1>, val scoring: PointsScoring) : ReviewPoints {
        override val players = ScorePlayers("M. Espinoza", "Seba H.")
        override fun points() = list.sortedBy { it.startMs }
        override val matchRangeMs: LongRange? = null
        override fun winnerOf(pointId: String) = scoring.outcomeSet(pointId) ?: Outcome.NONE
        override fun winnerSet(pointId: String) = scoring.outcomeSet(pointId)
        override fun scoreboardAt(timeMs: Long) = scoring.scoreboardAt(timeMs)
        override fun markup(onScoreChanged: () -> Unit): ReviewMarkup {
            val markup = ReviewMarkup(scoring.reviewScoring {})
            scoring.reviewShown(ReviewRenderer { markup.render(); onScoreChanged() })
            return markup
        }
        override fun switchServer(pointId: String) = scoring.switchServerOf(pointId)
        override fun setServer(pointId: String, player: Int) = scoring.setServerOf(pointId, player)
        override fun gameMarks() = scoring.gameMarks()
        override fun serverOf(pointId: String) = scoring.serverOf(pointId)
        override fun gamePlaces() = scoring.gamePlaces()
        override fun serveSideOf(pointId: String) = scoring.serveSideOf(pointId)
        override fun setBounds(pointId: String, startMs: Long, endMs: Long) = true
        override fun deletePoint(pointId: String) {
            list = list.filter { it.id != pointId }
        }
        override fun addPoint(startMs: Long, endMs: Long): String? = null
        override fun markChecked(pointIds: Collection<String>) {
            list = list.map { if (it.id in pointIds && it.auto != null) it.copy(auto = it.auto.copy(checked = true)) else it }
        }

        // S5 (the manager, 2026-12-18): a warning of the run in the review header: the few-courts warning, the longest serve
        // warning (the user's Set 3). -Dreview.runWarnings=false shows no warning.
        override fun warnings() = if (System.getProperty("review.runWarnings") == "false") emptyList() else
            listOf("${org.litvin.autodetect.rough.OnnxRoughRunner.FEW_COURTS_WARNING} 5 of 49")
    }


    private fun page(out: File, areaWidth: Int, areaHeight: Int, code: String, state: String): Int {
        val dir = Files.createTempDirectory("review-option-b").toFile()
        var found = 0
        try {
            val points = points().let { all ->
                if (state != "overlap") all else all.map { if (it.id == "p11") it.copy(endMs = all[11].startMs + 4_000) else it }
            }
            ScoreIO.writeForProjectDir(dir.path, ScoreV1(scoreSettingsReviewed = true))
            // The run: sure serves at the first point of the first 3 games, for the first-server question
            val folder = File(dir, DetectImport.FOLDER).apply { mkdirs() }
            val seen = listOf(0, 4, 8).map { i -> i to DetectedRally(start = points[i].startMs / 1000.0, end = points[i].endMs / 1000.0, serverNear = i != 4, serveSide = "deuce", serveSure = true) }
            DetectJson.mapper.writeValue(File(folder, "result-1.json"), DetectResult(
                settings = mapOf("level" to "basic", "mode" to "rough"), rallies = seen.map { it.second }, deepSearch = if (state.startsWith("finish")) possiblePoints(points) else null,
            ))
            DetectJson.mapper.writeValue(
                File(folder, "import-1.json"),
                ImportRecord("2026-12-16T10:00:00", "result-1.json", DetectSettings(), seen.mapIndexed { k, (i, _) -> ImportRow(k, pointId = points[i].id) }),
            )
            // The point after point 2 that the fault rule removed (17 s)
            val removedStart = points[1].endMs + 3_000
            DetectDeclined.addAll(dir, listOf(DeclinedPoint(
                pointId = "r1", pointStartMs = removedStart, pointEndMs = removedStart + 17_000, kind = "RALLY",
                rallyStart = removedStart / 1000.0, rallyEnd = (removedStart + 17_000) / 1000.0,
                reason = "fault", removedBy = DeclinedPoint.REMOVED_BY_RULE, kept = if (state == "all-reviewed" || state.startsWith("finish")) true else null,
            )))
            if (state != "ends-question") EndsRecord.write(dir, EndsRecord(skipped = true))
            SwingUtilities.invokeAndWait {
                val scoring = PointsScoring(
                    onStep = {}, onToggleFavorite = {}, onScoreChanged = {}, onError = {}, onOverlayChanged = {},
                    onScoreRequest = {}, loadFrame = {}, scoreSettingsEditor = ScoreSettingsEditor { _, current -> current },
                )
                scoring.load(dir.path)
                scoring.setPoints(points)
                val host = Host(points, scoring)
                val reviewed = when (state) {
                    "ends-question" -> 0
                    "all-reviewed", "finish-clean", "finish-warnings", "finish-after", "finish-point", "finish-collapsed" -> 38
                    else -> 12
                }
                var fake = FakeMediaPlayer(MediaScreen.REPLAY_EDITOR)
                fun build() = RoughReview(fake, File("video.mp4"), AdjustmentsV1(), host, "p1", dir, labelMode = false) {}.apply {
                    stepLabel = org.litvin.i18n.tr("detect.review.step", "n" to 6, "of" to 6, "step" to WizardTexts.ROW_REVIEW)
                }
                var review = build()
                // The winners and the checks of the reviewed points: Q or E, then R, as the user does
                fun key(k: String) = review.actionMap.get("review.$k").actionPerformed(null)
                // "finish-...": the last 2 points have no winner, so the match ends with the set
                repeat(reviewed.coerceAtMost(37)) { i -> key(if (state.startsWith("finish") && i == 36) "W" else if (i % 3 == 1) "E" else "Q"); key("R") }
                // The serves of the run come from the score of these winners: a new review reads them
                if (state.startsWith("warning") || state.startsWith("collapsed-warning")) {
                    val across = state == "warning-ends" || state == "collapsed-warning-ends"
                    val side = state.startsWith("warning-side") || state == "warning-row" || (state.startsWith("collapsed-warning") && !across)
                    val at = if (side) sideServes(dir, points, scoring) else warningServes(dir, points, scoring, across = across)
                    review.close()
                    fake = FakeMediaPlayer(MediaScreen.REPLAY_EDITOR)
                    review = build()
                    review.selectPoint(if (state == "warning-row") "p${at.drop(1).toInt() + 1}" else at)
                }
                if (state == "all-reviewed" || state.startsWith("finish")) { key(if (state == "all-reviewed") "Q" else "W"); host.markChecked(listOf("p38")); review.pointsChanged() }
                when (state) {
                    "gap-row" -> (review.descendants().first { it.name == "review-list" } as JList<*>).let { list ->
                        list.selectedIndex = (0 until list.model.size).first { list.model.getElementAt(it).toString().startsWith("RemovedItem") }
                    }
                    "all-reviewed" -> review.selectPoint("p38")
                    "finish-clean", "finish-warnings" -> review.selectPoint("p38")
                    "finish-after" -> review.nextLongGap()
                    "finish-point" -> review.selectPoint("p12")
                    "finish-collapsed" -> { review.setSideCollapsed(true); review.nextLongGap() }
                    "ends-question" -> review.selectPoint("p1")
                    "overlap" -> review.selectPoint("p11")
                    "collapsed", "collapsed-warning", "collapsed-warning-board-top", "collapsed-warning-board-bottom", "collapsed-warning-ends" -> review.setSideCollapsed(true)
                    "warning-side-dismissed" -> review.dismissWarning()
                }
                val frame = JFrame().apply {
                    contentPane = review
                    setSize(areaWidth - SIDEBAR, areaHeight - FRAME_Y)
                    addNotify()
                    validate()
                }
                fun lay(c: Container) {
                    c.doLayout()
                    c.components.filterIsInstance<Container>().forEach(::lay)
                }
                lay(review)
                frame.validate()
                if (state == "warning-row") (review.descendants().first { it.name == "review-list" } as JList<*>).let { list ->
                    val row = list.getCellBounds(list.selectedIndex, list.selectedIndex)
                    list.scrollRectToVisible(java.awt.Rectangle(0, row.y - 40, 1, 40))
                    list.dispatchEvent(java.awt.event.MouseEvent(list, java.awt.event.MouseEvent.MOUSE_MOVED, 0, 0, 20, row.y - 16, 0, false))
                }
                val problems = WizardFit.fitProblems(review).toMutableList()
                problems += overlaps(review)
                val list = review.descendants().first { it.name == "review-list" } as JList<*>
                problems += staleRows(list)
                problems += cutKeys(review)
                val rows = list.parent.height / 32
                if (rows < MIN_ROWS && !review.sideCollapsed) problems += "the list shows $rows rows (${list.parent.height} px)"
                found = problems.size
                println("$areaWidth x $areaHeight $code $state: review ${review.width}x${review.height}, list ${list.parent.height} px; " +
                    if (problems.isEmpty()) "all fits" else problems.joinToString("; "))
                val scale = frame.graphicsConfiguration.defaultTransform.scaleX
                val image = BufferedImage((review.width * scale).toInt(), (review.height * scale).toInt(), BufferedImage.TYPE_INT_RGB)
                val g = image.createGraphics()
                g.scale(scale, scale)
                review.printAll(g)
                val board = when (state) {
                    "collapsed-warning-board-top" -> true
                    "collapsed-warning-board-bottom" -> false
                    else -> null
                }
                problems += paintChips(g, review, fake.component, review.chipsForTest, review.videoWarningForTest, board)
                if (problems.size > found) println("  $state: ${problems.drop(found)}")
                if (state == "finish-clean" || state == "finish-warnings") {
                    problems += paintFinishWindow(g, review, ReviewFinishFacts(
                        points.size, 3, if (state == "finish-warnings") 2 else 0, ReviewFinish.text(host.gameMarks().values.toList(), ended = true, host.players::name),
                    ))
                }
                found = problems.size
                g.dispose()
                ImageIO.write(image, "png", File(out, "review-${areaWidth}x$areaHeight-$code-$state.png"))
                if (MIN_SIDE && !review.sideCollapsed) minSides["$code $state ${areaWidth}x$areaHeight"] = minSide(review, code)
                review.close()
                frame.dispose()
            }
        } finally {
            dir.deleteRecursively()
        }
        return found
    }

    /** 3 possible points of the serve search, in the long gaps after points 1 and 2. */
    private fun possiblePoints(points: List<PointV1>) = org.litvin.autodetect.DeepSearchRecord(
        ran = true, engine = "fake", gaps = 3,
        finds = listOf(points[0].endMs + 9_000, points[1].endMs + 5_000, points[1].endMs + 20_000)
            .map { org.litvin.autodetect.DeepFind(toss = it / 1000.0, end = it / 1000.0 + 5) },
    )

    /** The window of the end of the review over the dimmed page, with a simple title bar. Gives its fit problems. */
    private fun paintFinishWindow(g: java.awt.Graphics2D, review: RoughReview, facts: ReviewFinishFacts): List<String> {
        val dialog = ReviewFinishDialog.build(null, facts) {}
        val content = dialog.contentPane as javax.swing.JComponent
        val x = (review.width - content.width) / 2
        val y = (review.height - content.height) / 2
        val bar = 32
        g.color = java.awt.Color(0, 0, 0, 110)
        g.fillRect(0, 0, review.width, review.height)
        g.color = java.awt.Color(0x2B2B2B)
        g.fillRect(x, y - bar, content.width, bar)
        g.color = java.awt.Color(0xE0E0E0)
        g.font = org.litvin.ui.commons.UiKit.font(12f)
        g.drawString(dialog.title, x + 12, y - bar + 21)
        g.translate(x, y)
        content.printAll(g)
        g.translate(-x, -y)
        g.color = java.awt.Color(0x474747)
        g.drawRect(x - 1, y - bar - 1, content.width + 1, content.height + bar + 1)
        val problems = WizardFit.fitProblems(content) + overlaps(content)
        dialog.dispose()
        return problems.map { "window: $it" }
    }

    /**
     * The chips over the video, as the mpv overlay draws them ([ReviewChipsAss]): the fake player has no overlay. The
     * video is 16:9 in the player, as mpv fits it. A bright sample picture is behind the chips (the manager, 2026-12-17:
     * the contrast of the chips on a bright frame): a near-white wall at the top, where the chips are, and a court below.
     */
    private fun paintChips(
        g: java.awt.Graphics2D, review: RoughReview, video: Component, chips: List<VideoChip>, warning: String? = null,
        /** A scoreboard at the left of the video: at the top (true), at the bottom (false), or none (null). */
        boardTop: Boolean? = null,
    ): List<String> {
        if (!video.isShowing && video.width == 0) return emptyList()
        val box = SwingUtilities.convertRectangle(video.parent, video.bounds, review)
        val w = minOf(box.width.toDouble(), box.height * 16.0 / 9.0)
        val h = w * 9.0 / 16.0
        val area = java.awt.geom.Rectangle2D.Double(box.x + (box.width - w) / 2, box.y + (box.height - h) / 2, w, h)
        g.color = java.awt.Color(0xF2F2EE)
        g.fill(area)
        g.color = java.awt.Color(0xC9CDD2)
        g.fill(java.awt.geom.Rectangle2D.Double(area.x, area.y + h * 0.45, w, h * 0.55))
        g.color = java.awt.Color(0x5F8FC4)
        g.fill(java.awt.geom.Rectangle2D.Double(area.x + w * 0.15, area.y + h * 0.55, w * 0.7, h * 0.4))
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.font = org.litvin.ui.commons.UiKit.font(12f, org.litvin.ui.commons.UiKit.Weight.SEMIBOLD)
        val metrics = g.fontMetrics
        // A scoreboard box of the usual size (about 30 % of the width), 12 px from the left and the top or the bottom edge
        val board = boardTop?.let { top ->
            val bw = area.width * 0.3
            val bh = area.height * 0.11
            java.awt.geom.Rectangle2D.Double(area.x + 12, if (top) area.y + 12 else area.y + area.height - 12 - bh, bw, bh)
        }
        board?.let {
            g.color = java.awt.Color(0x1B1B1B)
            g.fill(it)
            g.color = java.awt.Color.WHITE
            g.drawString("SCOREBOARD", (it.x + 10).toFloat(), (it.y + it.height / 2 + 4).toFloat())
        }
        val placed = ReviewChipsAss.place(chips, area, board = board)
        val label = warning?.let { ReviewChipsAss.placeWarning(it, area, board = board, chips = placed) }
        (placed + listOfNotNull(label)).forEach { p ->
            val fill = p.chip.fill
            g.color = java.awt.Color(fill.red, fill.green, fill.blue, (p.chip.fillOpacity * 255).toInt())
            g.fill(java.awt.geom.RoundRectangle2D.Double(p.x, p.y, p.width, p.height, p.height, p.height))
            g.color = p.chip.ink
            val text = p.chip.text
            g.drawString(text, (p.x + (p.width - metrics.stringWidth(text)) / 2).toFloat(), (p.y + (p.height + metrics.ascent - metrics.descent) / 2).toFloat())
        }
        // The warning label of a collapsed list: it shows, and it is not on the scoreboard or a chip
        val problems = ArrayList<String>()
        if (review.sideCollapsed && warning == null && review.descendants().any { it.name == "review-dock-dismiss" && it.isVisible }) problems += "no warning label over the video"
        label?.let { l ->
            val box = java.awt.geom.Rectangle2D.Double(l.x, l.y, l.width, l.height)
            if (board != null && box.intersects(board)) problems += "the warning label covers the scoreboard"
            if (placed.any { box.intersects(it.x, it.y, it.width, it.height) }) problems += "the warning label covers a chip"
            if (!area.contains(box)) problems += "the warning label is outside the video"
            if (boardTop == false && l.y > area.centerY) problems += "the warning label is not at the top with the scoreboard at the bottom"
            if (boardTop != false && l.y < area.centerY) problems += "the warning label is not at the bottom"
        }
        return problems
    }

    /**
     * Writes sure serves of the run for the first 12 points (with their winners) so that a point gets the end warning
     * (the server end changed inside the game) or, with [across], the warning across games: point 1 is at the near
     * end, and the first 3 points of a later game get the ends that give the warning. Returns the id of that point.
     */
    private fun warningServes(dir: File, points: List<PointV1>, scoring: PointsScoring, across: Boolean): String {
        val ids = points.take(12).map { it.id }
        // The answer of the first-server question: player 1 serves at point 1 (the score then knows the servers)
        if (across) scoring.setServerOf(ids.first(), 1)
        val places = scoring.gamePlaces()
        val servers = ids.associateWith { scoring.serverOf(it) }
        val sides = ids.associateWith { scoring.serveSideOf(it) }
        val first = ids.first()
        fun seenOf(near: Map<String, Boolean>) = near.mapValues { (id, n) -> ReviewGameMarks.Seen(n, sides[id] ?: ServeSide.DEUCE) }
        val games = ids.filter { id -> places[id]?.let { it.tiebreakPoint == null && it.game > 0 } == true && (!across || servers[id] != null) }
            .groupBy { places.getValue(it).game }.values.filter { it.size >= 3 }
        var found: Pair<Map<String, Boolean>, String>? = null
        for (game in games) {
            for (bits in 0 until 8) {
                val near = mapOf(first to true) + game.take(3).mapIndexed { k, id -> id to (bits shr k and 1 == 1) }
                val seen = seenOf(near)
                val end = ReviewGameMarks.serveCheck(ids, seen, sides, places).filterValues { ReviewGameMarks.ServeProblem.END in it }.keys
                val at = if (across) {
                    ReviewGameMarks.endsCheck(ids, seen, servers, places, first, servers.getValue(first)!!)?.point?.takeIf { it !in end }
                } else {
                    end.firstOrNull()
                }
                if (at != null) { found = near to at; break }
            }
            if (found != null) break
        }
        val (near, at) = found ?: error("no game for the warning page: games ${games.map { it.size }}, places $places, servers $servers")
        val rows = near.entries.map { (id, n) ->
            val point = points.first { it.id == id }
            id to DetectedRally(
                start = point.startMs / 1000.0, end = point.endMs / 1000.0, serverNear = n, serveSide = (sides[id] ?: ServeSide.DEUCE).text, serveSure = true,
            )
        }
        val folder = File(dir, DetectImport.FOLDER)
        DetectJson.mapper.writeValue(File(folder, "result-1.json"), DetectResult(settings = mapOf("level" to "basic", "mode" to "rough"), rallies = rows.map { it.second }))
        DetectJson.mapper.writeValue(
            File(folder, "import-1.json"),
            ImportRecord("2026-12-16T10:00:00", "result-1.json", DetectSettings(), rows.mapIndexed { k, (id, _) -> ImportRow(k, pointId = id) }),
        )
        EndsRecord.write(dir, if (across) EndsRecord(firstPoint = first, firstServer = servers.getValue(first)) else EndsRecord(skipped = true))
        return at
    }

    /**
     * Writes one sure serve of the run with the other serve side than the score expects, at a point of a game after the
     * first one, so that it gets the serve side warning (the user, 2026-12-18). Returns the id of that point.
     */
    internal fun sideServes(dir: File, points: List<PointV1>, scoring: PointsScoring): String {
        val places = scoring.gamePlaces()
        val at = points.take(12).map { it.id }.first { id -> places[id]?.let { it.game > 0 && it.tiebreakPoint == null } == true && scoring.serveSideOf(id) != null }
        val point = points.first { it.id == at }
        val other = if (scoring.serveSideOf(at) == ServeSide.DEUCE) ServeSide.AD else ServeSide.DEUCE
        val rally = DetectedRally(start = point.startMs / 1000.0, end = point.endMs / 1000.0, serverNear = true, serveSide = other.text, serveSure = true)
        val folder = File(dir, DetectImport.FOLDER)
        DetectJson.mapper.writeValue(File(folder, "result-1.json"), DetectResult(settings = mapOf("level" to "basic", "mode" to "rough"), rallies = listOf(rally)))
        DetectJson.mapper.writeValue(
            File(folder, "import-1.json"),
            ImportRecord("2026-12-16T10:00:00", "result-1.json", DetectSettings(), listOf(ImportRow(0, pointId = at))),
        )
        EndsRecord.write(dir, EndsRecord(skipped = true))
        return at
    }

    /**
     * The smallest width of the side panel ("review-side") where nothing in it is cut or on another part, and the
     * texts of the list rows and the column names do not touch ([rowProblems]). It makes the side narrower in steps of
     * 2 px, from 440 px, until a problem shows, and prints that problem.
     */
    private fun minSide(review: RoughReview, code: String): Int {
        val side = review.descendants().first { it.name == "review-side" } as Container
        val list = review.descendants().first { it.name == "review-list" } as JList<*>
        val height = side.height
        var parts = -1
        var rows = -1
        for (w in 440 downTo 200 step 2) {
            side.setSize(w, height)
            side.invalidate()
            side.validate()
            if (rows < 0 && rowProblems(list).isNotEmpty()) rows = w + 2
            val problems = WizardFit.fitProblems(side) + WizardFit.htmlCuts(side) + overlaps(side) + staleRows(list)
            if (problems.isNotEmpty()) {
                println("    parts below ${w + 2} px: ${problems.take(2).joinToString("; ")}")
                parts = w + 2
                break
            }
        }
        val fixed = columnProblems()
        rowNotes[code] = "rows need $rows px" + if (fixed.isEmpty()) "" else "; ${fixed.joinToString()}"
        return maxOf(parts, rows)
    }

    /** The column names that are wider than their column: the column x positions are fixed, so no width helps. */
    private fun columnProblems(): List<String> {
        val head = { key: String -> org.litvin.ui.commons.UiKit.textWidth(org.litvin.i18n.tr(key), org.litvin.ui.commons.UiKit.font(11f, org.litvin.ui.commons.UiKit.Weight.SEMIBOLD)) }
        val serveX = RoughReview.SERVER_RING_X - (RoughReview.SERVER_DISC - 8) / 2
        val out = ArrayList<String>()
        if (RoughReview.START_X + head("detect.review.col.start") + 4 > RoughReview.LENGTH_X) out += "the start name is ${head("detect.review.col.start").toInt()} px"
        if (RoughReview.LENGTH_X + head("detect.review.col.length") + 4 > serveX) out += "the length name is ${head("detect.review.col.length").toInt()} px (room ${serveX - RoughReview.LENGTH_X - 6})"
        return out
    }

    /**
     * The texts of a list row and of the column names that would touch (8 px or less apart) at the width of [list]:
     * the serve side (with the warning sign before it) and the gap ("+999 s") or the overlap ("38, 39" and its icon),
     * and the column names. The row paints these texts ([RoughReview.RowRenderer]); the fit check does not see them.
     */
    private fun rowProblems(list: JList<*>): List<String> {
        val out = ArrayList<String>()
        val w = list.width
        fun width(text: String, size: Float, weight: org.litvin.ui.commons.UiKit.Weight = org.litvin.ui.commons.UiKit.Weight.REGULAR) =
            org.litvin.ui.commons.UiKit.textWidth(text, org.litvin.ui.commons.UiKit.font(size, weight))
        val side = ServeSide.entries.maxOf { width(it.listLabel, 11f) }
        val gap = width(ReviewGaps.text(999_000), 11.5f)
        val overlap = width("38, 39", 11.5f, org.litvin.ui.commons.UiKit.Weight.SEMIBOLD) + 14 + 3
        val sideEnd = RoughReview.WHO_X + WarningSign.WIDTH + RoughReview.SIGN_GAP + side
        val right = w - RoughReview.GAP_RIGHT - maxOf(gap, overlap)
        if (sideEnd + SIDE_TO_GAP > right) out += "row: the serve side ends at ${sideEnd.toInt()}, the gap starts at ${right.toInt()} (list $w px)"
        val head = { key: String -> width(org.litvin.i18n.tr(key), 11f, org.litvin.ui.commons.UiKit.Weight.SEMIBOLD) }
        val serveX = RoughReview.SERVER_RING_X - (RoughReview.SERVER_DISC - 8) / 2
        if (serveX + head("detect.review.col.serve") + 8 > w - RoughReview.GAP_RIGHT - head("detect.review.col.gap")) {
            out += "column names: serve and gap (list $w px)"
        }
        return out
    }

    /** The shown parts that overlap a shown sibling: the fit check does not see them, because nothing is cut. */
    private fun overlaps(root: Container): List<String> = root.descendants().filterIsInstance<Container>().flatMap { parent ->
        val shown = parent.components.filter { it.isShowingIn(root) && it.width > 0 && it.height > 0 }
        shown.indices.flatMap { i ->
            (i + 1 until shown.size).mapNotNull { j ->
                val (a, b) = shown[i] to shown[j]
                if (a.bounds.intersects(b.bounds)) "overlap: ${label(a)} ${a.bounds.short()} and ${label(b)} ${b.bounds.short()} in ${label(parent)}" else null
            }
        }
    }

    /**
     * The rows of the list whose height is not the height for the width of the list now. The rows to check wrap their
     * texts and buttons at the width: an old height paints the buttons over the text.
     */
    private fun staleRows(list: JList<*>): List<String> {
        @Suppress("UNCHECKED_CAST")
        val renderer = list.cellRenderer as javax.swing.ListCellRenderer<Any?>
        return (0 until list.model.size).mapNotNull { i ->
            val cell = list.getCellBounds(i, i) ?: return@mapNotNull null
            val wanted = renderer.getListCellRendererComponent(list, list.model.getElementAt(i), i, false, false).preferredSize.height
            if (cell.height != wanted) "list row $i: height ${cell.height}, the width ${list.width} needs $wanted" else null
        }
    }

    /** The painted key text of the play button: it must fit in the button. */
    private fun cutKeys(root: Container): List<String> = root.descendants().filterIsInstance<org.litvin.ui.commons.PlayButton>().mapNotNull { button ->
        val text = org.litvin.ui.commons.UiKit.textWidth(org.litvin.ui.commons.PlayButton.KEY, button.keyFont(button.width))
        if (text > button.width - 2 * org.litvin.ui.commons.PlayButton.KEY_MARGIN + 0.5f) "play key cut: ${text.toInt()} px in ${button.width} px" else null
    }

    private fun Component.isShowingIn(root: Container): Boolean {
        var c: Component? = this
        while (c != null && c !== root) {
            if (!c.isVisible) return false
            c = c.parent
        }
        return true
    }

    private fun label(c: Component) = c.name ?: c.javaClass.simpleName.ifEmpty { c.javaClass.name.substringAfterLast('.') }

    private fun java.awt.Rectangle.short() = "${x},${y} ${width}x$height"

    internal fun Component.descendants(): List<Component> =
        listOf(this) + if (this is Container) components.flatMap { it.descendants() } else emptyList()
}
