package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.litvin.ScoreboardComponent
import org.litvin.ScoreboardTimelineBuilder
import org.litvin.adjustments.AdjustmentsV1
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectImportLab
import org.litvin.autodetect.DetectResult
import org.litvin.export.scoreboard.ScoreboardAss
import org.litvin.export.scoreboard.ScoreboardLayouts
import org.litvin.export.scoreboard.ScoreboardScene
import org.litvin.media.PlayerStatus
import org.litvin.media.SwingMediaPlayer
import org.litvin.media.VideoOverlay
import org.litvin.points.AutoKind
import org.litvin.points.AutoMarkV1
import org.litvin.points.PointV1
import org.litvin.scoring.Outcome
import org.litvin.scoring.ScoreboardSettingsV1
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.ScoreboardSceneImage
import org.litvin.ui.tabs.points.reviewMarkup
import org.litvin.ui.tabs.points.ui.ScorePlayers
import java.awt.Component
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.JPanel
import javax.swing.SwingUtilities
import kotlin.math.min
import kotlin.math.roundToInt
import org.litvin.ui.tabs.points.detect.lab.ReviewGapAction
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Off-screen pictures of the review window on the detection of the iPhone project (A82), for a check by eye. The test
 * runs only when the property `detect.snapshot` (or DETECT_SNAPSHOT) names a folder and the lab work folder is there.
 * A key frame of the detection stands in for the video, and the scoreboard is drawn with Java2D (the app draws the
 * same scene with libass). The player names are test names.
 */
@org.junit.jupiter.api.extension.ExtendWith(org.litvin.shared.util.PaidEdition::class)
class ReviewIphoneSnapshotTest {
    private val work = File("D:/bananashot-lab/app/iPhone 2026-03-17 (auto)-00bf91bf")

    /**
     * The fixed result of the tests: the copy of the work result.json of 2026-12-08 with "serveSide" (A87,
     * D:/bananashot-lab/ws/s4/a87/add_sides.py). The work folder gives only the pictures and the overlay: a new run
     * there changes its result.json (on 2026-12-10 rally 16 was another rally, with no fault).
     */
    private val result = File(ReviewIphoneSnapshotTest::class.java.getResource("/autodetect/iphone-a87-result.json")!!.toURI())
    private val players = ScorePlayers("Anna", "Bea")
    private val style = ScoreboardSettingsV1()

    private class Host(
        val list: List<PointV1>,
        val rallies: Map<String, org.litvin.autodetect.DetectedRally>,
        val winners: MutableMap<String, Outcome>,
        override val players: ScorePlayers,
        val board: (Long) -> Pair<ScoreboardScene, ScoreboardSettingsV1>?,
    ) : ReviewHost {
        override fun points() = list
        override fun winnerOf(pointId: String) = winners[pointId] ?: Outcome.NONE
        override fun nearPlayerOf(pointId: String) = list.firstOrNull { it.id == pointId }?.auto?.nearPlayer
        override fun setWinner(pointId: String, winner: Outcome) {
            winners[pointId] = winner
        }
        override fun setBounds(pointId: String, startMs: Long, endMs: Long) = false
        override fun deletePoint(pointId: String) = Unit
        override fun addPoint(startMs: Long, endMs: Long): String? = null
        override fun markChecked(pointIds: Collection<String>) = Unit
        override fun swapWinners(pointIds: Set<String>) = Unit
        override fun detectionOf(pointId: String) = rallies[pointId]
        override fun reviewTab() = ReviewTab.USER.name
        override fun scoreboardAt(timeMs: Long) = board(timeMs)

        /** The markup of the Points tab scoring (A85), or null for the default markup. */
        var markupOf: (() -> ReviewMarkup)? = null
        override fun markup() = markupOf?.invoke() ?: super.markup()

        /** The scoring of the Points tab for the server and the serve side of the score (A87), or null. */
        var scoring: org.litvin.ui.tabs.points.PointsScoring? = null

        /** The serve sides of the detection (A86) of each point. */
        var sides: Map<String, ServeSide> = emptyMap()
        override fun serverOf(pointId: String) = scoring?.serverOf(pointId)
        override fun scoreServeSideOf(pointId: String) = scoring?.serveSideOf(pointId)
        override fun detectedServeSideOf(pointId: String) = sides[pointId]
    }

