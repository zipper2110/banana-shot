package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Test
import org.litvin.adjustments.AdjustmentsV1
import org.litvin.media.PlayerStatus
import org.litvin.media.SwingMediaPlayer
import org.litvin.media.VideoOverlay
import org.litvin.points.AutoKind
import org.litvin.points.AutoMarkV1
import org.litvin.points.PointV1
import org.litvin.scoring.Outcome
import org.litvin.ui.commons.PlayButton
import org.litvin.ui.tabs.points.ui.ScorePlayers
import java.awt.Component
import java.awt.Container
import java.awt.event.MouseEvent
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.JButton
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.SwingUtilities
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import org.litvin.ui.tabs.points.detect.lab.ReviewGapAction
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReviewWindowTest {
    private class Host(var list: List<PointV1>) : ReviewHost {
        val winners = mutableMapOf<String, Outcome>()
        var warningList = emptyList<String>()
        var ends = emptySet<String>()
        override fun gameEnds() = ends
        /** True: the game rows come from the score of [winners]. [marks]: fixed game rows (for a snapshot). */
        var scored = false
        var marks: Map<String, ReviewGameMarks.Mark>? = null
        override fun gameMarks() = marks ?: if (!scored) emptyMap() else ReviewGameMarks.of(points().map { it.id }, timeline())
        var places: Map<String, ReviewGameMarks.Place>? = null
        override fun gamePlaces() = places ?: if (!scored) emptyMap() else ReviewGameMarks.places(points().map { it.id }, timeline())
        /** With [scored]: the servers that the user set (S); null: player 1 serves the first point (not a mark of the user). */
        var serverMarks: MutableMap<String, Outcome>? = null
        /** With [scored]: the score overrides of the user. */
        val overrides = mutableMapOf<String, org.litvin.scoring.ScoreOverrideV1>()
        private fun marksNow() = serverMarks ?: points().firstOrNull()?.let { mapOf(it.id to Outcome.P1) }.orEmpty()
        private fun timeline() = org.litvin.scoring.ScoringEngine.timeline(
            points(), winners, manualMarks = org.litvin.scoring.ManualScoreMarks(overrides = overrides), serverMarks = marksNow(),
        )
        override fun handServers() = serverMarks?.keys?.toSet().orEmpty()
        override fun scoreOverrides() = overrides.keys.toSet()
        var savedTab: String? = null
        val rallies = mutableMapOf<String, org.litvin.autodetect.DetectedRally>()
        override fun detectionOf(pointId: String) = rallies[pointId]
        val levels = mutableMapOf<String, org.litvin.autodetect.DetectLevel>()
        override fun levelOf(pointId: String) = levels[pointId]
        var rough = false
        override fun roughOnly() = rough
        override fun reviewTab() = savedTab
        override fun setReviewTab(tab: String) {
            savedTab = tab
        }
        val servers = mutableMapOf<String, Int>()
        /** With [scored], the server of the score comes from the scoring engine (Anna serves the first point). */
        override fun serverOf(pointId: String) =
            if (!scored) servers[pointId] else timeline().serverOfPoint.getOrNull(points().indexOfFirst { it.id == pointId })
        override fun switchServer(pointId: String) {
            if (scored) {
                // S sets a server mark, as in the app.
                val marks = serverMarks ?: marksNow().toMutableMap()
                marks[pointId] = if (serverOf(pointId) == 1) Outcome.P2 else Outcome.P1
                serverMarks = marks
                return
            }
            servers[pointId] = if (servers[pointId] == 1) 2 else 1
        }
        val detected = mutableMapOf<String, Int>()
        override fun detectedServerOf(pointId: String) = detected[pointId]
        val declined = mutableListOf<String>()
        override fun declinePoint(pointId: String) {
            declined += pointId
            deletePoint(pointId)
        }
        override fun restorePoint(point: PointV1, winner: Outcome): Boolean {
            if (list.any { it.id == point.id || (point.startMs < it.endMs && it.startMs < point.endMs) }) return false
            list = list + point
            winners[point.id] = winner
            declined -= point.id
            return true
        }
        var names = "Anna" to "Bea"
        override val players get() = ScorePlayers(names.first, names.second)
        override fun warnings() = warningList
        override fun points() = list.sortedBy { it.startMs }
        override fun winnerOf(pointId: String) = winners[pointId] ?: Outcome.NONE
        override fun nearPlayerOf(pointId: String) = list.firstOrNull { it.id == pointId }?.auto?.nearPlayer

        override fun setWinner(pointId: String, winner: Outcome) {
            winners[pointId] = winner
        }

        override fun setBounds(pointId: String, startMs: Long, endMs: Long): Boolean {
            if (endMs - startMs < 200) return false
            if (list.any { it.id != pointId && startMs < it.endMs && it.startMs < endMs }) return false
            list = list.map { if (it.id == pointId) it.copy(startMs = startMs.toInt(), endMs = endMs.toInt()) else it }
            return true
        }

        override fun deletePoint(pointId: String) {
            list = list.filter { it.id != pointId }
        }

        override fun addPoint(startMs: Long, endMs: Long): String? {
            list = list + PointV1(id = "new", startMs = startMs.toInt(), endMs = endMs.toInt())
            return "new"
        }

        override fun markChecked(pointIds: Collection<String>) {
            list = list.map { if (it.id in pointIds) it.copy(auto = it.auto?.copy(checked = true)) else it }
        }

        /** The scoreboard of the review (A82): a test board that shows the winner count of point "a". */
        var board: ((Long) -> Pair<org.litvin.export.scoreboard.ScoreboardScene, org.litvin.scoring.ScoreboardSettingsV1>?)? = null
        override fun scoreboardAt(timeMs: Long) = board?.invoke(timeMs)

        override fun swapWinners(pointIds: Set<String>) {
            pointIds.forEach { id ->
                winners[id] = when (winners[id]) {
                    Outcome.P1 -> Outcome.P2
                    Outcome.P2 -> Outcome.P1
                    else -> Outcome.NONE
                }
            }
            list = list.map { point ->
                val near = point.auto?.nearPlayer
                if (point.id in pointIds && near != null) point.copy(auto = point.auto?.copy(nearPlayer = 3 - near)) else point
            }
        }

        fun open() = list.filter { it.auto?.checked == false }.map { it.id }

        /** The serve sides of the score and of the detection (A87). */
        val scoreSides = mutableMapOf<String, ServeSide>()
        val seenSides = mutableMapOf<String, ServeSide>()
        override fun scoreServeSideOf(pointId: String) = scoreSides[pointId]
        override fun detectedServeSideOf(pointId: String) = seenSides[pointId]

        /** The saved overlay switches (A85: the court image switch). */
        var layers = emptySet<String>()
        override fun overlayLayers() = layers
        override fun setOverlayLayers(layers: Set<String>) {
            this.layers = layers
        }
    }

    private class Player : SwingMediaPlayer {
        override val component: Component = JPanel()
        override var onReady: (() -> Unit)? = null
        override var onStatusChanged: ((PlayerStatus) -> Unit)? = null
        override var onTimeChanged: ((Long) -> Unit)? = null
        var timeMs = 0L
        var playing = false
        var closed = false
        override fun load(file: File) = Unit
        override fun play() { playing = true }
        override fun pause() { playing = false }
        override fun seek(ms: Long) { timeMs = ms }
        override fun setRate(rate: Float) = Unit
        override fun status() = if (playing) PlayerStatus.PLAYING else PlayerStatus.PAUSED
        override fun currentTimeMs() = timeMs
        override fun totalDurationMs() = 600_000L
        override fun isAdjustSupported() = true
        override fun applyColorAdjustments(adj: AdjustmentsV1) = Unit
        override fun applyGeometryAdjustments(adj: AdjustmentsV1) = true
        override fun applyPreviewAdjustments(adj: AdjustmentsV1) = Unit
        override fun applyPreviewRotation(rotationDeg: Float, reason: String) = Unit
        var overlay: VideoOverlay? = null
        var overlayCalls = 0
        override fun setPreviewOverlay(overlay: VideoOverlay?) {
            this.overlay = overlay
            overlayCalls++
        }
        override fun stepFrameForward(maximumTimeMs: Long): Long { timeMs += 33; return timeMs }
        override fun stepFrameBackward(minimumTimeMs: Long): Long { timeMs -= 33; return timeMs }
        override fun nextFrame() = Unit
        override fun setSubtitleFile(file: File) = true
        override fun activatePreview(reason: String) = Unit
        override fun deactivatePreview(reason: String) = Unit
        override fun close() { closed = true }
    }

    private fun auto(id: String, startMs: Int, checked: Boolean = false, percent: Int? = 80, near: Int? = 1) =
        PointV1(id = id, startMs = startMs, endMs = startMs + 10_000, auto = AutoMarkV1(AutoKind.RALLY, percent, checked, near))

    private class Opened(val window: ReviewWindow, val host: Host, val player: Player) {
        var closedCalls = 0
        fun click(name: String) = (window.contentPane.find(name) as JButton).doClick()
        fun key(key: String) = window.rootPane.actionMap.get("review.$key").actionPerformed(null)
        /** The text of a label; a wrapped (HTML) text is given as plain text. */
        fun text(name: String) = (window.contentPane.find(name) as JLabel).text.let { text ->
            if (!text.startsWith("<html>")) text else text.replace(Regex("<[^>]*>"), "")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")
        }
        private val list get() = window.contentPane.find("review-list") as javax.swing.JList<*>
        /** A click on the next row of the list. No key moves between the points (the user, 2026-12-08). */
        fun next() {
            list.selectedIndex = list.selectedIndex + 1
        }
        fun previous() {
            list.selectedIndex = list.selectedIndex - 1
        }
    }

    private fun review(
        vararg points: PointV1,
        warnings: List<String> = emptyList(),
        overlay: org.litvin.autodetect.DetectImportLab.OverlayInfo? = null,
        // The tests of the detection data (evidence, note, overlay) are for the Expert tab, the full view.
        tab: String? = ReviewTab.EXPERT.name,
        detections: Map<String, org.litvin.autodetect.DetectedRally> = emptyMap(),
        setup: Host.() -> Unit = {},
        block: Opened.() -> Unit,
    ) {
        SwingUtilities.invokeAndWait {
            val host = Host(points.toList()).apply {
                warningList = warnings
                savedTab = tab
                rallies.putAll(detections)
                setup()
            }
            val player = Player()
            lateinit var opened: Opened
            val window = ReviewWindow(null, player, File("video.mp4"), AdjustmentsV1(), host, overlay, null) { opened.closedCalls++ }
            opened = Opened(window, host, player)
            try {
                opened.block()
            } finally {
                window.close()
            }
        }
    }

    @Test
    fun `the window shows the warning of the detection result`() =
        review(auto("a", 10_000, near = null), warnings = listOf("No tennis court found in the video.")) {
            assertTrue(text("review-warning").contains("No tennis court found in the video."))
        }

    @Test
    fun `the window shows all warnings of the detection result`() =
        review(auto("a", 10_000, near = null), warnings = listOf("No refined court model.", "The shot chain failed on 2 rallies.")) {
            assertTrue(text("review-warning").contains("No refined court model."))
            assertTrue(text("review-warning").contains("The shot chain failed on 2 rallies."))
        }

    @Test
    fun `the window has no warning line when the result has no warning`() = review(auto("a", 10_000)) {
        assertNull(window.contentPane.find("review-warning"))
    }

    @Test
    fun `the overlay settings window is not modal and has a switch for each overlay part`() =
        review(auto("a", 10_000), overlay = org.litvin.autodetect.DetectImportLab.OverlayInfo(File("overlay-1.json"), null)) {
        click("review-overlay-settings")
        val dialog = window.ownedWindows.filterIsInstance<javax.swing.JDialog>().single { it.name == "review-overlay-dialog" }
        assertTrue(dialog.isVisible)
        assertFalse(dialog.isModal)
        OverlayLayer.entries.forEach { layer ->
            // The court image of the review replaces the court diagram (A83): the diagram parts have no switch.
            val switch = dialog.contentPane.find("review-overlay-${layer.name.lowercase()}")
            if (layer in ReviewCourtOverlay.REPLACED_LAYERS) assertNull(switch, layer.name) else assertNotNull(switch, layer.name)
        }
        // The switch of all parts stays in the review window.
        assertNotNull(window.contentPane.find("review-overlay-all"))
        assertNull(window.contentPane.find("review-overlay-ball"))
        window.close()
        assertFalse(dialog.isDisplayable)
    }

    @Test
    fun `a run with no overlay data shows the overlay row with the switches off and the reason`() {
        val why = "No overlay: The detection run of 2026-11-26 found no tennis court, so it wrote no overlay data. A new run can have it."
        review(auto("a", 10_000), overlay = org.litvin.autodetect.DetectImportLab.OverlayInfo(null, why)) {
            assertTrue(window.contentPane.find("review-overlay-row")!!.isVisible)
            assertFalse(window.contentPane.find("review-overlay-all")!!.isEnabled)
            assertFalse(window.contentPane.find("review-overlay-settings")!!.isEnabled)
            assertEquals(why, text("review-overlay-missing"))
            assertTrue(window.contentPane.find("review-overlay-missing")!!.isVisible)
        }
        review(auto("a", 10_000), overlay = org.litvin.autodetect.DetectImportLab.OverlayInfo(File("overlay-1.json"), null)) {
            assertTrue(window.contentPane.find("review-overlay-row")!!.isVisible)
            assertTrue(window.contentPane.find("review-overlay-all")!!.isEnabled)
            assertFalse(window.contentPane.find("review-overlay-missing")!!.isVisible)
        }
        review(auto("a", 10_000)) {
            assertFalse(window.contentPane.find("review-overlay-row")!!.isVisible)
        }
    }

    private fun Opened.shown(name: String) = window.contentPane.find(name)!!.isVisible

    @Test
    fun `the User tab has only the parts for a review decision`() {
        val overlay = org.litvin.autodetect.DetectImportLab.OverlayInfo(File("overlay-1.json"), null)
        review(auto("a", 10_000), auto("b", 30_000), overlay = overlay, tab = null) {
            assertEquals(ReviewTab.USER, (window.contentPane.find("review-tab") as org.litvin.ui.commons.SegmentedChoice<*>).selected)
            listOf("review-evidence-box", "review-note-label", "review-note-box", "review-overlay-row", "review-colors-help", "review-point-note")
                .forEach { assertFalse(shown(it), it) }
            listOf("review-list", "review-markup", "review-near", "review-swap", "review-server", "review-switch-server", "review-accept",
                "review-delete", "review-add", "review-next-gap", "review-accept-all", "review-later")
                .forEach { assertTrue(shown(it), it) }
        }
    }

    @Test
    fun `the Expert tab shows the detection data, and the window keeps the last tab`() {
        val overlay = org.litvin.autodetect.DetectImportLab.OverlayInfo(File("overlay-1.json"), null)
        var saved: String? = null
        review(auto("a", 10_000), overlay = overlay, tab = null) {
            click("review-tab-1")
            listOf("review-evidence-box", "review-note-label", "review-note-box", "review-overlay-row", "review-colors-help", "review-point-note")
                .forEach { assertTrue(shown(it), it) }
            saved = host.savedTab
            click("review-tab-0")
            assertFalse(shown("review-note-box"))
            assertEquals("USER", host.savedTab)
        }
        assertEquals("EXPERT", saved)
        review(auto("a", 10_000), overlay = overlay, tab = "EXPERT") {
            assertTrue(shown("review-note-box"))
        }
    }

    private fun level(id: String, start: Int, level: Int?) =
        id to org.litvin.autodetect.DetectedRally(
            start = start / 1000.0, end = start / 1000.0 + 10, pNearWins = if (level == 2) 0.85 else 0.95, confidentLevel = level,
            chain = org.litvin.autodetect.ShotChain(case = if (level == 0) "none" else "seen"),
        )

    @Test
    fun `no tab has a Not sure mark, count, button or U key, and the button row has Add and Next gap row (A126)`() {
        val detections = mapOf(level("a", 10_000, 3), level("b", 30_000, 0), level("c", 50_000, 1), level("d", 70_000, 0))
        review(auto("a", 10_000), auto("b", 30_000), auto("c", 50_000), auto("d", 70_000), auto("e", 90_000), tab = ReviewTab.EXPERT.name, detections = detections) {
            for (tab in listOf("review-tab-1", "review-tab-0", "review-tab-1")) {
                click(tab)
                assertEquals("To review: 5 of 5 points", window.contentPane.find("review-count").let { (it as JLabel).text }, tab)
                next()
                assertTrue(text("review-point-title").startsWith("Point 2 "), tab)
                assertFalse(text("review-point-title").contains("Not sure"), tab)
                assertNull(window.contentPane.find("review-next-not-sure"), tab)
                assertNull(window.rootPane.actionMap.get("review.U"), tab)
                val more = window.contentPane.find("review-add")!!.parent
                assertEquals(listOf("review-add", "review-next-gap"), more.components.map { it.name }, tab)
                previous()
            }
        }
    }

    @Test
    fun `the Expert tab shows the level and the reason of the selected point`() =
        review(auto("a", 10_000), auto("b", 30_000), detections = mapOf(level("a", 10_000, 0), level("b", 30_000, 2))) {
            val evidence = window.contentPane.find("review-evidence") as javax.swing.JTextArea
            assertEquals(
                "Confidence: level 0 of 4 (no seen end: the chain case is \"none\")",
                evidence.text.lines().first(),
            )
            next()
            assertEquals("Confidence: level 2 of 4 (winner margin 0.85, under 0.9)", evidence.text.lines().first())
        }

    @Test
    fun `the window opens at the first point to review`() = review(auto("a", 10_000, checked = true), auto("b", 30_000), auto("c", 50_000)) {
        assertEquals("To review: 2 of 3 points", text("review-count"))
        assertTrue(text("review-point-title").startsWith("Point 2 "))
        assertEquals(30_000L, player.timeMs)
        assertFalse(player.playing)
        snapshot(window, "review-window")
    }

    @Test
    fun `Accept, next accepts the selected point and plays the next point to review`() = review(auto("a", 10_000), auto("b", 30_000)) {
        click("review-accept")

        assertEquals(listOf("b"), host.open())
        assertTrue(text("review-point-title").startsWith("Point 2 "))
        assertTrue(player.playing)

        key("R")
        assertTrue(host.open().isEmpty())
        assertEquals("All 2 points are reviewed", text("review-count"))
    }

    @Test
    fun `a winner key gives the winner and accepts the point`() = review(auto("a", 10_000), auto("b", 30_000)) {
        key("E")

        assertEquals(Outcome.P2, host.winners["a"])
        assertEquals(listOf("b"), host.open())
    }

    @Test
    fun `the window names the player at the near end, and Swap players changes all automatic points`() =
        review(auto("a", 10_000, near = 1), auto("b", 30_000, near = 2), auto("c", 50_000, near = null)) {
            host.winners["a"] = Outcome.P1
            assertEquals("Near end: Anna", text("review-near"))

            window.swapPlayers(SwapScope.ALL)
            assertEquals("Near end: Bea", text("review-near"))
            assertEquals(Outcome.P2, host.winners["a"])
            assertEquals(listOf(2, 1, null), host.list.map { it.auto?.nearPlayer })
            // A swap is not a review of the points.
            assertEquals(3, host.open().size)

            next()
            next()
            assertEquals("Near end: not known", text("review-near"))
        }

    @Test
    fun `Swap players can change one point, or the point and the next points`() =
        review(auto("a", 10_000, near = 1), auto("b", 30_000, near = 1), auto("c", 50_000, near = 1)) {
            next()
            window.swapPlayers(SwapScope.POINT)
            assertEquals(listOf(1, 2, 1), host.list.map { it.auto?.nearPlayer })

            window.swapPlayers(SwapScope.FROM_POINT)
            assertEquals(listOf(1, 1, 2), host.list.map { it.auto?.nearPlayer })
            assertEquals("Swapped the players of 2 points.", text("review-message"))
        }

    @Test
    fun `I and O put the start and the end of the point at the playhead`() = review(auto("a", 10_000), auto("b", 30_000)) {
        player.timeMs = 8_500
        key("I")
        player.timeMs = 24_000
        key("O")

        val point = host.list.first { it.id == "a" }
        assertEquals(8_500 to 24_000, point.startMs to point.endMs)
    }

    @Test
    fun `an end over the next point is refused with a message`() = review(auto("a", 10_000), auto("b", 30_000)) {
        player.timeMs = 35_000
        key("O")

        assertEquals(20_000, host.list.first { it.id == "a" }.endMs)
        assertTrue(text("review-message").startsWith("The point cannot have these times"))
    }

    @Test
    fun `Add point after this one fills a short gap, plays the new point, and Ctrl+Z removes it`() =
        review(auto("a", 10_000), auto("b", 30_000)) {
            val button = window.contentPane.find("review-add") as JButton
            assertEquals("Add point after", button.text)
            assertTrue(button.isEnabled)
            key("N")                                                      // the gap 20 s to 30 s is 13 s or less

            val added = host.list.first { it.id == "new" }
            assertEquals(20_000 to 30_000, added.startMs to added.endMs)
            assertTrue(text("review-point-title").startsWith("Point 2 "))  // the new point is selected
            assertEquals(20_000L, player.timeMs)
            assertTrue(player.playing)
            assertEquals(Outcome.NONE, host.winnerOf("new"))

            key("ctrl Z")
            assertEquals(listOf("a", "b"), host.points().map { it.id })
            assertEquals("The new point is removed.", text("review-message"))
            assertTrue(text("review-point-title").startsWith("Point 1 "))
            key("ctrl Z")
            assertEquals("No delete or add to undo.", text("review-message"))
        }

    @Test
    fun `in a long gap the new point keeps 5 s from each point, and after the last point it is 15 s`() {
        review(auto("a", 10_000), auto("b", 60_000)) {
            key("N")
            assertEquals(25_000 to 55_000, host.list.first { it.id == "new" }.let { it.startMs to it.endMs })
        }
        review(auto("a", 10_000)) {
            click("review-add")
            assertEquals(25_000 to 40_000, host.list.first { it.id == "new" }.let { it.startMs to it.endMs })
        }
        review(auto("z", 590_000)) {                                       // the video ends at 600 s
            key("N")
            assertEquals(listOf("z"), host.points().map { it.id })
            assertEquals("No room for a new point after this one.", text("review-message"))
        }
    }

    @Test
    fun `a gap row adds after its first point on the path of Add point after this one`() =
        review(auto("a", 10_000), auto("b", 60_000), auto("c", 80_000)) {
            list().selectedIndex = 2                                        // c is selected; the gap row is a to b
            window.addAfter("a")
            assertEquals(25_000 to 55_000, host.list.first { it.id == "new" }.let { it.startMs to it.endMs })
            assertTrue(text("review-point-title").startsWith("Point 2 "))
            key("ctrl Z")
            assertEquals(listOf("a", "b", "c"), host.points().map { it.id })
            assertTrue(text("review-point-title").startsWith("Point 1 "))
        }

    @Test
    fun `with no selected point the add button is off`() = review {
        assertFalse((window.contentPane.find("review-add") as JButton).isEnabled)
        key("N")
        assertTrue(host.points().isEmpty())
    }

    @Test
    fun `G plays the next long gap and stops at the point after it`() {
        // Points of 10 s with gaps of 20 s, and one gap of 60 s before point 6.
        val starts = listOf(10_000, 40_000, 70_000, 100_000, 130_000, 200_000, 230_000, 260_000, 290_000)
        review(*starts.mapIndexed { index, start -> auto("p$index", start) }.toTypedArray()) {
            player.timeMs = 0
            key("G")
            assertEquals(140_000L, player.timeMs)
            assertTrue(player.playing)
            assertEquals("Gap row 1 of 1, before point 6. \"Add a point here\" adds a point.", text("review-message"))
            assertTrue((window.contentPane.find("review-next-gap") as JButton).isEnabled)

            // After the last long gap, G goes to the first one again.
            player.timeMs = 250_000
            key("G")
            assertEquals(140_000L, player.timeMs)
            // A91: the timeline shows the point before the gap and the gap, and the playback stays in that range.
            assertEquals(122_000L..208_000L, window.shownRange)
        }
    }

    @Test
    fun `the outcome controls are right below the video, as on the Points tab`() = review(auto("a", 10_000), auto("b", 30_000)) {
        window.setSize(1500, 950)
        window.addNotify()
        window.validate()
        fun top(name: String): Int {
            val c = window.contentPane.find(name)!!
            return SwingUtilities.convertPoint(c.parent, c.location, window.contentPane).y
        }
        fun bottom(c: Component) = SwingUtilities.convertPoint(c.parent, c.location, window.contentPane).y + c.height
        // The video, then the outcome controls, then the review timeline, then the playback bar.
        assertEquals(bottom(player.component), top("review-markup"))
        assertTrue(top("review-markup") < top("review-bounds-bar"))
        assertTrue(top("review-bounds-bar") < top("review-playback-bar"))
    }

    @Test
    fun `playback and the step keys stay in the shown range, and the playback pauses at the end of the point`() =
        review(auto("a", 10_000, checked = true), auto("b", 30_000, checked = true)) {
            // Point a (10 s to 20 s): the timeline shows 2 s to 28 s.
            assertEquals(2_000L..28_000L, window.shownRange)
            assertEquals(10_000L, player.timeMs)
            repeat(3) { key("shift LEFT") }
            assertEquals(2_000L, player.timeMs)
            repeat(6) { key("shift RIGHT") }
            assertEquals(28_000L, player.timeMs)

            // Play from the start of the point pauses at its end.
            player.timeMs = 10_000
            key("SPACE")
            assertTrue(player.playing)
            window.onTime(19_000)
            assertTrue(player.playing)
            window.onTime(20_000)
            assertFalse(player.playing)
            // Play again from the end of the point plays on to the end of the shown range and pauses there.
            player.timeMs = 20_000
            key("SPACE")
            assertTrue(player.playing)
            window.onTime(27_900)
            assertTrue(player.playing)
            window.onTime(28_000)
            assertFalse(player.playing)
            // At the end of the shown range, Play shows the point again.
            player.timeMs = 28_000
            key("SPACE")
            assertEquals(10_000L, player.timeMs)
            assertTrue(player.playing)

            // A playback with no stop time (for example, the player of the operating system) stops at the end of the range.
            key("SPACE")
            assertFalse(player.playing)
            player.playing = true
            window.onTime(29_000)
            assertFalse(player.playing)
            assertEquals(28_000L, player.timeMs)

            // A step during the playback keeps the stop time: the playback still pauses at the end of the point.
            player.timeMs = 10_000
            key("SPACE")
            key("RIGHT")
            assertEquals(11_000L, player.timeMs)
            window.onTime(20_000)
            assertFalse(player.playing)
        }

    @Test
    fun `the window shows the server of the score, and S gives the serve to the other player`() = review(auto("a", 10_000), auto("b", 30_000)) {
        assertEquals("Serves: not known (S sets the server)", text("review-server"))
        key("S")
        assertEquals("Serves: Anna", text("review-server"))
        click("review-switch-server")
        assertEquals("Serves: Bea", text("review-server"))
        assertEquals(mapOf("a" to 2), host.servers)
    }

    @Test
    fun `the release view has no winner markup, no near end and server lines and no Expert tab (A194)`() {
        // The saved tab is Expert, and point b has no level (a point that the user added): both show as in the release
        review(auto("a", 10_000), auto("b", 30_000), tab = ReviewTab.EXPERT.name, setup = {
            rough = true
            levels["a"] = org.litvin.autodetect.DetectLevel.BASIC
        }) {
            assertNull(window.contentPane.find("review-tab"))
            assertNull(window.contentPane.find("points-serve"))                  // the outcome markup is not there
            assertFalse(shown("review-point-note"))                               // an Expert part
            assertNull(window.rootPane.actionMap.get("review.S"))
            val hidden = listOf("review-near", "review-swap", "review-server", "review-switch-server", "review-serve-side")
            hidden.forEach { assertFalse(shown(it), it) }
            snapshot(window, "a194-review", height = 900)
            next()
            hidden.forEach { assertFalse(shown(it), it) }
            assertTrue(shown("review-accept-all"))
            click("review-accept-all")
            assertEquals(1, closedCalls)
        }
    }

    @Test
    fun `a Basic point hides the near end, the server and the serve side lines, and the serve button under the video sets the server`() {
        review(auto("a", 10_000), auto("b", 30_000), tab = ReviewTab.USER.name, setup = {
            levels["a"] = org.litvin.autodetect.DetectLevel.BASIC
            levels["b"] = org.litvin.autodetect.DetectLevel.MEDIUM
        }) {
            val basicHidden = listOf("review-near", "review-swap", "review-server", "review-switch-server", "review-serve-side")
            basicHidden.forEach { assertFalse(shown(it), it) }
            // The serve button of the Points tab, under the video, for all levels: the same hand mark as S.
            assertTrue(shown("points-serve"))
            click("points-serve")
            assertEquals(mapOf("a" to 1), host.servers)
            key("S")
            assertEquals(mapOf("a" to 2), host.servers)
            snapshot(window, "review-basic-point", height = 900)
            next()
            basicHidden.forEach { assertTrue(shown(it), it) }
            assertTrue(shown("points-serve"))
            assertEquals("Serves: not known (S sets the server)", text("review-server"))
            click("points-serve")
            assertEquals("Serves: Anna", text("review-server"))
            click("review-switch-server")
            assertEquals("Serves: Bea", text("review-server"))
            assertEquals(mapOf("a" to 2, "b" to 2), host.servers)
            snapshot(window, "review-medium-point", height = 900)
        }
    }

    @Test
    fun `the review window with the gaps, the server and the check panel`() {
        // A match of 3 games: a long gap in game 2 (a missed point), and then the servers do not agree.
        val starts = listOf(10_000, 40_000, 70_000, 100_000, 130_000, 160_000, 190_000, 270_000, 300_000, 330_000, 360_000, 390_000)
        val ids = starts.indices.map { "p$it" }
        val overlay = org.litvin.autodetect.DetectImportLab.OverlayInfo(File("overlay-1.json"), null)
        val points = starts.mapIndexed { index, start -> auto(ids[index], start, checked = index < 3, near = 1 + index % 2) }
        val detections = mapOf(level("p5", 160_000, 0), level("p8", 300_000, 0), level("p9", 330_000, 2), level("p7", 270_000, 1))
        review(*points.toTypedArray(), overlay = overlay, tab = ReviewTab.USER.name, detections = detections) {
            host.ends = setOf("p3")
            ids.forEachIndexed { index, id ->
                host.servers[id] = if (index < 4) 1 else 2
                host.detected[id] = if (index in 4..6) 2 else 1
                host.winners[id] = if (index % 3 == 0) Outcome.P2 else Outcome.P1
            }
            // The window opens at p3, the first point to review. p7 is after the long gap: its gap row (A92) is
            // the row before it.
            repeat(5) { next() }
            click("review-accept-all")
            assertEquals("1 place where the server does not agree", text("review-check-title"))
            assertTrue(text("review-check-item-1").contains("Point 8, game 2: from here the detected server"), text("review-check-item-1"))
            assertEquals("Serves: Bea · the detection saw Anna", text("review-server"))
            snapshot(window, "review-gaps-server-check", height = 900)
            snapshot(window, "review-tab-user", height = 900)
            val playing = player.playing to (window.contentPane.find("points-play-pause") as PlayButton).playing
            click("review-tab-1")
            // A tab change does not stop or start the video.
            assertEquals(playing, player.playing to (window.contentPane.find("points-play-pause") as PlayButton).playing)
            snapshot(window, "review-tab-expert", height = 900)
        }
    }

    @Test
    fun `with no long gap, G says so and the button is off`() = review(auto("a", 10_000), auto("b", 30_000), auto("c", 50_000)) {
        assertFalse((window.contentPane.find("review-next-gap") as JButton).isEnabled)
        key("G")
        assertEquals("No open gap row between the points.", text("review-message"))
    }

    @Test
    fun `Accept all first runs the game check, and Go selects the point of the place`() =
        review(auto("a", 10_000), auto("b", 30_000), auto("c", 50_000), auto("d", 70_000), auto("e", 100_000), auto("f", 120_000)) {
            // Three games: a b, c d, e f. In game 3 the detection saw the other server.
            host.ends = setOf("b", "d")
            host.servers.putAll(mapOf("a" to 1, "b" to 1, "c" to 2, "d" to 2, "e" to 1, "f" to 1))
            host.detected.putAll(mapOf("a" to 1, "b" to 1, "c" to 2, "d" to 2, "e" to 2, "f" to 2))

            click("review-accept-all")
            assertEquals(0, closedCalls)
            assertTrue(window.contentPane.find("review-check")!!.isVisible)
            assertEquals("1 place where the server does not agree", text("review-check-title"))
            val place = "Point 5, game 3: from here the detected server does not agree with the score. A game end is " +
                "probably missing or extra before it."
            assertTrue(text("review-check-item-1").contains(place), text("review-check-item-1"))
            assertEquals("Accept all and close anyway", (window.contentPane.find("review-accept-all") as JButton).text)
            // The list has the same place: the row of e has the warning sign.
            assertEquals(listOf("e"), window.serverPlaceRows)

            // Go selects e and plays it. The note says the same text; no missing-point text of the gap rows.
            click("review-check-go-1")
            assertEquals("Point 5", text("review-point-title").substringBefore(" ·"))
            assertEquals(100_000L, player.timeMs)
            assertEquals(place, text("review-check-note"))
            assertEquals(" ", text("review-message"))

            click("review-check-close-1")
            assertEquals("All games agree with the detected server.", text("review-check-title"))
            // The close takes the mark of the list and the note away at once.
            assertEquals(emptyList(), window.serverPlaceRows)
            assertEquals(" ", text("review-check-note"))
            click("review-accept-all")
            assertEquals(1, closedCalls)
            assertTrue(host.open().isEmpty())
        }

    @Test
    fun `the server line names the detected server when it does not agree`() = review(auto("a", 10_000), auto("b", 30_000)) {
        host.servers["a"] = 1
        host.detected["a"] = 2
        next()
        previous()
        assertEquals("Serves: Anna · the detection saw Bea", text("review-server"))
    }

    @Test
    fun `Delete declines an automatic point with no question, and Ctrl+Z puts it back`() = review(auto("a", 10_000), auto("b", 30_000)) {
        key("Q")
        val a = host.list.first { it.id == "a" }
        key("DELETE")

        assertEquals(listOf("b"), host.list.map { it.id })
        assertEquals(listOf("a"), host.declined)
        assertEquals("Point 1 is deleted. Ctrl+Z puts it back.", text("review-message"))

        key("ctrl Z")
        assertEquals(a, host.list.first { it.id == "a" })
        assertEquals(Outcome.P1, host.winners["a"])
        assertTrue(host.declined.isEmpty())
        assertEquals("The point is back.", text("review-message"))
        assertTrue(text("review-point-title").startsWith("Point 1 "))

        key("ctrl Z")
        assertEquals("No delete or add to undo.", text("review-message"))
    }

    @Test
    fun `Accept all points and close accepts each point and closes the window`() = review(auto("a", 10_000), auto("b", 30_000)) {
        click("review-accept-all")

        assertTrue(host.open().isEmpty())
        assertTrue(player.closed)
        assertEquals(1, closedCalls)
    }

    @Test
    fun `the detection note field shows four rows`() = review(auto("a", 10_000), auto("b", 30_000)) {
        window.setSize(1300, 780)
        window.addNotify()
        window.validate()
        snapshot(window, "review-window-note")
        val note = window.contentPane.find("review-note") as javax.swing.JTextArea
        val rows = note.getFontMetrics(note.font).height * 4

        assertTrue(note.visibleRect.height >= rows, "visible ${note.visibleRect.height} px, 4 rows are $rows px")
        assertEquals(null, window.contentPane.find("review-last-shot"))
    }

    @Test
    fun `with Frame step on, Left and Right step one frame while the video is paused`() = review(auto("a", 10_000), auto("b", 30_000)) {
        val before = org.litvin.SessionSettings.frameStepWhenPaused
        try {
            org.litvin.SessionSettings.frameStepWhenPaused = false
            key("F")
            assertTrue(org.litvin.SessionSettings.frameStepWhenPaused)
            player.pause()
            val start = player.timeMs

            key("RIGHT")
            assertEquals(start + 33, player.timeMs)
            key("LEFT")
            assertEquals(start, player.timeMs)

            key("F")
            key("RIGHT")
            assertEquals(start + 1_000, player.timeMs)
        } finally {
            org.litvin.SessionSettings.frameStepWhenPaused = before
        }
    }

    @Test
    fun `the review has the playback bar of the Points tab, with Start here and End here on its right side`() =
        review(auto("a", 10_000), auto("b", 30_000)) {
            assertNotNull(window.contentPane.find("points-play-pause"))
            assertNotNull(window.contentPane.find("points-speed"))
            assertNotNull(window.contentPane.find("points-frame-step"))
            assertNull(window.contentPane.find("points-add-comment"))
            assertNull(window.contentPane.find("points-replay"))
            assertEquals("Start here", (window.contentPane.find("review-start-here") as JButton).text)

            click("points-play-pause")
            assertTrue(player.playing)
            assertTrue((window.contentPane.find("points-play-pause") as PlayButton).playing)
            click("points-play-pause")
            assertFalse(player.playing)

            val start = player.timeMs
            click("points-seek-forward-5s")
            assertEquals(start + 5_000, player.timeMs)
            click("review-start-here")
            assertEquals(15_000, host.list.first { it.id == "a" }.startMs)
        }

    @Test
    fun `Up and Down change the speed as in the Points tab, no key moves between the points, and Enter accepts`() =
        review(auto("a", 10_000), auto("b", 30_000)) {
            val before = org.litvin.SessionSettings.playbackSpeedIndex
            try {
                org.litvin.SessionSettings.playbackSpeedIndex = 2
                key("UP")
                assertEquals(1, org.litvin.SessionSettings.playbackSpeedIndex)
                key("DOWN")
                key("DOWN")
                assertEquals(3, org.litvin.SessionSettings.playbackSpeedIndex)
                assertEquals("Point 1", text("review-point-title").substringBefore(" ·"))

                assertNull(window.rootPane.actionMap.get("review.PAGE_DOWN"))
                assertNull(window.rootPane.actionMap.get("review.PAGE_UP"))

                key("ENTER")
                assertEquals("Point 2", text("review-point-title").substringBefore(" ·"))
                assertEquals(listOf("b"), host.open())
                assertTrue(player.playing)

                // No button of the window takes the focus, so Enter cannot also press a button.
                fun all(c: java.awt.Container): List<Component> = c.components.flatMap { listOf(it) + if (it is java.awt.Container) all(it) else emptyList() }
                val focusable = all(window.contentPane).filter { it.isFocusable && (it is javax.swing.AbstractButton || it is javax.swing.JComboBox<*>) }
                assertEquals(emptyList(), focusable.map { it.name ?: it.javaClass.simpleName })
            } finally {
                org.litvin.SessionSettings.playbackSpeedIndex = before
            }
        }

    @Test
    fun `the scoreboard of the review points is on the video in both tabs, and a new winner draws it again`() =
        review(auto("a", 10_000), auto("b", 30_000), tab = ReviewTab.USER.name) {
            val style = org.litvin.scoring.ScoreboardSettingsV1()
            host.board = { _ ->
                val wins = if (host.winnerOf("a") == Outcome.P1) 1.0 else 0.0
                org.litvin.export.scoreboard.ScoreboardScene(100.0 + wins, 40.0, emptyList()) to style
            }
            key("W")
            val area = java.awt.geom.Rectangle2D.Double(0.0, 0.0, 1920.0, 1080.0)
            assertNotNull(player.overlay)
            val calls = player.overlayCalls
            key("Q")
            assertTrue(player.overlayCalls > calls)
            assertNotNull(player.overlay?.assEvents(area))
            // The detection overlay is off in the User tab: only the board is on the video.
            host.board = null
            key("E")
            assertNull(player.overlay)
        }

    @Test
    fun `the court panel shows the last event and the 2nd serve chip only for a fault before the start`() {
        val shots = listOf(
            org.litvin.autodetect.ChainShot(t = 10.5, near = true, how = "first", end = "in", tEnd = 11.2, court = listOf(1.0, 4.0)),
            org.litvin.autodetect.ChainShot(t = 11.8, near = false, how = "hit", end = "net", tEnd = 12.6),
        )
        val fault = org.litvin.autodetect.DetectedFault(
            t = 4.0, kind = "serve",
            chain = org.litvin.autodetect.ShotChain(shots = listOf(org.litvin.autodetect.ChainShot(t = 4.0, near = true, end = "net", tEnd = 4.6))),
        )
        val rallyA = org.litvin.autodetect.DetectedRally(start = 10.0, end = 20.0, fault = fault, chain = org.litvin.autodetect.ShotChain(shots = shots))
        // A fault candidate after the start of the rally is not a first-serve fault of this point.
        val rallyB = org.litvin.autodetect.DetectedRally(start = 30.0, end = 40.0, fault = fault.copy(t = 31.0))
        review(auto("a", 10_000), auto("b", 30_000), detections = mapOf("a" to rallyA, "b" to rallyB)) {
            val court = window.courtOverlay
            // The court image is over the video (A83): the overlay of the player has its events.
            assertTrue(player.overlay?.assEvents(java.awt.geom.Rectangle2D.Double(0.0, 0.0, 1280.0, 720.0)).orEmpty().isNotEmpty())
            assertNull(window.contentPane.find("review-court-panel"))
            assertTrue(court.secondServeShown)
            assertEquals("No shot yet.", court.eventText)
            court.setTime(11_500)
            assertEquals("Near player (Anna) served. The ball bounced in.", court.eventText)
            court.setTime(12_000)
            assertEquals("Far player (Bea) hit.", court.eventText)
            court.setTime(12_700)
            assertEquals("Far player (Bea) hit. The ball went into the net.", court.eventText)

            next()
            assertFalse(court.secondServeShown)
        }
    }

    @Test
    fun `Continue later closes the window and keeps the review open`() = review(auto("a", 10_000), auto("b", 30_000)) {
        click("review-later")

        assertEquals(listOf("a", "b"), host.open())
        assertEquals(1, closedCalls)
    }

    @Test
    fun `a drag of an edge of the bounds bar gives the new times`() {
        SwingUtilities.invokeAndWait {
            val commits = mutableListOf<Pair<Long, Long>>()
            val bar = ReviewBoundsBar(onPreview = {}, onCommit = { start, end -> commits += start to end }, onSeek = {})
            // 1020 px wide with a pad of 10 px: 1000 px for 20 s, so 50 px for each second.
            bar.setSize(1020, 62)
            bar.setState(0, 20_000, 8_000, 12_000, minStart = 5_000, maxEnd = 20_000, others = listOf(0L..5_000L))
            fun mouse(id: Int, x: Int) = bar.dispatchEvent(MouseEvent(bar, id, 0L, 0, x, 30, 1, false, MouseEvent.BUTTON1))

            mouse(MouseEvent.MOUSE_PRESSED, 610)
            mouse(MouseEvent.MOUSE_DRAGGED, 760)
            mouse(MouseEvent.MOUSE_RELEASED, 760)
            assertEquals(listOf(8_000L to 15_000L), commits)

            // The start edge stops at the end of the point before it.
            bar.setState(0, 20_000, 8_000, 15_000, minStart = 5_000, maxEnd = 20_000, others = listOf(0L..5_000L))
            mouse(MouseEvent.MOUSE_PRESSED, 410)
            mouse(MouseEvent.MOUSE_DRAGGED, 100)
            mouse(MouseEvent.MOUSE_RELEASED, 100)
            assertEquals(5_000L to 15_000L, commits.last())
        }
    }

    /** Writes a picture of [window] when the property `detect.snapshot` names a folder. For a check by eye. */
    private fun snapshot(window: ReviewWindow, name: String, height: Int = 780) {
        val folder = System.getProperty("detect.snapshot") ?: System.getenv("DETECT_SNAPSHOT") ?: return
        window.setSize(1300, height)
        window.addNotify()
        window.validate()
        val pane = window.contentPane
        val image = BufferedImage(pane.width.coerceAtLeast(1), pane.height.coerceAtLeast(1), BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        pane.printAll(g)
        g.dispose()
        ImageIO.write(image, "png", File(folder, "$name.png"))
    }


    // ---- Game markers: the game rows and the set rows of the list ------------------------------------

    private fun games(vararg starts: Int) = starts.mapIndexed { index, start -> auto("g$index", start) }

    @Test
    fun `the list has a game row after the last point of each game, and a new winner moves it at once`() {
        val points = games(*IntArray(8) { 10_000 + it * 20_000 })
        review(*points.toTypedArray(), tab = ReviewTab.USER.name, setup = {
            scored = true
            points.forEachIndexed { index, point -> winners[point.id] = if (index < 4) Outcome.P1 else Outcome.P2 }
        }) {
            assertEquals(listOf("Game · Anna 1–0", "Game · Bea 1–1"), window.gameRowTexts)
            assertEquals(10, list().model.size)
            // The window opens on g0. E gives it to Bea: Anna wins 3 points of the first 4, and Bea wins the game at g7.
            key("E")
            assertEquals(listOf("Game · Bea 1–0"), window.gameRowTexts)
        }
    }

    @Test
    fun `the game rows stop at the first point with no winner, and a set row has the set score`() {
        val points = games(*IntArray(28) { 10_000 + it * 20_000 })
        review(*points.toTypedArray(), tab = ReviewTab.USER.name, setup = {
            scored = true
            points.forEach { winners[it.id] = Outcome.P1 }
            winners["g26"] = Outcome.P2
        }) {
            assertEquals((1..5).map { "Game · Anna $it–0" } + "Set 1 · Anna 6–0", window.gameRowTexts)
        }
        review(*points.toTypedArray(), tab = ReviewTab.USER.name, setup = {
            scored = true
            points.forEach { winners[it.id] = Outcome.P1 }
            winners["g9"] = Outcome.NONE
        }) {
            assertEquals(listOf("Game · Anna 1–0", "Game · Anna 2–0"), window.gameRowTexts)
        }
    }

    @Test
    fun `a detected server change inside a game gives a red row with a warning sign and its tip`() {
        val points = games(*IntArray(8) { 10_000 + it * 20_000 })
        review(*points.toTypedArray(), tab = ReviewTab.USER.name, setup = {
            scored = true
            points.forEachIndexed { index, point ->
                winners[point.id] = if (index < 4) Outcome.P1 else Outcome.P2
                // Game 1: Anna serves, but the detection saw Bea at g2. Game 2: Bea serves.
                detected[point.id] = if (index < 4 && index != 2) 1 else 2
            }
        }) {
            assertEquals(listOf("g2"), window.serverPlaceRows)
            layOutList()
            val index = (0 until list().model.size).first { list().model.getElementAt(it).toString().contains("id=g2") }
            val cell = list().getCellBounds(index, index)
            val tip = "Point 3, game 1: the server changed inside the game (Anna → Bea). A point is probably missing in this " +
                "game, or a winner is wrong."
            assertEquals(setOf(tip), (0 until cell.width).mapNotNull { window.serverPlaceTipAt(it, cell.y + cell.height / 2) }.toSet())
            assertNull(window.serverPlaceTipAt(20, cell.y + cell.height / 2))
            // A click on the row shows the same text. The window opens on g0; g2 is two rows down.
            next()
            next()
            assertEquals("Point 3", text("review-point-title").substringBefore(" ·"))
            assertEquals(tip, text("review-check-note"))
            // The review state does not count (the game 11 report): the mark stays after R accepts g2.
            key("R")
            assertEquals(listOf("g2"), window.serverPlaceRows)
        }
    }

    @Test
    fun `the game 11 report - a server change inside a game is one place in the list, the panel and Go, and a fix clears it at once`() {
        // Game 1: Anna serves g0 to g3 and wins. Game 2: Bea serves. By the score, g4 to g8 are 0-15, 0-30, 0-40, 15-40,
        // 30-40, so the game goes on; but the detection sees Anna serve from g9: the game really ended at g8.
        val points = games(*IntArray(12) { 10_000 + it * 20_000 })
        val win = listOf(1, 1, 1, 1, 2, 2, 2, 1, 1, 1, 1, 1)
        review(*points.toTypedArray(), tab = ReviewTab.USER.name, setup = {
            scored = true
            points.forEachIndexed { index, point ->
                winners[point.id] = if (win[index] == 1) Outcome.P1 else Outcome.P2
                detected[point.id] = if (index in 4..8) 2 else 1
                markChecked(listOf(point.id))
            }
        }) {
            // All points are reviewed, and the list still has the place.
            assertEquals(listOf("g9"), window.serverPlaceRows)
            click("review-accept-all")
            val place = "Point 10, game 2: the server changed inside the game (Bea → Anna). A point is probably missing in " +
                "this game, or a winner is wrong."
            assertEquals("1 place where the server does not agree", text("review-check-title"))
            assertTrue(text("review-check-item-1").contains(place), text("review-check-item-1"))
            click("review-check-go-1")
            assertEquals("Point 10", text("review-point-title").substringBefore(" ·"))
            assertEquals(place, text("review-check-note"))
            assertEquals(" ", text("review-message"))
            // The fix: g8 was Bea's point, so the game ends at g8. E on g8 changes the winner, and the place goes away at
            // once: the list mark, the panel, and the note.
            previous()
            assertEquals("Point 9", text("review-point-title").substringBefore(" ·"))
            key("E")
            assertEquals(Outcome.P2, host.winners["g8"])
            assertEquals(emptyList(), window.serverPlaceRows)
            assertEquals("All games agree with the detected server.", text("review-check-title"))
            assertEquals(" ", text("review-check-note"))
            assertEquals(" ", text("review-message"))
        }
    }

    @Test
    fun `the iPhone game 11 case before the server mark of the user - one place with the override, and S at the place clears it`() {
        // Points 1 to 77 of the iPhone project (2026-12-10): the winners and the detected servers (0: not known), the
        // server mark of the user on point 1 (Andrey), and the score override after point 71 (set 1 5-6, points 0-0).
        val win = "22111122121112212222222211122211221111221112221222122121112112221122211122111"
        val seen = "22222211111111111122221111111122222211111120022211111222221111112222222111111"
        val points = (0 until 77).map { auto("g$it", 10_000 + it * 30_000, checked = true) }
        review(*points.toTypedArray(), tab = ReviewTab.USER.name, setup = {
            scored = true
            names = "Dima" to "Andrey"
            points.forEachIndexed { index, point ->
                winners[point.id] = if (win[index] == '1') Outcome.P1 else Outcome.P2
                seen[index].digitToInt().takeIf { it > 0 }?.let { detected[point.id] = it }
            }
            serverMarks = mutableMapOf("g0" to Outcome.P2)
            overrides["g70"] = org.litvin.scoring.ScoreOverrideV1(
                sets = listOf(org.litvin.scoring.SetGamesV1(5, 6)), points = org.litvin.scoring.ScorePairV1(0, 0),
            )
        }) {
            assertEquals(listOf("g71"), window.serverPlaceRows)
            click("review-accept-all")
            val place = "Point 72, game 11: the server changed inside the game (Andrey → Dima). A point is probably missing in " +
                "this game, or a winner is wrong. The score was changed by hand after point 71, and that change added no " +
                "game: a game end may be missing there."
            assertEquals("1 place where the server does not agree", text("review-check-title"))
            assertTrue(text("review-check-item-1").contains(place), text("review-check-item-1"))
            click("review-check-go-1")
            assertEquals("Point 72", text("review-point-title").substringBefore(" ·"))
            assertEquals(place, text("review-check-note"))
            assertEquals(" ", text("review-message"))
            snapshot(window, "review-iphone-game11", height = 1000)
            // The user sets the server of point 72 by hand (S): the truth. The list mark, the panel and the note clear
            // at once.
            key("S")
            assertEquals(emptyList(), window.serverPlaceRows)
            assertEquals("All games agree with the detected server.", text("review-check-title"))
            assertEquals(" ", text("review-check-note"))
            assertEquals(" ", text("review-message"))
        }
    }

    @Test
    fun `the list with game rows and a set row`() {
        // A snapshot for the user (the look of the game rows): the end of set 1 and two games of set 2.
        val points = games(*IntArray(10) { 10_000 + it * 25_000 })
        val p1 = setOf(0, 1, 2, 4, 5, 8, 9)
        review(*points.toTypedArray(), tab = ReviewTab.USER.name, setup = {
            points.forEachIndexed { index, point -> winners[point.id] = if (index in p1) Outcome.P1 else Outcome.P2 }
            marks = mapOf(
                "g2" to ReviewGameMarks.Mark(1, 5, 4),
                "g5" to ReviewGameMarks.Mark(1, 6, 4, set = 1),
                "g7" to ReviewGameMarks.Mark(2, 1, 0),
                "g9" to ReviewGameMarks.Mark(1, 1, 1),
            )
            // Server markers: the games 9 to 12 of the match; Bea, Anna, Bea and Anna serve. In game 10 the detection
            // saw Bea at g4: a change inside the game (the red row), and Anna again at g5.
            val game = listOf(9, 9, 9, 10, 10, 10, 11, 11, 12, 12)
            places = points.mapIndexed { index, point -> point.id to ReviewGameMarks.Place(game[index]) }.toMap()
            points.forEachIndexed { index, point -> detected[point.id] = if (game[index] % 2 == 1 || index == 4) 2 else 1 }
        }) {
            assertEquals(listOf("Game · Anna 5–4", "Set 1 · Anna 6–4", "Game · Bea 1–0", "Game · Anna 1–1"), window.gameRowTexts)
            assertEquals(listOf("g4"), window.serverPlaceRows)
            snapshot(window, "review-game-markers", height = 1000)
        }
    }

    // ---- A92: the gap rows of the list --------------------------------------------------------------

    /** Points of 10 s with gaps of 20 s, and one gap of 60 s before point 6 (a long gap). */
    private val longGapStarts = listOf(10_000, 40_000, 70_000, 100_000, 130_000, 200_000, 230_000, 260_000, 290_000)

    /** Lays out the list with a width, so that the rows have their places. */
    private fun Opened.layOutList() {
        list().setSize(420, list().preferredSize.height)
    }

    /** A left press on the button [action] of the gap row at the list index [index]. */
    private fun Opened.pressGapButton(index: Int, action: ReviewGapAction) {
        val box = assertNotNull(window.gapButtonBounds(index, action))
        list().dispatchEvent(
            MouseEvent(list(), MouseEvent.MOUSE_PRESSED, 0, MouseEvent.BUTTON1_DOWN_MASK, box.centerX.toInt(), box.centerY.toInt(), 1, false, MouseEvent.BUTTON1),
        )
    }

    private fun Opened.itemClass(index: Int) = list().model.getElementAt(index)!!.javaClass.simpleName

    @Test
    fun `a long gap is its own row between the two points, G goes to it, and Nothing missing closes it`() =
        review(*longGapStarts.mapIndexed { index, start -> auto("p$index", start) }.toTypedArray()) {
            layOutList()
            assertEquals(10, list().model.size)
            assertEquals("GapItem", itemClass(5))
            assertEquals("PointItem", itemClass(6))
            assertEquals(listOf("p4|p5"), window.gapKeys)
            assertEquals("Next gap row", (window.contentPane.find("review-next-gap") as JButton).text)

            player.timeMs = 0
            key("G")
            assertEquals(5, list().selectedIndex)
            assertEquals(140_000L, player.timeMs)
            assertTrue(player.playing)

            // Play plays the gap again from its start.
            player.timeMs = 170_000
            pressGapButton(5, ReviewGapAction.PLAY)
            assertEquals(140_000L, player.timeMs)
            assertEquals(5, list().selectedIndex)

            pressGapButton(5, ReviewGapAction.CLOSE)
            assertEquals(9, list().model.size)
            assertEquals(emptyList(), window.gapKeys)
            assertEquals("The gap row is closed: no point is missing there.", text("review-message"))
            assertFalse((window.contentPane.find("review-next-gap") as JButton).isEnabled)
            key("G")
            assertEquals("No open gap row between the points.", text("review-message"))
            // The point rows keep their plain gap text.
            // A74 review item 20: a row has no tooltip.
            assertEquals(null, pointTip(5))
        }

    @Test
    fun `the same server and serve side in two points in a row gives a row, and Add a point here adds in the gap`() =
        review(
            auto("a", 10_000), auto("b", 40_000), auto("c", 70_000),
            setup = {
                detected.putAll(mapOf("a" to 1, "b" to 1, "c" to 1))
                seenSides.putAll(mapOf("a" to ServeSide.DEUCE, "b" to ServeSide.DEUCE, "c" to ServeSide.AD))
            },
        ) {
            layOutList()
            assertEquals(listOf("a|b"), window.gapKeys)
            assertEquals(listOf("PointItem", "GapItem", "PointItem", "PointItem"), (0 until list().model.size).map { itemClass(it) })
            val tip = (list().cellRenderer.let { renderer ->
                @Suppress("UNCHECKED_CAST")
                (renderer as javax.swing.ListCellRenderer<Any>).getListCellRendererComponent(
                    list() as javax.swing.JList<Any>, list().model.getElementAt(1)!!, 1, false, false,
                )
            } as javax.swing.JComponent).toolTipText
            assertEquals(null, tip)

            pressGapButton(1, ReviewGapAction.ADD)
            // A93: the gap of 20 s with 5 s cut at each end. The new point is selected and plays.
            assertEquals(25_000 to 35_000, host.list.first { it.id == "new" }.let { it.startMs to it.endMs })
            assertTrue(text("review-point-title").startsWith("Point 2 "))
            key("ctrl Z")
            assertEquals(listOf("a", "b", "c"), host.points().map { it.id })
            assertEquals(listOf("a|b"), window.gapKeys)
        }

    @Test
    fun `a same-side gap under 7 s gets no row`() =
        review(
            auto("a", 10_000), auto("b", 26_000),
            setup = {
                detected.putAll(mapOf("a" to 1, "b" to 1))
                seenSides.putAll(mapOf("a" to ServeSide.DEUCE, "b" to ServeSide.DEUCE))
            },
        ) {
            assertEquals(emptyList(), window.gapKeys)
            assertEquals(2, list().model.size)
        }

    /** The tooltip of the point row at the list index [index]. */
    private fun Opened.pointTip(index: Int): String? {
        @Suppress("UNCHECKED_CAST")
        val renderer = list().cellRenderer as javax.swing.ListCellRenderer<Any>
        @Suppress("UNCHECKED_CAST")
        val component = renderer.getListCellRendererComponent(list() as javax.swing.JList<Any>, list().model.getElementAt(index)!!, index, false, false)
        return (component as javax.swing.JComponent).toolTipText
    }

    @Test
    fun `the dot shows only the review state, and the list has no Not sure tag`() =
        review(auto("weak", 10_000, percent = 50), auto("done", 40_000, checked = true)) {
            @Suppress("UNCHECKED_CAST")
            val renderer = list().cellRenderer as javax.swing.ListCellRenderer<Any>
            @Suppress("UNCHECKED_CAST")
            val component = renderer.getListCellRendererComponent(list() as javax.swing.JList<Any>, list().model.getElementAt(0)!!, 0, false, false)
            component.setSize(420, 32)
            val image = BufferedImage(420, 32, BufferedImage.TYPE_INT_RGB)
            val g = image.createGraphics()
            component.paint(g)
            g.dispose()
            // A winner of 50 % had a yellow dot. Now the dot is blue: to review.
            assertEquals(org.litvin.ui.commons.Palette.BLUE.rgb and 0xFFFFFF, image.getRGB(420 - 22, 16) and 0xFFFFFF)
            assertEquals(null, pointTip(0))
            assertEquals(null, pointTip(1))
            val help = window.colorRows().map { it.second }
            assertTrue(help.contains("Dot: the point is to review"))
            assertFalse(help.any { it.contains("Not sure") })
            assertTrue(help.any { it.contains(ReviewGaps.SAME_SIDE_TEXT) })
        }

    // ---- A85: the outcome markup ----------------------------------------------------------------------

    @Test
    fun `the markup under the video has the winner buttons of the Points tab in basic mode, and a winner button accepts the point`() =
        review(auto("a", 10_000), auto("b", 30_000)) {
            assertTrue(shown("review-markup"))
            listOf("points-player-1-point", "points-no-point", "points-player-2-point", "points-override-score").forEach { assertTrue(shown(it), it) }
            assertFalse(shown("points-endings-row"))
            assertFalse(shown("points-serve-fault"))
            click("points-player-2-point")
            assertEquals(Outcome.P2, host.winners["a"])
            assertEquals(listOf("b"), host.open())
        }

    @Test
    fun `in basic mode a detected fault clip shows as a serve fault, and the review does not change its mark`() =
        review(fault("f", 4_000), auto("a", 10_000)) {
            assertTrue(text("review-point-title").endsWith(" · Serve fault"), text("review-point-title"))
            assertTrue(rowFault(0))
            assertFalse(rowFault(1))
            // Basic mode has no X: the key does nothing, as in the Points tab.
            key("X")
            assertEquals(listOf("f", "a"), host.open())
            key("Q")
            assertEquals(Outcome.P1, host.winners["f"])
            // The list follows the mark of the detection, and the review does not change that mark.
            assertTrue(rowFault(0))
            assertEquals(AutoKind.FAULT, host.list.first { it.id == "f" }.auto?.kind)
        }

    @Test
    fun `the keys of the markup are the keys of the Points tab, with no conflict with the keys of the review`() =
        review(auto("a", 10_000)) {
            val inputs = window.rootPane.getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW)
            val markupStrokes = window.markup.keys().map { javax.swing.KeyStroke.getKeyStroke(it.stroke) }
            // The same strokes as Q, W, E, the ending keys, X, and L of the Points tab.
            val pointsTab = org.litvin.ui.tabs.points.ScoringKeys.of({}, {}, {}, {}).map { javax.swing.KeyStroke.getKeyStroke(it.stroke) }
            assertEquals(pointsTab, markupStrokes)
            markupStrokes.forEach { stroke -> assertEquals("review.${window.markup.keys()[markupStrokes.indexOf(stroke)].stroke}", inputs.get(stroke)) }
            // Each stroke has one action: the window keys and the markup keys do not share a stroke.
            val all = inputs.keys().orEmpty().toList()
            assertEquals(all.size, all.toSet().size)
            // Enter and R accept the point and go to the next point (A74 review item 25). Shift+R and the pack keys
            // are not bound.
            assertEquals("review.ENTER", inputs.get(javax.swing.KeyStroke.getKeyStroke("ENTER")))
            assertEquals("review.R", inputs.get(javax.swing.KeyStroke.getKeyStroke("R")))
            assertNull(inputs.get(javax.swing.KeyStroke.getKeyStroke("T")))
            listOf("shift R", "ctrl R", "ctrl shift R").forEach { assertNull(inputs.get(javax.swing.KeyStroke.getKeyStroke(it)), it) }
        }

    @Test
    fun `the HDR warning shows only in the Expert tab`() {
        val hdr = "The video is HDR (HLG). The colors are not converted to SDR, and the ball can be harder to find."
        review(auto("a", 10_000), warnings = listOf(hdr, "No refined court model."), tab = ReviewTab.USER.name) {
            assertEquals(false, text("review-warning").contains("HDR"))
            assertTrue(text("review-warning").contains("No refined court model."))
            assertFalse(shown("review-warning-expert"))
            click("review-tab-1")
            assertTrue(shown("review-warning-expert"))
            assertTrue(text("review-warning-expert").contains("HDR"))
        }
        review(auto("a", 10_000), warnings = listOf(hdr), tab = ReviewTab.USER.name) {
            assertNull(window.contentPane.find("review-warning"))
            assertFalse(shown("review-warning-expert"))
        }
    }

    @Test
    fun `the court image switch shows in both tabs, hides the court image, and the window keeps the choice`() {
        val rally = org.litvin.autodetect.DetectedRally(
            start = 10.0, end = 20.0,
            chain = org.litvin.autodetect.ShotChain(shots = listOf(org.litvin.autodetect.ChainShot(t = 10.5, near = true, how = "first"))),
        )
        var saved = emptySet<String>()
        review(auto("a", 10_000), detections = mapOf("a" to rally), tab = ReviewTab.USER.name) {
            assertTrue(shown("review-court-switch"))
            assertTrue(window.courtOverlay.active)
            assertTrue(courtEvents().isNotEmpty())
            (window.contentPane.find("review-court-switch") as javax.swing.AbstractButton).doClick()
            assertTrue("COURT_OFF" in host.layers)
            assertTrue(courtEvents().isEmpty())
            click("review-tab-1")
            assertTrue(shown("review-court-switch"))
            saved = host.layers
        }
        review(auto("a", 10_000), detections = mapOf("a" to rally), tab = ReviewTab.USER.name, setup = { layers = saved }) {
            assertFalse((window.contentPane.find("review-court-switch") as javax.swing.AbstractButton).isSelected)
        }
    }

    private val chainRally = org.litvin.autodetect.DetectedRally(
        start = 10.0, end = 20.0,
        chain = org.litvin.autodetect.ShotChain(shots = listOf(org.litvin.autodetect.ChainShot(t = 10.5, near = true, how = "first"))),
    )

    @Test
    fun `the Expert tab has the court image switch in the overlay settings, and the User tab below the video`() {
        val overlay = org.litvin.autodetect.DetectImportLab.OverlayInfo(File("overlay-1.json"), null)
        review(auto("a", 10_000), overlay = overlay, detections = mapOf("a" to chainRally)) {
            assertNull(window.contentPane.find("review-court-switch"))
            val dialog = window.overlaySettingsDialog()
            assertFalse(dialog.isVisible)
            val switch = dialog.contentPane.find("review-court-switch") as javax.swing.AbstractButton
            assertTrue(switch.isVisible)
            switch.doClick()
            assertTrue("COURT_OFF" in host.layers)
            click("review-tab-0")
            assertTrue(shown("review-court-switch"))
            assertNull(dialog.contentPane.find("review-court-switch"))
            click("review-tab-1")
            assertNull(window.contentPane.find("review-court-switch"))
            assertNotNull(dialog.contentPane.find("review-court-switch"))
        }
    }

    @Test
    fun `the User tab shows the court image switch and the court image only for an Advanced result`() {
        review(auto("a", 10_000), detections = mapOf("a" to chainRally), tab = ReviewTab.USER.name,
            setup = { levels["a"] = org.litvin.autodetect.DetectLevel.MEDIUM }) {
            assertFalse(shown("review-court-switch"))
            assertTrue(courtEvents().isEmpty())
            // The Expert tab keeps the switch (debug view).
            click("review-tab-1")
            assertTrue(shown("review-court-switch"))
        }
        review(auto("a", 10_000), detections = mapOf("a" to chainRally), tab = ReviewTab.USER.name,
            setup = { levels["a"] = org.litvin.autodetect.DetectLevel.ADVANCED }) {
            assertTrue(shown("review-court-switch"))
            assertTrue(courtEvents().isNotEmpty())
        }
    }

    @Test
    fun `fast review plays a point from 7 s before its end, and the window keeps the choice`() {
        val short = PointV1(id = "c", startMs = 70_000, endMs = 75_000, auto = AutoMarkV1(AutoKind.RALLY, 80, false, 1))
        var saved = emptySet<String>()
        review(auto("a", 10_000), auto("b", 30_000), short, tab = ReviewTab.USER.name) {
            assertTrue(shown("review-fast"))
            assertEquals(10_000L, player.timeMs)
            (window.contentPane.find("review-fast") as javax.swing.AbstractButton).doClick()
            assertTrue("FAST_REVIEW" in host.layers)
            // Accept, next: point b (30 s to 40 s) plays from 33 s, and pauses at its end.
            click("review-accept")
            assertEquals(33_000L, player.timeMs)
            assertTrue(player.playing)
            // A point shorter than 7 s plays from its start.
            key("R")
            assertEquals(70_000L, player.timeMs)
            click("review-tab-1")
            assertTrue(shown("review-fast"))
            saved = host.layers
        }
        review(auto("a", 10_000), auto("b", 30_000), tab = ReviewTab.USER.name, setup = { layers = saved }) {
            assertTrue((window.contentPane.find("review-fast") as javax.swing.AbstractButton).isSelected)
            // The first point to review shows from 7 s before its end too.
            assertEquals(13_000L, player.timeMs)
        }
    }

    // ---- A87: the server and serve side check ---------------------------------------------------------

    @Test
    fun `the point where the server starts to disagree with the score has a mark, and it updates at once`() =
        review(auto("a", 10_000), auto("b", 30_000), auto("c", 50_000), auto("d", 70_000), setup = {
            servers.putAll(mapOf("a" to 1, "b" to 1, "c" to 1, "d" to 1))
            detected.putAll(mapOf("a" to 1, "b" to 2, "c" to 2, "d" to 1))
            scoreSides.putAll(mapOf("a" to ServeSide.DEUCE, "b" to ServeSide.AD, "c" to ServeSide.DEUCE, "d" to ServeSide.AD))
            seenSides.putAll(mapOf("a" to ServeSide.DEUCE, "b" to ServeSide.AD, "c" to ServeSide.DEUCE, "d" to ServeSide.DEUCE))
        }) {
            // b and c have another server: only b, the start of the run, has a mark. The side of d gets no mark.
            assertEquals(listOf(null, "Server from here", null, null), (0..3).map { ReviewServeCheck.tag(rowCheck(it)) })
            assertTrue(text("review-count").endsWith(" · 1 server"), text("review-count"))
            assertEquals("Serve side: deuce", text("review-serve-side"))
            assertEquals(" ", text("review-check-note"))
            next()
            assertEquals("Serves: Anna · the detection saw Bea", text("review-server"))
            // b and c are 2 points of one game with another server: a place of the game check. Its text wins (one rule).
            assertEquals(
                "Point 2, game 1: from here the detected server does not agree with the score. A game end is probably " +
                    "missing or extra before it.",
                text("review-check-note"),
            )
            next()
            assertEquals("The server order broke at point 2.", text("review-check-note"))
            next()
            // The selected point keeps its side line.
            assertEquals("Serve side: ad · the detection saw deuce", text("review-serve-side"))
            assertEquals(org.litvin.ui.commons.Palette.YELLOW, (window.contentPane.find("review-serve-side") as JLabel).foreground)
            // S on point c gives it the server that the detection saw: b is now a single point, at once.
            previous()
            key("S")
            assertFalse(rowCheck(2).any)
            assertEquals("Server", ReviewServeCheck.tag(rowCheck(1)))
            assertTrue(text("review-count").endsWith(" · 1 server"), text("review-count"))
        }

    /** The check of the row at [index] of the list (A87). */
    private fun Opened.rowCheck(index: Int): ReviewServeCheck.Result {
        val row = pointRow(index)
        return row.javaClass.getDeclaredField("check").apply { isAccessible = true }.get(row) as ReviewServeCheck.Result
    }

    /** The events of the overlay on the video that come from the court image (its court lines). */
    private fun Opened.courtEvents(): List<String> {
        val area = java.awt.geom.Rectangle2D.Double(0.0, 0.0, 1280.0, 720.0)
        val all = player.overlay?.assEvents(area).orEmpty()
        val court = window.courtOverlay.events(area)
        return all.filter { it in court }
    }

    private fun fault(id: String, startMs: Int) =
        PointV1(id = id, startMs = startMs, endMs = startMs + 3_000, auto = AutoMarkV1(AutoKind.FAULT, null, false, 1))

    private fun Opened.list() = window.contentPane.find("review-list") as javax.swing.JList<*>

    /** The point row of the list item at [index] (a PointItem holds a Row; A92). */
    private fun Opened.pointRow(index: Int): Any {
        val item = list().model.getElementAt(index)!!
        return item.javaClass.getDeclaredField("row").apply { isAccessible = true }.get(item)
    }

    /** True when the row at [index] of the list is a serve fault (A85). */
    private fun Opened.rowFault(index: Int): Boolean {
        val row = pointRow(index)
        return row.javaClass.getDeclaredField("fault").apply { isAccessible = true }.getBoolean(row)
    }

    @Test
    fun `the shots of a point show only for a result of the level Advanced`() {
        // A159 (the user, 2026-12-10): the shot panel with the speeds is in Advanced only.
        val chain = org.litvin.autodetect.ShotChain(shots = listOf(
            org.litvin.autodetect.ChainShot(t = 10.5, near = true, how = "first", end = "in", tEnd = 11.2, kmh = 150.0),
            org.litvin.autodetect.ChainShot(t = 11.8, near = false, how = "hit", end = "net", tEnd = 12.6, kmh = 90.0),
        ))
        val rally = org.litvin.autodetect.DetectedRally(start = 10.0, end = 20.0, chain = chain)
        review(
            auto("a", 10_000), auto("b", 30_000),
            detections = mapOf("a" to rally, "b" to rally.copy(start = 30.0, end = 40.0, chain = chain.copy(shots = chain.shots.map { it.copy(t = it.t + 20) }))),
            setup = { levels["a"] = org.litvin.autodetect.DetectLevel.MEDIUM; levels["b"] = org.litvin.autodetect.DetectLevel.ADVANCED },
        ) {
            assertEquals(emptyList(), window.shownShots)
            next()
            assertEquals(listOf(150, 90), window.shownShots.map { it.kmh?.toInt() })
        }
    }
}

private fun Container.find(name: String): Component? {
    for (child in components) {
        if (child.name == name) return child
        if (child is Container) child.find(name)?.let { return it }
    }
    return null
}