    /** A player that shows the key frame of the play time, and the scoreboard of the host over it. */
    private class Player(val frames: List<Pair<Double, File>>, val board: (Long) -> Pair<ScoreboardScene, ScoreboardSettingsV1>?) : SwingMediaPlayer {
        var timeMs = 0L
        /** The shapes of the court image of the review in a video area (the app draws them with libass). */
        var court: ((java.awt.geom.Rectangle2D.Double) -> List<org.litvin.media.OverlayShape>)? = null
        override val component: Component = object : JPanel() {
            override fun paintComponent(g: Graphics) {
                val g2 = g as Graphics2D
                g2.color = Palette.VIDEO_BG
                g2.fillRect(0, 0, width, height)
                val t = timeMs / 1000.0
                val file = frames.lastOrNull { it.first <= t }?.second ?: return
                val image = ImageIO.read(file) ?: return
                val scale = min(width.toDouble() / image.width, height.toDouble() / image.height)
                val w = image.width * scale
                val h = image.height * scale
                val x = (width - w) / 2
                val y = (height - h) / 2
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                g2.drawImage(image, x.roundToInt(), y.roundToInt(), w.roundToInt(), h.roundToInt(), null)
                court?.invoke(java.awt.geom.Rectangle2D.Double(x, y, w, h))?.let { drawShapes(g2, it) }
                board(timeMs)?.let { (scene, style) ->
                    val place = ScoreboardAss.place(scene, style, x, y, w, h)
                    ScoreboardSceneImage.draw(g2, scene, place.x, place.y, place.scale)
                }
            }
        }
        override var onReady: (() -> Unit)? = null
        override var onStatusChanged: ((PlayerStatus) -> Unit)? = null
        override var onTimeChanged: ((Long) -> Unit)? = null
        override fun load(file: File) = Unit
        override fun play() = Unit
        override fun pause() = Unit
        override fun seek(ms: Long) { timeMs = ms }
        override fun setRate(rate: Float) = Unit
        override fun status() = PlayerStatus.PAUSED
        override fun currentTimeMs() = timeMs
        override fun totalDurationMs() = 5_546_000L
        override fun isAdjustSupported() = true
        override fun applyColorAdjustments(adj: AdjustmentsV1) = Unit
        override fun applyGeometryAdjustments(adj: AdjustmentsV1) = true
        override fun applyPreviewAdjustments(adj: AdjustmentsV1) = Unit
        override fun applyPreviewRotation(rotationDeg: Float, reason: String) = Unit
        override fun setPreviewOverlay(overlay: VideoOverlay?) = Unit
        override fun stepFrameForward(maximumTimeMs: Long): Long = timeMs
        override fun stepFrameBackward(minimumTimeMs: Long): Long = timeMs
        override fun nextFrame() = Unit
        override fun setSubtitleFile(file: File) = true
        override fun activatePreview(reason: String) = Unit
        override fun deactivatePreview(reason: String) = Unit
        override fun close() = Unit
    }

    @Test
    fun `the review window on the iPhone project, with a 2nd serve point and a net event`() {
        val folder = System.getProperty("detect.snapshot") ?: System.getenv("DETECT_SNAPSHOT")
        assumeTrue(folder != null && File(work, "overlay.json").isFile)
        val (host, frames, board) = project()

        // Rally 16: a first serve into the net before it; the play time is after the third shot lands in.
        // Rally 32: its last shot goes into the net at 1781.0 s.
        val second = shot(host, frames, board, folder!!, "review-iphone-2nd-serve", "r16", 1_248_800)
        assertTrue(second.secondServeShown)
        assertTrue(second.eventText.endsWith("The ball bounced in."), second.eventText)
        // The same point while the third shot is in the air (1247.70 to 1248.69 s): its flight line shows.
        val air = shot(host, frames, board, folder, "review-iphone-in-air", "r16", 1_248_300)
        assertTrue(air.eventText.startsWith("Far player"), air.eventText)
        val net = shot(host, frames, board, folder, "review-iphone-net", "r32", 1_781_300)
        assertEquals(false, net.secondServeShown)
        assertTrue(net.eventText.endsWith("The ball went into the net."), net.eventText)
    }

    /**
     * A85: the outcome markup of the Points tab under the video, in basic mode and in advanced mode, with the scoring of
     * the Points tab on a project folder. The selected clip is the fault clip before rally 16, as the import adds it
     * (A84): basic mode a clip with no winner, advanced mode the ending "serve fault". The list and the title show it.
     */
    @Test
    fun `the outcome markup of the review in basic and in advanced mode`() {
        val folder = System.getProperty("detect.snapshot") ?: System.getenv("DETECT_SNAPSHOT")
        assumeTrue(folder != null && File(work, "overlay.json").isFile)
        val (host, frames, board) = project(faultClip = true)
        val faultTimeMs = host.list.first { it.id == FAULT_ID }.let { (it.startMs + it.endMs) / 2L }
        for (advanced in listOf(false, true)) {
            val dir = java.nio.file.Files.createTempDirectory("a85-snapshot").toFile()
            try {
                org.litvin.scoring.ScoreIO.writeForProjectDir(
                    dir.path,
                    org.litvin.scoring.ScoreV1(
                        scoringMode = if (advanced) org.litvin.scoring.ScoringMode.ADVANCED else org.litvin.scoring.ScoringMode.BASIC,
                        outcomes = host.winners.toMap(), serverMarks = mapOf("r0" to Outcome.P1), scoreSettingsReviewed = true,
                        // The import gives the fault clip the ending "serve fault" in advanced mode only (A84).
                        details = if (advanced) mapOf(FAULT_ID to org.litvin.scoring.PointDetailV1(org.litvin.scoring.Ending.SERVE_FAULT)) else emptyMap(),
                        player1Name = players.p1Name, player2Name = players.p2Name,
                    ),
                )
                SwingUtilities.invokeAndWait {
                    val scoring = org.litvin.ui.tabs.points.PointsScoring(
                        onStep = {}, onToggleFavorite = {}, onScoreChanged = {}, onError = {}, onOverlayChanged = {},
                        onScoreRequest = {}, loadFrame = {},
                    )
                    scoring.load(dir.path)
                    scoring.setPoints(host.list)
                    host.markupOf = { scoring.reviewMarkup {} }
                }
                val name = if (advanced) "review-iphone-markup-advanced" else "review-iphone-markup-basic"
                shot(host, frames, board, folder!!, name, FAULT_ID, faultTimeMs) { window ->
                    val clip = host.list.first { it.id == FAULT_ID }
                    assertTrue(host.isServeFault(clip))
                    assertEquals(advanced, window.markup.controls.endingsRow.isVisible)
                }
            } finally {
                host.markupOf = null
                dir.deleteRecursively()
            }
        }
    }

    /**
     * A87: the check of the server and the serve side against the score. The score is the Points tab scoring with the
     * detected winners and the detected server of the first point. The serve sides are in the fixed result ([result]). The selected point is
     * the first point with a side that does not agree. The counts go to review-iphone-serve-check.txt.
     */
    @Test
    fun `the server and serve side check of the review on the iPhone project`() {
        val folder = System.getProperty("detect.snapshot") ?: System.getenv("DETECT_SNAPSHOT")
        val copy = result
        assumeTrue(folder != null && copy.isFile && File(work, "overlay.json").isFile)
        val (host, frames, board) = project()
        val rows = com.fasterxml.jackson.databind.ObjectMapper().readTree(copy)["rallies"]
        host.sides = (0 until rows.size()).mapNotNull { index ->
            ServeSide.of(rows[index]["serveSide"]?.takeIf { it.isTextual }?.asText())?.let { "r$index" to it }
        }.toMap()
        val dir = java.nio.file.Files.createTempDirectory("a87-snapshot").toFile()
        try {
            org.litvin.scoring.ScoreIO.writeForProjectDir(
                dir.path,
                org.litvin.scoring.ScoreV1(
                    outcomes = host.winners.toMap(), serverMarks = mapOf("r0" to if (host.detectedServerOf("r0") == 2) Outcome.P2 else Outcome.P1),
                    scoreSettingsReviewed = true, player1Name = players.p1Name, player2Name = players.p2Name,
                ),
            )
            SwingUtilities.invokeAndWait {
                val scoring = org.litvin.ui.tabs.points.PointsScoring(
                    onStep = {}, onToggleFavorite = {}, onScoreChanged = {}, onError = {}, onOverlayChanged = {},
                    onScoreRequest = {}, loadFrame = {},
                )
                scoring.load(dir.path)
                scoring.setPoints(host.list)
                host.scoring = scoring
            }
            lateinit var checks: Map<String, ReviewServeCheck.Result>
            SwingUtilities.invokeAndWait {
                checks = ReviewServeCheck.places(
                    host.list.map { it.id },
                    host.list.associate {
                        it.id to ReviewServeCheck.check(
                            host.serverOf(it.id), host.detectedServerOf(it.id), host.scoreServeSideOf(it.id), host.detectedServeSideOf(it.id),
                        )
                    },
                )
            }
            // A point where the server order breaks, with a side that does not agree: the picture shows both lines.
            val starts = host.list.filter { checks.getValue(it.id).serverPlace == ReviewServeCheck.Place.START }
            val selected = starts.firstOrNull { checks.getValue(it.id).sideOff } ?: starts.first()
            val known = host.list.count { host.sides[it.id] != null && checks.containsKey(it.id) }
            File(folder!!, "review-iphone-serve-check.txt").writeText(
                "points ${host.list.size}, detected sides $known, " +
                    "server off ${checks.values.count { it.serverOff }}, side off ${checks.values.count { it.sideOff }}, " +
                    "both ${checks.values.count { it.serverOff && it.sideOff }}, " +
                    "server places ${checks.values.count { it.serverPlace != ReviewServeCheck.Place.NONE }} " +
                    "(start ${checks.values.count { it.serverPlace == ReviewServeCheck.Place.START }}), " +
                    "selected ${selected.id}\n" +
                    host.list.filter { checks.getValue(it.id).marked }.joinToString("\n") { p ->
                        val c = checks.getValue(p.id)
                        "${p.id} ${p.startMs / 1000} s: ${ReviewServeCheck.tag(c)} score ${c.scoreServer ?: ""}/${c.scoreSide?.text ?: ""} " +
                            "detection ${c.detectedServer ?: ""}/${c.detectedSide?.text ?: ""}"
                    } + "\n",
            )
            shot(host, frames, board, folder, "review-iphone-serve-check", selected.id, (selected.startMs + 1_500).toLong()) { window ->
                val header = (window.contentPane.find("review-count") as javax.swing.JLabel).text
                assertTrue(header.contains(ReviewServeCheck.headerText(checks.values)), header)
                assertTrue((window.contentPane.find("review-serve-side") as javax.swing.JLabel).text.contains("the detection saw"))
                assertTrue((window.contentPane.find("review-check-note") as javax.swing.JLabel).text.contains("Server order breaks here"))   // the note is HTML (wrapped)
            }
        } finally {
            host.scoring = null
            dir.deleteRecursively()
        }
    }

    /**
     * A92: the gap rows of the review list on the iPhone project. The serve sides are in the fixed result
     * ([result]). The selected row is the first row with both reasons, else the first
     * same-side row. The counts and the rows go to review-iphone-gap-rows.txt.
     */
    @Test
    fun `the gap rows of the review list on the iPhone project`() {
        val folder = System.getProperty("detect.snapshot") ?: System.getenv("DETECT_SNAPSHOT")
        val copy = result
        assumeTrue(folder != null && copy.isFile && File(work, "overlay.json").isFile)
        val (host, frames, board) = project()
        val rows = com.fasterxml.jackson.databind.ObjectMapper().readTree(copy)["rallies"]
        host.sides = (0 until rows.size()).mapNotNull { index ->
            ServeSide.of(rows[index]["serveSide"]?.takeIf { it.isTextual }?.asText())?.let { "r$index" to it }
        }.toMap()
        val gapRows = ReviewGaps.gapRows(host.list, host.gameEnds(), host::detectedServerOf, { host.sides[it]?.text })
        val selected = gapRows.firstOrNull { it.long && it.sameSide } ?: gapRows.first { it.sameSide }
        File(folder!!, "review-iphone-gap-rows.txt").writeText(
            "points ${host.list.size}, gap rows ${gapRows.size}: long ${gapRows.count { it.long }}, " +
                "same side ${gapRows.count { it.sameSide }}, both ${gapRows.count { it.long && it.sameSide }}; selected ${selected.key}\n" +
                gapRows.joinToString("\n") { row ->
                    val before = host.list[row.afterIndex - 1]
                    "${row.key} ${before.endMs / 1000} s ${ReviewGaps.text(row.gapMs)}: ${row.reasons.joinToString("; ")}"
                } + "\n",
        )
        shot(host, frames, board, folder, "review-iphone-gap-rows", selected.afterId, host.list[selected.afterIndex - 1].endMs + 2_000L) { window ->
            assertEquals(gapRows.map { it.key }, window.gapKeys)
            window.gapAction(selected.key, ReviewGapAction.PLAY)
            val list = window.contentPane.find("review-list") as javax.swing.JList<*>
            assertEquals("GapItem", list.selectedValue!!.javaClass.simpleName)
        }
    }

    private companion object {
        const val FAULT_ID = "f16"
    }

    private data class Project(
        val host: Host,
        val frames: List<Pair<Double, File>>,
        val board: (Long) -> Pair<ScoreboardScene, ScoreboardSettingsV1>?,
    )

    /** [faultClip]: the fault clip before rally 16 ([FAULT_ID]), as the import adds it (DetectImport, A84). */
    private fun project(faultClip: Boolean = false): Project {
        val rallies = DetectResult.read(result).rallies
        val points = rallies.mapIndexed { index, rally ->
            PointV1(
                id = "r$index", startMs = (rally.start * 1000).roundToInt(), endMs = (rally.end * 1000).roundToInt(),
                auto = AutoMarkV1(
                    if (rally.kind == "short") AutoKind.SHORT else AutoKind.RALLY,
                    rally.confidence?.let { (it * 100).roundToInt() }, false, rally.p1Near?.let { if (it) 1 else 2 },
                ),
            )
        }
        val winners = rallies.indices.associate { index ->
            "r$index" to when (rallies[index].winner) {
                "P1" -> Outcome.P1
                "P2" -> Outcome.P2
                else -> Outcome.NONE
            }
        }.toMutableMap()
        // The spans of the board, as the Points tab builds them (PointsScoring.rebuildSpans).
        val spans = ScoreboardTimelineBuilder.build(
            points = points, outcomes = winners, idleTrim = false, player1Name = players.p1Name, player2Name = players.p2Name,
            fullVideo = true, preview = true,
        )
        val board: (Long) -> Pair<ScoreboardScene, ScoreboardSettingsV1>? = { ms ->
            spans.lastOrNull { it.startMs <= ms && ms < it.endMs }?.let { ScoreboardLayouts.scene(ScoreboardComponent.display(it), style) to style }
        }
        val times = File(work, "kf_times.csv").readLines().mapNotNull { it.trim().toDoubleOrNull() }
        val frames = times.mapIndexed { index, t -> t to File(work, "kf/%05d.jpg".format(index + 1)) }
        val detections = rallies.indices.associate { "r$it" to rallies[it] }.toMutableMap()
        val all = points.toMutableList()
        if (faultClip) {
            val rally = rallies[16]
            val fault = DetectImport.faultDetection(rally)!!
            // Between the end of the rally before it and the start of rally 16, as the import cuts it.
            val start = maxOf((fault.start * 1000).roundToInt(), points[15].endMs)
            val end = minOf((fault.end * 1000).roundToInt(), points[16].startMs)
            all += PointV1(id = FAULT_ID, startMs = start, endMs = end, auto = AutoMarkV1(AutoKind.FAULT, nearPlayer = rally.p1Near?.let { if (it) 1 else 2 }))
            all.sortBy { it.startMs }
            winners[FAULT_ID] = Outcome.NONE
            detections[FAULT_ID] = fault
        }
        val host = Host(all, detections, winners, players, board)
        return Project(host, frames, board)
    }

    private class Shown(val secondServeShown: Boolean, val eventText: String)

    private fun shot(
        host: Host,
        frames: List<Pair<Double, File>>,
        board: (Long) -> Pair<ScoreboardScene, ScoreboardSettingsV1>?,
        folder: String,
        name: String,
        pointId: String,
        timeMs: Long,
        before: (ReviewWindow) -> Unit = {},
    ): Shown {
        val player = Player(frames, board)
        lateinit var window: ReviewWindow
        SwingUtilities.invokeAndWait {
            window = ReviewWindow(null, player, File("D:/IMG_0004.MOV"), AdjustmentsV1(), host, DetectImportLab.OverlayInfo(File(work, "overlay.json"), null), pointId) {}
            player.court = { area -> window.courtOverlay.shapes(area) }
            before(window)
        }
        try {
            // A background thread reads the overlay file (14 MB) for the court image.
            val deadline = System.currentTimeMillis() + 120_000
            var ready = false
            while (!ready && System.currentTimeMillis() < deadline) {
                SwingUtilities.invokeAndWait { ready = window.courtReady }
                if (!ready) Thread.sleep(200)
            }
            assertTrue(ready, "the overlay file is not read")
            player.timeMs = timeMs
            player.onTimeChanged?.invoke(timeMs)
            lateinit var shown: Shown
            SwingUtilities.invokeAndWait {
                window.setSize(1500, 950)
                window.addNotify()
                window.validate()
                val pane = window.contentPane
                val image = BufferedImage(pane.width.coerceAtLeast(1), pane.height.coerceAtLeast(1), BufferedImage.TYPE_INT_RGB)
                val g = image.createGraphics()
                pane.printAll(g)
                g.dispose()
                ImageIO.write(image, "png", File(folder, "$name.png"))
                shown = Shown(window.courtOverlay.secondServeShown, window.courtOverlay.eventText)
                // No speed labels on the court image (A83): the speed is only in the event line.
                val texts = window.courtOverlay.shapes(java.awt.geom.Rectangle2D.Double(0.0, 0.0, 1280.0, 720.0))
                    .filterIsInstance<org.litvin.media.OverlayShape.Text>().map { it.text }
                assertEquals(1, texts.count { it.contains("km/h") }, texts.toString())
            }
            return shown
        } finally {
            SwingUtilities.invokeAndWait { window.close() }
        }
    }
}

private fun java.awt.Container.find(name: String): Component? {
    for (child in components) {
        if (child.name == name) return child
        if (child is java.awt.Container) child.find(name)?.let { return it }
    }
    return null
}

/** Draws overlay shapes with Java2D, close to the libass result of the app. For the snapshot only. */
private fun drawShapes(g: Graphics2D, shapes: List<org.litvin.media.OverlayShape>) {
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
    shapes.forEach { shape ->
        when (shape) {
            is org.litvin.media.OverlayShape.Rect -> {
                val r = java.awt.geom.RoundRectangle2D.Double(shape.x, shape.y, shape.width, shape.height, 2 * shape.radius, 2 * shape.radius)
                shape.fill?.let { g.color = it; g.fill(r) }
                shape.stroke?.let { g.color = it; g.stroke = java.awt.BasicStroke(shape.strokeWidth.toFloat()); g.draw(r) }
            }
            is org.litvin.media.OverlayShape.Circle -> {
                val c = java.awt.geom.Ellipse2D.Double(shape.centerX - shape.radius, shape.centerY - shape.radius, 2 * shape.radius, 2 * shape.radius)
                shape.fill?.let { g.color = it; g.fill(c) }
                shape.stroke?.let { g.color = it; g.stroke = java.awt.BasicStroke(shape.strokeWidth.toFloat()); g.draw(c) }
            }
            is org.litvin.media.OverlayShape.Line -> {
                g.color = shape.color
                g.stroke = java.awt.BasicStroke(shape.width.toFloat(), java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND)
                g.draw(java.awt.geom.Line2D.Double(shape.x1, shape.y1, shape.x2, shape.y2))
            }
            is org.litvin.media.OverlayShape.Text -> {
                // The size is the height of the line box (ascent + descent).
                var font = java.awt.Font(shape.font, if (shape.bold) java.awt.Font.BOLD else java.awt.Font.PLAIN, 100)
                val metrics = g.getFontMetrics(font)
                font = font.deriveFont((100.0 * shape.size / (metrics.ascent + metrics.descent)).toFloat())
                g.font = font
                g.color = shape.color
                g.drawString(shape.text, shape.x.toFloat(), (shape.y + g.fontMetrics.ascent).toFloat())
            }
        }
    }
}
