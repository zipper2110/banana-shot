package org.litvin.ui.tabs.points.detect

import org.litvin.analytics.AnalyticsEvent.DetectReviewAct as act
import org.litvin.i18n.tr
import org.litvin.ui.tabs.points.ScoreRequest
import org.litvin.ui.tabs.points.PointControlsState
import java.nio.file.Files
import java.awt.geom.Rectangle2D
import java.awt.Graphics2D
import java.awt.Graphics
import java.awt.Color
import org.litvin.ui.commons.AppShortcuts
import org.litvin.ui.commons.ScoreboardSceneImage
import org.litvin.export.scoreboard.ScoreboardScene
import org.litvin.export.scoreboard.ScoreboardAss
import org.litvin.scoring.ScoreboardSettingsV1
import org.litvin.scoring.ScoreV1
import org.litvin.scoring.ScoreIO
import org.litvin.ui.tabs.points.ui.ScoreSettingsEditor
import org.litvin.ui.tabs.points.PointsScoring
import org.junit.jupiter.api.Test
import org.litvin.adjustments.AdjustmentsV1
import org.litvin.media.PlayerStatus
import org.litvin.media.SwingMediaPlayer
import org.litvin.media.VideoOverlay
import org.litvin.points.AutoKind
import org.litvin.points.AutoMarkV1
import org.litvin.points.PointV1
import org.litvin.scoring.Outcome
import org.litvin.ui.tabs.points.ui.ScorePlayers
import java.awt.Component
import java.awt.Container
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A197 (way B): the review window of the first release ([RoughReview]) on [ReviewPoints] only. No window shows on the
 * screen. With -Ddetect.snapshot=<folder> the test writes a picture of the window.
 */
class RoughReviewTest {
    /** The gap items and the long-gap rows are off in the release ([GapItems.enabled]); the tests of their code turn them on. */
    @org.junit.jupiter.api.BeforeEach
    fun gapItemsOn() {
        org.litvin.autodetect.GapItems.enabled = true
    }

    @org.junit.jupiter.api.AfterEach
    fun gapItemsOff() {
        org.litvin.autodetect.GapItems.enabled = false
    }

    private class Host(var list: List<PointV1>) : ReviewPoints {
        override val players = ScorePlayers("Anna", "Bea")
        val winners = mutableMapOf<String, Outcome>()
        /** Advanced mode of the fake markup ([WinnerScoring]): X and L give these clips the serve fault or the let. */
        var advanced = false
        val serveEndings = mutableMapOf<String, ScoreRequest>()
        var warningList = emptyList<String>()
        var layers = emptySet<String>()
        val declined = mutableListOf<String>()
        private var next = 0

        override fun points() = list.sortedBy { it.startMs }
        var range: LongRange? = null
        override val matchRangeMs: LongRange? get() = range
        override fun winnerOf(pointId: String) = winners[pointId] ?: Outcome.NONE
        override fun winnerSet(pointId: String) = scoring?.outcomeSet(pointId) ?: winners[pointId]
        /** False: no open project, so the review has no markup (A197 item 17). */
        var keepsWinners = true
        val serverSwitches = mutableListOf<String>()
        /** The scoring of the Points tab, for the scoreboard and the markup (A197 items 12 and 17). */
        var scoring: PointsScoring? = null
        override fun scoreboardAt(timeMs: Long) = scoring?.scoreboardAt(timeMs)
        override fun markup(onScoreChanged: () -> Unit): ReviewMarkup? {
            val real = scoring
            if (real != null) {
                val markup = ReviewMarkup(real.reviewScoring {})
                real.reviewShown(ReviewRenderer { markup.render(); onScoreChanged() })
                return markup
            }
            return if (keepsWinners) ReviewMarkup(WinnerScoring(this)) else null
        }
        override fun switchServer(pointId: String) {
            serverSwitches += pointId
            scoring?.switchServerOf(pointId)
        }
        override fun toggleFavorite(pointId: String) {
            list = list.map { if (it.id == pointId) it.copy(favorite = !it.favorite) else it }
        }
        override fun setServer(pointId: String, player: Int) {
            scoring?.setServerOf(pointId, player)
        }
        override fun gameMarks() = scoring?.gameMarks().orEmpty()
        /** The clips after which the user typed the score: from [scoring], or this set with no score. */
        var scoreSet: Set<String> = emptySet()
        override fun scoreSetIds() = scoring?.scoreSetIds() ?: scoreSet
        override fun serverOf(pointId: String) = scoring?.serverOf(pointId)
        override fun hasServerMark() = scoring?.serverMarkIds()?.isNotEmpty() == true
        override fun gamePlaces() = scoring?.gamePlaces().orEmpty()
        override fun serveSideOf(pointId: String) = scoring?.serveSideOf(pointId)
        /** The rules of the score: with them, the list of an Advanced result is grouped by games. */
        var rules: org.litvin.scoring.MatchRulesV1? = null
        override fun matchRules() = rules
        /** True: the host keeps the bounds in steps of 10 ms, as the app (PointsDispatcher.updatePoint). */
        var round = false
        override fun setBounds(pointId: String, startMs: Long, endMs: Long): Boolean {
            if (endMs <= startMs) return false
            val s = if (round) org.litvin.shared.util.Timecode.roundTo10ms(startMs) else startMs.toInt()
            val e = if (round) org.litvin.shared.util.Timecode.roundTo10ms(endMs) else endMs.toInt()
            list = list.map { if (it.id == pointId) it.copy(startMs = s, endMs = e) else it }
            return true
        }
        override fun deletePoint(pointId: String) {
            list = list.filter { it.id != pointId }
        }
        override fun declinePoint(pointId: String) {
            declined += pointId
            deletePoint(pointId)
        }
        /** A197 item 31: the delete reasons of label mode. */
        val reasons = mutableMapOf<String, String>()
        override fun declinePoint(pointId: String, reason: String?) {
            reason?.let { reasons[pointId] = it }
            declinePoint(pointId)
        }
        override fun restorePoint(point: PointV1, winner: Outcome): Boolean {
            list = list + point
            winners[point.id] = winner
            return true
        }
        override fun addPoint(startMs: Long, endMs: Long): String = "new${next++}".also { id ->
            list = list + PointV1(id = id, startMs = startMs.toInt(), endMs = endMs.toInt())
        }
        override fun markChecked(pointIds: Collection<String>) {
            list = list.map { if (it.id in pointIds && it.auto != null) it.copy(auto = it.auto.copy(checked = true)) else it }
        }
        override fun setGameAccepted(pointIds: Collection<String>, accepted: Boolean): Set<String> {
            val changed = list.filter { it.id in pointIds && it.auto != null && !it.auto.checked && it.auto.gameAccepted != accepted }.map { it.id }.toSet()
            list = list.map { if (it.id in changed) it.copy(auto = it.auto!!.copy(gameAccepted = accepted)) else it }
            return changed
        }
        /** Step 5, part 2: the point ids of each "Swap players"; the fake swaps the near player of the marks. */
        val swaps = mutableListOf<Set<String>>()
        override fun swapPlayers(pointIds: Set<String>, nearFallback: Map<String, Int>) {
            swaps += pointIds
            list = list.map { p ->
                val near = p.auto?.nearPlayer ?: nearFallback[p.id]
                if (p.id in pointIds && p.auto != null && near != null) p.copy(auto = p.auto.copy(nearPlayer = 3 - near)) else p
            }
        }
        /** Step 5, part 5: the notes of the lab tools. */
        val notes = mutableMapOf<String, String>()
        override fun noteOf(pointId: String) = notes[pointId].orEmpty()
        override fun setNote(pointId: String, text: String) {
            notes[pointId] = text
        }
        override fun warnings() = warningList
        override fun overlayLayers() = layers
        override fun setOverlayLayers(layers: Set<String>) {
            this.layers = layers
        }

        fun open() = list.filter { it.auto?.checked == false }.map { it.id }
    }

    /** The basic markup of the fake host: the winner of each clip only, as the default markup of the lab review. */
    private class WinnerScoring(private val host: Host) : ReviewScoring {
        override val players get() = host.players
        override val isAdvanced get() = host.advanced
        override fun stateOf(pointId: String?): PointControlsState {
            val points = host.points()
            val index = points.indexOfFirst { it.id == pointId }
            if (index < 0) return PointControlsState(total = points.size, advanced = host.advanced)
            return PointControlsState(index = index, total = points.size, outcome = host.winners[pointId] ?: Outcome.NONE, canScore = true, advanced = host.advanced)
        }
        override fun apply(request: ScoreRequest, pointId: String) {
            when (request) {
                is ScoreRequest.Winner -> host.winners[pointId] = request.outcome
                ScoreRequest.Fault, ScoreRequest.Let -> host.serveEndings[pointId] = request
                else -> {}
            }
        }
        override fun answerServer(pointId: String, player: Int) {}
        override fun overrideScore(pointId: String, parent: javax.swing.JComponent) {}
        override fun endingOf(pointId: String): org.litvin.scoring.Ending? = null
        override fun choiceOf(choices: List<org.litvin.scoring.EndingChoice>, pointId: String) = choices.first()
    }

    private class Player : SwingMediaPlayer {
        /** The overlay that the review sends to the video (the ASS events of mpv). */
        var overlay: VideoOverlay? = null
        /** For the snapshot: the scoreboard of a time, drawn with Java2D at the place of the mpv overlay. */
        var board: ((Long) -> Pair<ScoreboardScene, ScoreboardSettingsV1>?)? = null
        override val component: Component = object : JPanel() {
            override fun paintComponent(g: Graphics) {
                super.paintComponent(g)
                val (scene, style) = board?.invoke(timeMs) ?: return
                val w = width.toDouble()
                val h = (w * 9 / 16).coerceAtMost(height.toDouble())
                val y = (height - h) / 2
                g.color = Color.BLACK
                g.fillRect(0, y.toInt(), width, h.toInt())
                val place = ScoreboardAss.place(scene, style, 0.0, y, w, h)
                ScoreboardSceneImage.draw(g as Graphics2D, scene, place.x, place.y, place.scale)
            }
        }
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
        override fun setPreviewOverlay(overlay: VideoOverlay?) {
            this.overlay = overlay
        }
        override fun stepFrameForward(maximumTimeMs: Long): Long { timeMs += 33; return timeMs }
        override fun stepFrameBackward(minimumTimeMs: Long): Long { timeMs -= 33; return timeMs }
        override fun nextFrame() = Unit
        override fun setSubtitleFile(file: File) = true
        override fun activatePreview(reason: String) = Unit
        override fun deactivatePreview(reason: String) = Unit
        override fun close() { closed = true }
    }

    private class Opened(val window: RoughReview, val host: Host, val player: Player) {
        var closedCalls = 0
        fun click(name: String) = (window.find(name) as JButton).doClick()
        fun key(key: String) = window.actionMap.get("review.$key").actionPerformed(null)
        fun text(name: String) = (window.find(name) as JLabel).text
        fun shown(name: String) = window.find(name)?.isVisible == true
        val list get() = window.find("review-list") as javax.swing.JList<*>
    }

    private fun review(vararg points: PointV1, setup: Host.() -> Unit = {}, block: Opened.() -> Unit) =
        review(points.toList(), null, false, setup, block = block)

    private fun review(
        points: List<PointV1>, projectDir: File?, labelMode: Boolean, setup: Host.() -> Unit = {},
        analytics: org.litvin.analytics.Analytics = org.litvin.analytics.DisabledAnalytics, block: Opened.() -> Unit,
    ) {
        SwingUtilities.invokeAndWait {
            val host = Host(points).apply(setup)
            val player = Player()
            lateinit var opened: Opened
            val window = RoughReview(player, File("video.mp4"), AdjustmentsV1(), host, null, projectDir, labelMode, analytics) { opened.closedCalls++ }
            opened = Opened(window, host, player)
            try {
                opened.block()
            } finally {
                window.close()
            }
        }
    }

    @Test
    fun `after a switch the selected row is the first row in view, but a click or an edit does not move the list`() {
        // The user (2026-12-27): "the current point is on top" after R, Shift+R and the start of the review
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless())
        val points = (0 until 25).map { i ->
            PointV1(id = "p$i", startMs = 10_000 + i * 20_000, endMs = 18_000 + i * 20_000, auto = AutoMarkV1(AutoKind.RALLY, null, false))
        }
        review(points, null, false) {
            val frame = javax.swing.JFrame().apply {
                contentPane = window
                setSize(1300, 560)
                addNotify()
                validate()
            }
            try {
                fun settle() {
                    frame.validate()
                    window.scrollForTest()
                }
                window.selectPoint("p3")
                settle()
                // The user (2026-12-30): a selected row that is in view already does not move the list
                assertEquals(0, window.firstVisibleRowForTest)
                window.selectPoint("p12")
                settle()
                assertEquals(list.selectedIndex, window.firstVisibleRowForTest)          // a switch: the point is on top
                key("R")
                settle()
                assertEquals("p13", window.selectedPointId)
                assertEquals(list.selectedIndex - 1, window.firstVisibleRowForTest)      // in view: the list does not move
                val top = window.firstVisibleRowForTest
                key("Q")                                                                 // an edit of the current point
                settle()
                assertEquals(top, window.firstVisibleRowForTest)
                list.selectedIndex = top + 2                                             // a click on a row in view
                settle()
                assertEquals(top, window.firstVisibleRowForTest)
                window.selectPoint("p24")                                                // the end of the list
                settle()
                assertEquals(list.model.size - 1, list.lastVisibleIndex)
                assertTrue(window.firstVisibleRowForTest < list.selectedIndex)
            } finally {
                frame.dispose()
            }
        }
    }

    @Test
    fun `the review hints show in order - the panel under the video, then Accept next, then the others`() {
        // The author, 2026-12-19: the first review hint is two hints (1a under the video, 1b at "Accept, next")
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless())
        val closed = HashSet<org.litvin.ui.commons.HintId>()
        val registry = object : org.litvin.ui.commons.HintRegistry {
            override fun isDismissed(hint: org.litvin.ui.commons.HintId) = hint in closed
            override fun dismiss(hint: org.litvin.ui.commons.HintId) {
                closed += hint
            }
            override fun resetAll() = closed.clear()
        }
        val hints = org.litvin.ui.commons.HintController(registry).apply { dialogShowing = { false } }
        var frame: javax.swing.JFrame? = null
        var window: RoughReview? = null
        fun waitFor(what: String, check: () -> Boolean) {
            val end = System.currentTimeMillis() + 5_000
            while (System.currentTimeMillis() < end) {
                var ok = false
                SwingUtilities.invokeAndWait { ok = check() }
                if (ok) return
                Thread.sleep(50)
            }
            kotlin.test.fail("No $what: shown ${hints.shownHint}, waiting ${hints.waitingHints}")
        }
        try {
            SwingUtilities.invokeAndWait {
                // A narrow window: the hint "Hide the list" (11) waits too
                window = RoughReview(Player(), File("video.mp4"), AdjustmentsV1(), Host(listOf(rough("a", 10_000), rough("b", 30_000))), null, null,
                    labelMode = false, hints = hints) {}
                frame = javax.swing.JFrame().apply {
                    contentPane = window
                    setSize(1000, 700)
                    isVisible = true
                }
            }
            waitFor("hint under the video") { hints.shownHint == org.litvin.ui.commons.HintId.REVIEW_PLAY }
            assertTrue(org.litvin.ui.commons.HintId.REVIEW_ACCEPT in hints.waitingHints, "Accept, next waits for the hint under the video")
            SwingUtilities.invokeAndWait { hints.dismiss(org.litvin.ui.commons.HintId.REVIEW_PLAY) }
            waitFor("Accept, next") { hints.shownHint == org.litvin.ui.commons.HintId.REVIEW_ACCEPT }
            assertEquals(null, hints.waitingHints.firstOrNull { it == org.litvin.ui.commons.HintId.REVIEW_PLAY })
            SwingUtilities.invokeAndWait { hints.dismiss(org.litvin.ui.commons.HintId.REVIEW_ACCEPT) }
            waitFor("Hide the list") { hints.shownHint == org.litvin.ui.commons.HintId.REVIEW_HIDE_LIST }
        } finally {
            SwingUtilities.invokeAndWait {
                window?.close()
                hints.close()
                frame?.dispose()
            }
        }
    }

    @Test
    fun `the list collapses, its buttons go under the video, the keys work, and the next review opens collapsed`() {
        // The user (2026-12-18): a button collapses the list; "Show the list" under the video shows it again
        var kept = emptySet<String>()
        fun inside(component: java.awt.Component?, name: String) = generateSequence(component) { it.parent }.any { it.name == name }
        val buttons = listOf("review-accept", "review-previous", "review-delete", "review-add")
        review(rough("a", 10_000), rough("b", 30_000), setup = { layers = kept }) {
            assertTrue(shown("review-side"))
            assertFalse(shown("review-dock"))
            // Option 2 (the author): "Hide the list" is at the bottom of the side, not in the column names
            assertTrue(inside(window.find("review-side-hide"), "review-side-hide-row"))
            assertEquals(0, (window.find("review-columns") as java.awt.Container).componentCount)
            assertEquals("Hide the list", (window.find("review-side-hide") as JButton).text)
            click("review-side-hide")
            assertTrue(window.sideCollapsed)
            assertFalse(shown("review-side"))
            assertTrue(shown("review-dock"))
            buttons.forEach { assertTrue(inside(window.find(it), "review-dock"), it) }
            assertEquals("To review: 2 of 2 points", text("review-dock-count"))
            assertEquals(setOf(RoughReview.SIDE_COLLAPSED), host.layers)
            key("R")                                                                  // the keys work the same
            assertEquals(listOf("b"), host.open())
            assertEquals("To review: 1 of 2 points", text("review-dock-count"))
            kept = host.layers
        }
        review(rough("a", 10_000), rough("b", 30_000), setup = { layers = kept }) {
            assertTrue(window.sideCollapsed)
            assertFalse(shown("review-side"))
            click("review-side-show")
            assertTrue(shown("review-side"))
            assertFalse(shown("review-dock"))
            buttons.forEach { assertTrue(inside(window.find(it), "review-side"), it) }
            assertEquals(emptySet(), host.layers)
        }
    }

    @Test
    fun `under the video Delete and Add point after have the height of the other buttons`() {
        // The user (2026-12-28): the 2 buttons were 2 times higher, because their pair kept the width of the narrow side
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless())
        review(rough("a", 10_000), rough("b", 30_000)) {
            val frame = javax.swing.JFrame().apply {
                contentPane = window
                setSize(1300, 700)
                addNotify()
                validate()
            }
            try {
                val delete = window.find("review-delete")!!
                delete.parent.setSize(120, delete.parent.height)                         // the pair one over the other
                window.setSideCollapsed(true)
                frame.validate()
                val accept = window.find("review-accept")!!
                assertTrue(accept.height > 0)
                assertEquals(accept.height, delete.height)
                assertEquals(accept.height, window.find("review-add")!!.height)
                assertTrue(window.find("review-dock")!!.height < 2 * accept.height + 8)
            } finally {
                frame.dispose()
            }
        }
    }

    @Test
    fun `under the video in a narrow window Previous Delete and Add show only their icons, and no part goes over another`() {
        // 2026-12-28: in a narrow window, Dismiss went over "Next"
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless())
        review(rough("a", 10_000), rough("b", 30_000)) {
            val frame = javax.swing.JFrame().apply {
                contentPane = window
                setSize(1600, 700)
                addNotify()
                validate()
            }
            try {
                window.setSideCollapsed(true)
                frame.validate()
                val previous = window.find("review-previous") as JButton
                assertTrue(previous.text.isNotEmpty())                                   // a wide window: the full texts
                frame.setSize(640, 700)
                frame.validate()
                frame.validate()
                assertEquals("", previous.text)
                assertEquals("", (window.find("review-add") as JButton).text)
                val show = window.find("review-side-show")!!
                assertTrue(show.x + show.width <= window.find("review-accept")!!.x)
                frame.setSize(1600, 700)
                frame.validate()
                frame.validate()
                assertTrue(previous.text.isNotEmpty())                                   // wide again: the full texts again
            } finally {
                frame.dispose()
            }
        }
    }

    @Test
    fun `on a small window the bounds bar has a 30 percent lower track`() =
        review(rough("a", 10_000)) {
            // The user (2026-12-18): the video gets the height. With no shots, the bar has no shot tracks.
            val bar = window.find("review-bounds-bar") as ReviewBoundsBar
            window.setSize(1600, 1300)
            window.doLayout()
            assertFalse(bar.low)
            assertEquals(18 + 42 + 4, bar.preferredSize.height)
            window.setSize(1229, 730)
            window.doLayout()
            assertTrue(bar.low)
            assertEquals(18 + 29 + 4, bar.preferredSize.height)
        }

    @Test
    fun `in a low window Previous, Delete and Add point after are compact in one row, with the full texts in the tooltips`() =
        review(rough("a", 10_000), rough("b", 30_000), setup = { warningList = listOf("No tennis court found in the video.") }) {
            // The manager (2026-12-18): the list keeps about 5 rows at 1280x700, also with a warning
            fun lay(c: java.awt.Component) {
                c.doLayout()
                if (c is java.awt.Container) c.components.forEach(::lay)
            }
            val previous = window.find("review-previous") as JButton
            val delete = window.find("review-delete") as JButton
            val add = window.find("review-add") as JButton
            window.setSize(1600, 1300)
            repeat(2) { lay(window) }
            assertEquals(tr("detect.review.previous"), previous.text)
            assertEquals(tr("detect.review.previousTip"), previous.toolTipText)
            window.setSize(1229, 420)
            repeat(2) { lay(window) }
            listOf(previous to "detect.review.previous", delete to "detect.review.delete", add to "detect.review.add").forEach { (b, key) ->
                assertEquals("", b.text, key)
                assertEquals(tr(key), b.accessibleContext.accessibleName, key)
                assertTrue(b.toolTipText.contains(tr(key)), key)
            }
            assertEquals(previous.y, javax.swing.SwingUtilities.convertPoint(delete.parent, delete.location, previous.parent).y)
            assertTrue(previous.width < delete.parent.width)
            // Accept keeps its text
            assertEquals(tr("detect.review.accept"), (window.find("review-accept") as JButton).text)
            window.setSize(1600, 1300)
            repeat(2) { lay(window) }
            assertEquals(tr("detect.review.delete"), delete.text)
            assertEquals(trUndo("detect.review.deleteTip", "key" to AppShortcuts.DELETE.display), delete.toolTipText)
        }

    @Test
    fun `the release review has the points and no lab parts, and Accept all marks them and closes`() =
        review(rough("a", 10_000), rough("b", 30_000), setup = { warningList = listOf("No tennis court found in the video.") }) {
            listOf("review-tab", "review-near", "review-server", "review-overlay-row",
                "review-court-switch", "review-colors-help", "review-evidence", "review-note", "review-check").forEach {
                assertNull(window.find(it), it)
            }
            assertNull(window.actionMap.get("review.V"))
            assertEquals("To review: 2 of 2 points", text("review-count"))
            assertTrue(text("review-warning").contains("No tennis court found in the video."))
            // The user (2026-12-18): no title row of the selected point: the chip over the video names it
            assertNull(window.find("review-point-title"))
            assertEquals(2, list.model.size)
            // Option B (the user, 2026-12-17): the chip over the video; no serve side chip (from the score only; no score here)
            assertEquals(listOf("Point 1 of 2"), window.chipTextsForTest)
            assertEquals(listOf("review-accept", "review-previous", "review-delete", "review-add").map { true }, listOf("review-accept", "review-previous", "review-delete", "review-add").map(::shown))
            listOf("review-accept-all", "review-later", "review-next-gap", "review-bar-hint").forEach { assertNull(window.find(it), it) }
            snapshot(window, "rough-review")
            key("R")                                                              // accept a, and play b
            assertEquals(listOf("b"), host.open())
            assertEquals("b", window.selectedPointId)
            assertTrue(player.playing)
            key("shift R")                                                        // option B: Shift+R goes to the point before
            assertEquals("a", window.selectedPointId)
            assertEquals(listOf("b"), host.open())
            window.acceptAll()
            assertEquals(emptyList(), host.open())
            assertEquals(1, closedCalls)
            assertTrue(player.closed)
        }

    @Test
    fun `an edge goes over the next point, the bar deletes the covered point, and the rows show the overlap (the user, 2026-12-17)`() =
        review(rough("a", 10_000), rough("b", 21_000), rough("c", 40_000)) {
            window.setSize(1300, 780)
            window.addNotify()
            window.validate()
            val bar = window.find("review-bounds-bar") as ReviewBoundsBar
            // The end of point 1 goes over point 2: before, it stopped at the start of point 2
            bar.dragForTest(bar.xForTest(20_000), bar.xForTest(25_000))
            assertEquals(10_000, host.points().first().startMs)
            assertTrue(kotlin.math.abs(host.points().first().endMs - 25_000) < 100, host.points().first().endMs.toString())   // a pixel of the bar
            assertEquals(mapOf("a" to listOf(2), "b" to listOf(1)), window.overlapsForTest())
            assertTrue(shown("review-overlap-note"))
            assertTrue(text("review-overlap-note").contains("Overlaps point 2."), text("review-overlap-note"))
            val delete = bar.deleteButtonsForTest.single()
            assertEquals("review-delete-overlapped-2", delete.name)
            assertTrue(delete.isVisible)
            // The pointer stays at the right end of the bar: the window grows, and the end follows it
            val end = bar.windowForTest.last
            bar.dragForTest(bar.xForTest(25_000), bar.width - 11, grows = 20)
            // 20 steps of 250 ms; the pointer is a pixel inside the end of the bar
            assertTrue(kotlin.math.abs(host.points().first().endMs - (end + 20 * 250)) < 100, host.points().first().endMs.toString())
            // One click on Delete over point 2 deletes it; point 1 stays selected; Ctrl+Z puts it back
            bar.deleteButtonsForTest.single().doClick()
            assertEquals(listOf("b"), host.declined)
            assertEquals(listOf("a", "c"), host.points().map { it.id })
            assertEquals("a", window.selectedPointId)
            assertFalse(shown("review-overlap-note"))
            assertTrue(bar.deleteButtonsForTest.isEmpty())
            key(AppShortcuts.UNDO.keyStroke)
            assertEquals(listOf("a", "b", "c"), host.points().map { it.id })
            assertEquals(mapOf("a" to listOf(2), "b" to listOf(1)), window.overlapsForTest())
        }

    @Test
    fun `delete, add and undo work as in the lab review`() = review(rough("a", 10_000), rough("b", 30_000), rough("c", 50_000)) {
        key("DELETE")                                                             // an automatic point goes with no question
        assertEquals(listOf("a"), host.declined)
        assertEquals(listOf("b", "c"), host.points().map { it.id })
        key(AppShortcuts.UNDO.keyStroke)
        assertEquals(listOf("a", "b", "c"), host.points().map { it.id })
        assertEquals("a", window.selectedPointId)
        key("N")                                                                  // a point after a, up to b
        val added = host.points().map { it.id } - setOf("a", "b", "c")
        assertEquals(1, added.size)
        assertEquals(4, list.model.size)
        key(AppShortcuts.UNDO.keyStroke)
        assertEquals(listOf("a", "b", "c"), host.points().map { it.id })
    }

    @Test
    fun `A and the star of a row turn the favorite on and off, and a deleted favorite comes back as a favorite`() =
        review(rough("a", 10_000), rough("b", 30_000), rough("c", 50_000)) {
            key("A")
            assertEquals(listOf("a"), window.favoriteIds)
            assertEquals(listOf("a", "b", "c"), host.open())                          // a favorite is not an accepted point
            key("DELETE")
            assertEquals(emptyList(), window.favoriteIds)
            key(AppShortcuts.UNDO.keyStroke)
            assertEquals(listOf("a"), window.favoriteIds)

            list.setSize(RoughReview.SIDE_MIN_WIDTH, 3 * RoughReview.ROW_HEIGHT)
            val cell = list.getCellBounds(2, 2)
            fun mouse(id: Int, x: Int) = java.awt.event.MouseEvent(
                list, id, 0L, java.awt.event.InputEvent.BUTTON1_DOWN_MASK, x, cell.y + cell.height / 2, 1, false, java.awt.event.MouseEvent.BUTTON1,
            )
            val star = cell.x + cell.width - RoughReview.STAR_RIGHT + RoughReview.STAR_WIDTH / 2
            val pressed = java.awt.event.MouseEvent.MOUSE_PRESSED
            val tip = tr("points.favorite.tooltip", "key" to "A")
            assertEquals(tip, list.getToolTipText(mouse(java.awt.event.MouseEvent.MOUSE_MOVED, star)))
            // The manager (2026-12-30): a point with no winner has the warning sign, and its tip says it
            assertEquals(tr("review.games.noWinnerTip"), list.getToolTipText(mouse(java.awt.event.MouseEvent.MOUSE_MOVED, RoughReview.START_X)))
            list.dispatchEvent(mouse(pressed, star))
            assertEquals(listOf("a", "c"), window.favoriteIds)
            assertEquals("a", window.selectedPointId)                                 // the star does not select its row
            list.dispatchEvent(mouse(pressed, star))
            assertEquals(listOf("a"), window.favoriteIds)
            key("A")
            assertEquals(emptyList(), window.favoriteIds)
            key("A")
            snapshot(window, "review-favorites")                                      // last: it changes the window
        }

    @Test
    fun `detection steps - the review tells its open, each user action once, and its close`() {
        val analytics = org.litvin.analytics.RecordingAnalytics()
        review(listOf(rough("a", 10_000), rough("b", 30_000), rough("c", 50_000)), null, false, analytics = analytics) {
            window.addNotify()
            window.addNotify()                                                    // a second add is not a new open
            key("DELETE")
            key(AppShortcuts.UNDO.keyStroke)                                      // an undo does not count
            key("R")
            player.timeMs = 31_000
            key("I")
            key("N")
        }
        assertEquals(
            listOf(
                org.litvin.analytics.AnalyticsEvent.DetectReviewShown(true),
                org.litvin.analytics.AnalyticsEvent.DetectReviewAction(act.DELETED),
                org.litvin.analytics.AnalyticsEvent.DetectReviewAction(act.ACCEPT),
                org.litvin.analytics.AnalyticsEvent.DetectReviewAction(act.MOVED),
                org.litvin.analytics.AnalyticsEvent.DetectReviewAction(act.ADDED),
                org.litvin.analytics.AnalyticsEvent.DetectReviewShown(false),
            ),
            analytics.events.toList(),
        )
    }

    /**
     * The user (2026-12-27): "when I change the end time of a point, it's marked as reviewed. That should not happen." Only
     * an accept (R, Enter, the accept button) reviews a point: a new start, a new end, a drag on the bar and a winner do not.
     * The review host of the Points tab marks a winner as reviewed only when no review shows ([PointsScoring.onPointJudged]).
     */
    @Test
    fun `I, O, a drag on the bar and a winner keep an open point open, and R then reviews it`() {
        val points = listOf(rough("a", 10_000), rough("b", 30_000), rough("c", 50_000))
        withScoring(points) { scoring ->
            review(*points.toTypedArray(), setup = {
                this.scoring = scoring
                // as the Points tab: a winner from the user ends the review of a clip, but not while the review shows
                scoring.onPointJudged = { id -> markChecked(listOf(id)) }
            }) {
                player.timeMs = 12_000
                key("I")
                assertEquals(12_000, host.points().first().startMs)
                player.timeMs = 19_000
                key("O")
                assertEquals(19_000, host.points().first().endMs)
                assertEquals(listOf("a", "b", "c"), host.open())
                window.setSize(1300, 780)
                window.addNotify()
                window.validate()
                val bar = window.find("review-bounds-bar") as ReviewBoundsBar
                bar.dragForTest(bar.xForTest(19_000), bar.xForTest(21_000))
                assertTrue(host.points().first().endMs > 20_000, host.points().first().endMs.toString())
                click("points-player-1-point")                                     // a: Anna
                assertEquals(Outcome.P1, scoring.winnerOf("a"))
                assertEquals(listOf("a", "b", "c"), host.open())
                key("R")                                                           // only the accept reviews a
                assertEquals(listOf("b", "c"), host.open())
                assertEquals("b", window.selectedPointId)
                // an edit of a reviewed point keeps it reviewed
                window.selectPoint("a")
                player.timeMs = 11_000
                key("I")
                assertEquals(11_000, host.points().first().startMs)
                assertEquals(listOf("b", "c"), host.open())
            }
        }
    }

    /**
     * The user (2026-12-27): "overall let's make R always go to the next one". R, Enter and the accept button accept the
     * selected point when it is not reviewed, and then play the next point of the list, also a reviewed one. On a reviewed
     * point the button says "Next" and keeps its width.
     */
    @Test
    fun `R accepts an open point and plays the next point, also a reviewed one, and the button says Next there`() {
        fun reviewed(p: PointV1) = p.copy(auto = p.auto!!.copy(checked = true))
        review(rough("a", 10_000), reviewed(rough("b", 30_000)), rough("c", 50_000)) {
            val button = window.find("review-accept") as JButton
            assertEquals("a", window.selectedPointId)
            assertEquals("Accept, next", button.text)
            val width = button.preferredSize.width
            key("R")                                                               // accept a, and play b (reviewed)
            assertEquals(listOf("c"), host.open())
            assertEquals("b", window.selectedPointId)
            assertTrue(player.playing)
            assertEquals("Next", button.text)
            assertFalse(button.toolTipText.contains("Accept"), button.toolTipText)
            assertEquals(width, button.preferredSize.width)                       // the button keeps its size
            player.pause()
            key("ENTER")                                                           // b stays reviewed; play c
            assertEquals(listOf("c"), host.open())
            assertEquals("c", window.selectedPointId)
            assertTrue(player.playing)
            assertEquals("Accept, next", button.text)
            click("review-accept")                                                 // the last point: none is open
            assertEquals(emptyList(), host.open())
            assertEquals("c", window.selectedPointId)
            assertEquals("All points are reviewed.", text("review-message"))
        }
    }

    @Test
    fun `R on the last point goes to the first point that is not reviewed`() {
        fun reviewed(p: PointV1) = p.copy(auto = p.auto!!.copy(checked = true))
        review(reviewed(rough("a", 10_000)), rough("b", 30_000), reviewed(rough("c", 50_000)), rough("d", 70_000)) {
            window.selectPoint("d")
            key("R")                                                               // accept d, the last; b is open
            assertEquals(listOf("b"), host.open())
            assertEquals("b", window.selectedPointId)
            assertEquals(RoughReview.nextAfterAccept(host.points(), "d")?.id, "b")
            assertNull(RoughReview.nextAfterAccept(host.points().map(::reviewed), "d"))
        }
    }

    @Test
    fun `R goes over a possible point between two points to the next point`() {
        org.litvin.autodetect.GapItems.enabled = false                                       // as in the release
        val dir = Files.createTempDirectory("candidate-next").toFile()
        try {
            // a possible point at 110 s, between point a (40 s) and point b (140 s)
            val points = listOf(rough("a", 40_000), rough("b", 140_000))
            val rows = listOf(40.0, 140.0).map { org.litvin.autodetect.DetectedRally(start = it, end = it + 10) }
            val finds = listOf(org.litvin.autodetect.DeepFind(toss = 110.0, end = 115.0))
            val folder = File(dir, org.litvin.autodetect.DetectImport.FOLDER).apply { mkdirs() }
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "result-1.json"),
                org.litvin.autodetect.DetectResult(
                    settings = mapOf("level" to "basic", "mode" to "rough"), rallies = rows,
                    curve = org.litvin.autodetect.ResultCurve(1.0, listOf(org.litvin.autodetect.CurvePart(0, List<Double?>(170) { 0.0 }))),
                    deepSearch = org.litvin.autodetect.DeepSearchRecord(ran = true, engine = "fake", gaps = 1, finds = finds),
                ),
            )
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "import-1.json"),
                org.litvin.autodetect.ImportRecord(
                    "2026-12-27T10:00:00", "result-1.json", org.litvin.autodetect.DetectSettings(),
                    rows.indices.map { org.litvin.autodetect.ImportRow(it, pointId = points[it].id) },
                ),
            )
            review(points, dir, labelMode = false) {
                assertEquals(1, window.removedIds.size)
                window.selectPoint("a")
                key("R")
                assertEquals("b", window.selectedPointId)
                assertEquals(listOf("b"), host.open())
                assertEquals(1, window.removedIds.size)                                     // the possible point stays
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `an open point that a delete and an undo put back stays open, and R reviews it`() =
        review(rough("a", 10_000), rough("b", 30_000)) {
            key("DELETE")
            assertEquals(listOf("b"), host.open())
            key(AppShortcuts.UNDO.keyStroke)
            // the fake host keeps the order of insertion; the points of the review are in time order (host.points())
            assertEquals(listOf("a", "b"), host.open().sorted())
            assertEquals("a", window.selectedPointId)
            key("R")
            assertEquals(listOf("b"), host.open())
            assertEquals("b", window.selectedPointId)
        }

    @Test
    fun `with the gap items off, no long-gap row shows, also not the gap record of an old import`() {
        org.litvin.autodetect.GapItems.enabled = false
        val starts = listOf(10_000, 40_000, 70_000, 100_000, 130_000, 160_000, 190_000, 270_000, 300_000, 330_000)
        review(*starts.mapIndexed { i, s -> rough("p$i", s) }.toTypedArray()) {
            assertEquals(emptyList(), window.gapKeys)
        }
        val dir = Files.createTempDirectory("gap-items-off").toFile()
        try {
            val folder = File(dir, org.litvin.autodetect.DetectImport.FOLDER).apply { mkdirs() }
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "import-1.json"),
                org.litvin.autodetect.ImportRecord(
                    "2026-12-14T10:00:00", "result-1.json", org.litvin.autodetect.DetectSettings(), emptyList(),
                    gapRule = org.litvin.autodetect.GapItems.RULE,
                ),
            )
            org.litvin.autodetect.DetectDeclined.addAll(dir, listOf(org.litvin.autodetect.DeclinedPoint(
                pointId = "g1", pointStartMs = 40_000, pointEndMs = 100_000,
                reason = org.litvin.autodetect.DeclinedPoint.REASON_GAP, removedBy = org.litvin.autodetect.DeclinedPoint.REMOVED_BY_RULE,
            )))
            review(listOf(rough("a", 10_000), rough("b", 30_000), rough("c", 110_000)), dir, labelMode = false) {
                assertEquals(emptyList(), window.removedIds)
                assertEquals("To review: 3 of 3 points", text("review-count"))
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `a long gap has a gap row with Play, Add and Nothing missing`() {
        val starts = listOf(10_000, 40_000, 70_000, 100_000, 130_000, 160_000, 190_000, 270_000, 300_000, 330_000)
        review(*starts.mapIndexed { i, s -> rough("p$i", s) }.toTypedArray()) {
            assertEquals(listOf("p6|p7"), window.gapKeys)
            assertEquals(11, list.model.size)
            window.setSize(1300, 780)
            window.addNotify()
            window.validate()
            list.setSize(420, list.preferredSize.height)
            assertNotNull(window.gapButtonBounds(7, ReviewGapAction.PLAY))
            snapshot(window, "rough-review-gap")
            key("G")
            assertEquals(190_000L + 10_000, player.timeMs)                        // the gap plays from the end of p6
            assertTrue(player.playing)
            window.gapAction("p6|p7", ReviewGapAction.ADD)
            assertEquals(11, host.points().size)
            key(AppShortcuts.UNDO.keyStroke)
            window.gapAction("p6|p7", ReviewGapAction.CLOSE)
            assertEquals(emptyList(), window.gapKeys)
        }
    }

    @Test
    fun `the release review has no Fast review switch, and a point plays from its start (A197 item 14)`() =
        review(rough("a", 10_000), setup = { layers = setOf("FAST_REVIEW") }) {
            assertNull(window.find("review-fast"))
            key("SPACE")
            assertEquals(10_000L, player.timeMs)
            assertEquals(setOf("FAST_REVIEW"), host.layers)                       // the lab choice stays as it is
        }

    @Test
    fun `the controls of the Points tab are under the video, above the point bar, and set the winner by hand (A197 items 11, 17)`() =
        review(rough("a", 10_000), rough("b", 30_000), rough("c", 50_000), rough("d", 70_000)) {
            val markup = assertNotNull(window.find("review-markup"))
            assertEquals(java.awt.BorderLayout.NORTH, (markup.parent.layout as java.awt.BorderLayout).getConstraints(markup))
            assertNotNull(window.find("points-serve"))
            assertNotNull(window.find("points-override-score"))
            val p1 = window.find("points-player-1-point") as JButton
            val none = window.find("points-no-point") as JButton
            val p2 = window.find("points-player-2-point") as JButton
            assertEquals(listOf("Anna", "Bea"), listOf(p1.text, p2.text))
            assertFalse(p1.isSelected || p2.isSelected)                             // a Rough run gives no winner
            click("points-player-1-point")                                          // a: Anna
            assertEquals(Outcome.P1, host.winners["a"])
            assertTrue(p1.isSelected)
            key("R")                                                                // accept a with a winner, and go to b
            key("E")                                                                // b: Bea, by its key
            assertEquals(Outcome.P2, host.winners["b"])
            key("S")                                                                // b: the other player serves
            assertEquals(listOf("b"), host.serverSwitches)
            key("R")                                                                // accept b, and go to c
            key("W")                                                                // c: "No winner", as W in the Points tab
            assertEquals(Outcome.NONE, host.winners["c"])
            assertTrue(none.isSelected)
            key("R")                                                                // accept c, and go to d
            key("R")                                                                // accept d with no winner
            assertNull(host.winners["d"])
            assertEquals(emptyList(), host.open())
        }

    @Test
    fun `the review shows the scoreboard of the Points tab, and a winner set here changes the score at once (A197 item 12)`() {
        val dir = Files.createTempDirectory("a197-board").toFile()
        try {
            ScoreIO.writeForProjectDir(dir.path, ScoreV1(scoreSettingsReviewed = true))
            val points = listOf(rough("a", 10_000), rough("b", 30_000), rough("c", 50_000), rough("d", 70_000))
            lateinit var scoring: PointsScoring
            SwingUtilities.invokeAndWait {
                scoring = PointsScoring(
                    onStep = {}, onToggleFavorite = {}, onScoreChanged = {}, onError = {}, onOverlayChanged = {},
                    onScoreRequest = {}, loadFrame = {}, scoreSettingsEditor = ScoreSettingsEditor { _, current -> current },
                )
                scoring.load(dir.path)
                scoring.setPoints(points)
            }
            review(*points.toTypedArray(), setup = { this.scoring = scoring }) {
                player.board = { t -> host.scoreboardAt(t) }
                fun boardAt(ms: Long): String {
                    window.onTime(ms)
                    val overlay = assertNotNull(player.overlay, "no scoreboard at $ms")
                    return overlay.assEvents(Rectangle2D.Double(0.0, 0.0, 1920.0, 1080.0)).joinToString("\n")
                }
                val atB = boardAt(31_000)
                assertEquals(atB, boardAt(51_000))                                   // no winners: the score stays
                click("points-player-1-point")                                       // a (selected): Anna
                val atBAfter = boardAt(31_000)
                assertTrue(atB != atBAfter, "the board at b must show the point of a")
                assertEquals(atBAfter, boardAt(51_000))                              // b has no winner: no change
                key("R")                                                             // accept a, go to b
                key("R")                                                             // accept b with no winner, go to c
                key("E")                                                             // c: Bea
                assertTrue(atBAfter != boardAt(71_000))
                key("R")                                                             // accept c, go to d
                player.seek(71_000)
                window.onTime(71_000)
                snapshot(window, "a197-rough-review-winner", height = 784, width = 1320)   // 86 % of 1536x912
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `the game rows and the server rings come from the project score and change at once (A197 item 19)`() {
        val dir = Files.createTempDirectory("a197-games").toFile()
        try {
            ScoreIO.writeForProjectDir(dir.path, ScoreV1(scoreSettingsReviewed = true))
            val points = ('a'..'f').mapIndexed { i, c -> rough(c.toString(), 10_000 + i * 20_000) }
            lateinit var scoring: PointsScoring
            SwingUtilities.invokeAndWait {
                scoring = PointsScoring(
                    onStep = {}, onToggleFavorite = {}, onScoreChanged = {}, onError = {}, onOverlayChanged = {},
                    onScoreRequest = {}, loadFrame = {}, scoreSettingsEditor = ScoreSettingsEditor { _, current -> current },
                )
                scoring.load(dir.path)
                scoring.setPoints(points)
            }
            review(*points.toTypedArray(), setup = { this.scoring = scoring }) {
                assertEquals(emptyList(), window.gameRowTexts)                     // no winners: no game row
                assertTrue(window.rowServers.isEmpty())                             // no server mark: no ring
                listOf("Q", "R", "Q", "R", "Q", "R", "R").forEach(::key)            // a, b, c: Anna; d: no winner
                assertEquals(emptyList(), window.gameRowTexts)                      // 40-0: the game is not over
                key("Q")                                                            // e: Anna wins the game at once
                assertEquals(listOf("Game · Anna 1–0"), window.gameRowTexts)
                // The lab review gives the same rows for the same score when each point has a winner
                list.selectedIndex = 3                                              // d
                key("E")                                                            // d: Bea (40-15 after d)
                assertEquals(listOf("Game · Anna 1–0"), window.gameRowTexts)        // Anna still wins the game at e
                list.selectedIndex = (0 until list.model.size).last()               // f
                key("Q")                                                            // f: 15-0 in game 2, no new row
                val ids = points.map { it.id }
                val lab = ReviewGameMarks.shown(ids, ids.map { true }, scoring.gameMarks()).values.map { mark ->
                    tr("review.gameEnd", "name" to host.players.name(mark.winner), "won" to mark.won, "lost" to mark.lost)
                }
                assertEquals(listOf("Game · Anna 1–0"), lab)
                assertEquals(lab, window.gameRowTexts)
                // S: the other player serves f; the rings follow the servers of the score at once
                key("S")
                assertEquals(ids.map { scoring.serverOf(it) }, ids.map { id -> host.serverOf(id) })
                assertEquals(ids.mapNotNull { scoring.serverOf(it) }, window.rowServers)
                assertTrue(window.rowServers.isNotEmpty())
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `the game check warns when a game of the project score has a wrong point count, and not for a correct game (A197 item 20)`() {
        val points = ('a'..'f').mapIndexed { i, c -> rough(c.toString(), 10_000 + i * 20_000) }
        // A missed point: game 1 had 4 points, but the list has only a, b and c. The user sees Bea serve at d and sets it
        // (S): the score still counts d in game 1, so the server changes inside game 1.
        withScoring(points) { scoring ->
            review(*points.toTypedArray(), setup = { this.scoring = scoring }) {
                listOf("S", "Q", "R", "Q", "R", "Q", "R").forEach(::key)            // a: Anna serves; a, b, c: Anna
                assertEquals(emptyList(), window.gameWarningIds)
                assertFalse(shown("review-game-warning-card"))
                key("S")                                                            // d: Bea serves
                assertEquals(listOf("d"), window.gameWarningIds)
                assertTrue(shown("review-game-warning-card"))
                val text = (window.find("review-game-warning") as JLabel).text
                // The user (2026-12-17): no "Point 4, game 1" in front; the selected point is that point
                assertTrue(!text.contains("Point 4") && text.contains("Anna → Bea"), text)
                key("S")                                                            // the mark goes away: no warning
                assertEquals(emptyList(), window.gameWarningIds)
            }
        }
        // A correct game: 4 points of Anna, then Bea serves game 2 as the score gives
        withScoring(points) { scoring ->
            review(*points.toTypedArray(), setup = { this.scoring = scoring }) {
                listOf("S", "Q", "R", "Q", "R", "Q", "R", "Q", "R", "E", "R").forEach(::key)
                assertEquals(listOf("Game · Anna 1–0"), window.gameRowTexts)
                assertEquals(listOf(1, 1, 1, 1, 2, 2), window.rowServers)
                assertEquals(emptyList(), window.gameWarningIds)
                assertFalse(shown("review-game-warning-card"))
            }
        }
    }

    @Test
    fun `the serve side comes from the project score and stops after a point with no winner (A197 item 23)`() {
        val points = ('a'..'f').mapIndexed { i, c -> rough(c.toString(), 10_000 + i * 20_000) }
        val deuce = ServeSide.DEUCE
        val ad = ServeSide.AD
        // A game with known winners: right, left, right, left... (deuce, ad), from the count of points in the game
        withScoring(points) { scoring ->
            review(*points.toTypedArray(), setup = { this.scoring = scoring }) {
                listOf("Q", "R", "Q", "R", "Q", "R", "E", "R").forEach(::key)            // a, b, c: Anna; d: Bea
                assertEquals(listOf(deuce, ad, deuce, ad, deuce, null), window.rowSides)  // f: e has no winner
                list.selectedIndex = 1                                                // b
                assertEquals(listOf("Point 2 of 6", "Ad side"), window.chipTextsForTest)
                key("W")                                                              // b: no point; the score stays
                assertEquals(listOf(deuce, ad, ad, deuce, ad, null), window.rowSides)
            }
        }
        // A gap in the winners: no side after it in the same game
        withScoring(points) { scoring ->
            review(*points.toTypedArray(), setup = { this.scoring = scoring }) {
                listOf("Q", "R", "R", "Q").forEach(::key)                             // a: Anna; b: no winner; c: Anna
                assertEquals(listOf(deuce, ad, null, null, null, null), window.rowSides)
                list.selectedIndex = 2                                                // c
                assertEquals(listOf("Point 3 of 6"), window.chipTextsForTest)
            }
        }
    }

    @Test
    fun `a point row shows the winner only as the color bar, and the hover tip says it in words`() {
        val points = ('a'..'d').mapIndexed { i, c -> rough(c.toString(), 10_000 + i * 20_000) }
        withScoring(points) { scoring ->
            review(*points.toTypedArray(), setup = { this.scoring = scoring }) {
                listOf("Q", "R", "E", "R").forEach(::key)                            // a: Anna; b: Bea
                list.selectedIndex = 2
                key("W")                                                              // c: no winner (W)
                assertEquals(
                    listOf(
                        tr("points.outcome.won.tooltip", "name" to "Anna"), tr("points.outcome.won.tooltip", "name" to "Bea"),
                        tr("points.outcome.noWinner"), tr("review.games.noWinnerTip"),
                    ),
                    window.rowWinnerTips,                                             // d: no winner set: the no-winner sign says it
                )
                list.selectedIndex = 3
                snapshot(window, "a197-review-winner-bar", height = 784, width = 1320)
            }
        }
    }

    /** A project with [points] and the scoring of the Points tab, for the score parts of the review. */
    private fun withScoring(points: List<PointV1>, block: (PointsScoring) -> Unit) = withScoringDir(points) { scoring, _ -> block(scoring) }

    /** [withScoring] with the score [score] at the start; [block] also gets the folder of the score. */
    private fun withScoringDir(points: List<PointV1>, score: ScoreV1 = ScoreV1(scoreSettingsReviewed = true), block: (PointsScoring, File) -> Unit) {
        val dir = Files.createTempDirectory("a197-check").toFile()
        try {
            ScoreIO.writeForProjectDir(dir.path, score)
            lateinit var scoring: PointsScoring
            SwingUtilities.invokeAndWait {
                scoring = PointsScoring(
                    onStep = {}, onToggleFavorite = {}, onScoreChanged = {}, onError = {}, onOverlayChanged = {},
                    onScoreRequest = {}, loadFrame = {}, scoreSettingsEditor = ScoreSettingsEditor { _, current -> current },
                )
                scoring.load(dir.path)
                scoring.setPoints(points)
            }
            block(scoring, dir)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `with no open project, the review shows no controls of the Points tab and binds no keys (A197)`() =
        review(rough("a", 10_000), setup = { keepsWinners = false }) {
            assertNull(window.find("review-markup"))
            assertNull(window.actionMap.get("review.Q"))
            assertNull(window.actionMap.get("review.S"))
            window.acceptAll()
            assertEquals(emptyList(), host.open())
        }

    private fun snapshot(window: RoughReview, name: String, height: Int = 780, width: Int = 1300) {
        val folder = System.getProperty("detect.snapshot") ?: System.getenv("DETECT_SNAPSHOT") ?: return
        window.setSize(width, height)
        window.addNotify()
        window.validate()
        val pane = window
        // -Ddetect.snapshot.scale=1.25 paints the window as a display at 125 % shows it
        val scale = System.getProperty("detect.snapshot.scale")?.toDoubleOrNull() ?: 1.0
        val image = BufferedImage((pane.width * scale).toInt().coerceAtLeast(1), (pane.height * scale).toInt().coerceAtLeast(1), BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.scale(scale, scale)
        pane.printAll(g)
        g.dispose()
        ImageIO.write(image, "png", File(folder, "$name.png"))
    }

    @Test
    fun `a finished review sends its accuracy once for each run, and Accept all with no look does not finish it`() {
        val dir = Files.createTempDirectory("review-stats").toFile()
        try {
            var points = ('a'..'d').mapIndexed { i, c -> rough(c.toString(), 10_000 + i * 20_000) }
            fun writeImport(name: String) = org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(File(dir, "autodetect").apply { mkdirs() }, "import-$name.json"),
                org.litvin.autodetect.ImportRecord(
                    name, "result-$name.json", org.litvin.autodetect.DetectSettings(),
                    points.mapIndexed { i, p -> org.litvin.autodetect.ImportRow(i, pointId = p.id) }, existingPointIds = emptyList(),
                ),
            )
            writeImport("20261215-100000")
            val analytics = org.litvin.analytics.RecordingAnalytics()
            fun open(block: Opened.() -> Unit) = review(points, dir, false, analytics = analytics) { block(); points = host.points() }
            fun dones() = analytics.events.filterIsInstance<org.litvin.analytics.AnalyticsEvent.DetectReviewDone>()
            fun lefts() = analytics.events.filterIsInstance<org.litvin.analytics.AnalyticsEvent.DetectReviewLeft>().map { it.lookedPercent }
            // "Accept all" at once: all points are checked, but the user looked at none of them
            open { window.acceptAll() }
            assertEquals(emptyList(), dones())
            // Detection steps: a close that does not finish the review tells the share looked at (0 of 4)
            assertEquals(listOf<Double?>(0.0), lefts())
            assertEquals(false, org.litvin.autodetect.ReviewStatsRecord.read(dir)?.sent)
            // A second open: the user looks at 2 of the 4 points (half) and closes: the review is finished
            open {
                list.selectedIndex = 1
                list.selectedIndex = 2
            }
            val done = org.litvin.analytics.AnalyticsEvent.DetectReviewDone(
                org.litvin.analytics.AnalyticsEvent.Sport.TENNIS, doubles = false,
                keptPercent = 100.0, servePercent = null, backPercent = 0.0, addedPercent = 0.0, boundsPercent = 0.0,
                activeSeconds = 0,
            )
            assertEquals(listOf(done), dones())
            // An open after the send sends nothing more for the run, also no leave
            open { list.selectedIndex = 3 }
            assertEquals(1, dones().size)
            assertEquals(listOf<Double?>(0.0), lefts())
            // A new run: points open again; "Continue later" with an open point does not finish it
            points = points.map { it.copy(auto = it.auto?.copy(checked = false)) }
            writeImport("20261215-110000")
            open {
                list.selectedIndex = 1
                list.selectedIndex = 2
                list.selectedIndex = 3
            }
            assertEquals(1, dones().size)
            assertEquals(listOf<Double?>(0.0, 75.0), lefts())
            assertEquals("import-20261215-110000.json", org.litvin.autodetect.ReviewStatsRecord.read(dir)?.importFile)
            // The user deletes a point and moves the end of one by 2 s, then accepts all: the looks of before add up
            points = points.filter { it.id != "d" }.map { if (it.id == "c") it.copy(endMs = it.endMs + 2_000) else it }
            open { window.acceptAll() }
            assertEquals(
                done.copy(keptPercent = 75.0, boundsPercent = 100.0 / 3),
                dones().last(),
            )
            assertEquals(2, dones().size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `B-87 - the close of a poor review asks for the window once, and never for a run of an older version`() {
        val dir = Files.createTempDirectory("poor-review").toFile()
        val before = PoorDetectionAsk.open
        val asked = ArrayList<PoorDetection.Facts>()
        try {
            PoorDetectionAsk.open = { asked += it; true }
            // 32 detected points (the review needs 30 items or more)
            var points = (0 until 32).map { i -> rough("p$i", 10_000 + i * 20_000) }
            val name = "import-20261223-100000.json"
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(File(dir, "autodetect").apply { mkdirs() }, name),
                org.litvin.autodetect.ImportRecord(
                    "20261223-100000", "result-1.json", org.litvin.autodetect.DetectSettings(),
                    points.mapIndexed { i, p -> org.litvin.autodetect.ImportRow(i, pointId = p.id) }, existingPointIds = emptyList(),
                ),
            )
            fun open(block: Opened.() -> Unit) = review(points, dir, false) { block(); points = host.points() }
            // The user deletes 9 of 32 points (9 of 23 final: 0.39) and looks at 16 points
            points = points.drop(9)
            // A run with no record (an older version): a finished poor review asks nothing
            open {
                points.take(16).forEach { window.selectPoint(it.id) }
                window.acceptAll()
            }
            assertEquals(emptyList(), asked)
            // The same run with the record of the first moment: the next close of the finished review asks once
            org.litvin.autodetect.ReviewStatsRecord.write(dir, org.litvin.autodetect.ReviewStatsRecord.read(dir)!!.copy(sent = false))
            PoorDetectionRecord.write(dir, PoorDetectionRecord(importFile = name, rangeSeconds = 600))
            open { window.selectPoint(points[20].id) }
            assertEquals(listOf(PoorDetection.Facts(PoorDetection.Moment.REVIEWED, 23, 600, detected = 32, declined = 9, kept = 23)), asked)
            assertTrue(PoorDetectionAsk.asked(dir, name))
            open { window.selectPoint(points[0].id) }
            assertEquals(1, asked.size)
        } finally {
            PoorDetectionAsk.open = before
            dir.deleteRecursively()
        }
    }

    @Test
    fun `with label mode off the review has no label parts and writes no gaps file`() {
        val dir = Files.createTempDirectory("label-off").toFile()
        try {
            review(listOf(rough("a", 10_000), rough("b", 30_000), rough("c", 120_000)), dir, labelMode = false) {
                assertNull(window.find("review-label-status"))
                assertNull(window.actionMap.get("review.shift DELETE"))
                assertNull(window.labelStatusText)
                assertEquals(emptyList(), window.labelKeys)
                assertEquals(trUndo("detect.review.deleteTip", "key" to AppShortcuts.DELETE.display), (window.find("review-delete") as JButton).toolTipText)
                key("DELETE")
                assertEquals(listOf("a"), host.declined)
                assertEquals(emptyMap(), host.reasons)                            // the normal delete has no reason
            }
            assertFalse(org.litvin.autodetect.LabelRecord.file(dir).exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `label mode shows the gap, start, end and weak rows, keeps their states in gaps json, and marks the review complete`() {
        val dir = Files.createTempDirectory("label-on").toFile()
        try {
            // The run of the project: a curve with one weak place at 100-102 s (the maybe row).
            val folder = File(dir, org.litvin.autodetect.DetectImport.FOLDER).apply { mkdirs() }
            val prob = MutableList<Double?>(600) { 0.0 }.apply { this[100] = 0.2; this[101] = 0.12 }
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "result-1.json"),
                org.litvin.autodetect.DetectResult(curve = org.litvin.autodetect.ResultCurve(1.0, listOf(org.litvin.autodetect.CurvePart(0L, prob)))),
            )
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "import-1.json"),
                org.litvin.autodetect.ImportRecord("2026-12-13T10:00:00", "result-1.json", org.litvin.autodetect.DetectSettings(), emptyList()),
            )
            val points = listOf(rough("a", 10_000), rough("b", 30_000), rough("c", 50_000), rough("d", 200_000))
            var left = emptyList<PointV1>()
            review(points, dir, labelMode = true) {
                assertEquals(listOf("start:|a", "long:c|d", "weak:100", "end:d|"), window.labelKeys)
                assertEquals("Label mode: 8 open", window.labelStatusText)
                assertTrue(shown("review-label-status"))
                // The delete key of the platform (macOS: Backspace)
                assertTrue((window.find("review-delete") as JButton).toolTipText.contains("Shift+${AppShortcuts.DELETE.display}"))
                window.labelAction("long:c|d", ReviewGapAction.CLOSE)
                assertEquals(listOf("start:|a", "weak:100", "end:d|"), window.labelKeys)
                window.labelAction("weak:100", ReviewGapAction.ADD)                // a point at the weak place
                assertEquals(100_000 to 102_000, host.points().first { it.id == "new0" }.let { it.startMs to it.endMs })
                fun state(key: String) = org.litvin.autodetect.LabelRecord.read(dir)!!.items.first { it.key == key }
                assertEquals("added" to listOf("new0"), state("weak:100").let { it.state to it.pointIds })
                assertEquals("closed", state("long:c|d").state)
                key(AppShortcuts.UNDO.keyStroke)                                                     // the add goes, and the row is open again
                assertEquals("open" to emptyList(), state("weak:100").let { it.state to it.pointIds })
                assertTrue("weak:100" in window.labelKeys)
                window.labelAction("weak:100", ReviewGapAction.ADD)
                assertFalse("weak:100" in window.labelKeys)                       // the new point touches it
                list.selectedIndex = (0 until list.model.size).first { list.model.getElementAt(it).toString().contains("id=a") }
                key("shift DELETE")                                               // a: a fault serve
                assertEquals(mapOf("a" to "fault"), host.reasons)
                assertEquals("Point 1 is deleted as a fault serve. ${AppShortcuts.UNDO.display} puts it back.", text("review-message"))
                key("DELETE")                                                     // b (selected next): another reason
                assertEquals(mapOf("a" to "fault", "b" to "other"), host.reasons)
                window.labelKeys.forEach { window.labelAction(it, ReviewGapAction.CLOSE) }
                assertEquals(emptyList(), window.labelKeys)
                assertEquals("Label mode: 2 open", window.labelStatusText)          // c and d are not checked yet
                window.acceptAll()
                left = host.points()
            }
            val file = org.litvin.autodetect.LabelRecord.read(dir)!!
            assertTrue(file.complete)
            assertNotNull(file.completed)
            assertNotNull(file.firstOpened)
            assertEquals("added", file.items.first { it.key == "weak:100" }.state)
            review(left, dir, labelMode = true) {                                  // the states come back at the next open
                assertEquals(emptyList(), window.labelKeys)
                assertEquals("Label mode: complete · 0 min", window.labelStatusText)
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `label mode uses only the match range, and a row with no point before it shows no point (F4, F5)`() {
        val dir = Files.createTempDirectory("label-range").toFile()
        try {
            val folder = File(dir, org.litvin.autodetect.DetectImport.FOLDER).apply { mkdirs() }
            // Weak places at 5-7 s (before the range) and at 22-24 s (inside the range, before the first point)
            val prob = MutableList<Double?>(600) { 0.0 }.apply { this[5] = 0.2; this[6] = 0.2; this[22] = 0.2; this[23] = 0.2 }
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "result-1.json"),
                org.litvin.autodetect.DetectResult(curve = org.litvin.autodetect.ResultCurve(1.0, listOf(org.litvin.autodetect.CurvePart(0L, prob)))),
            )
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "import-1.json"),
                org.litvin.autodetect.ImportRecord("2026-12-13T10:00:00", "result-1.json", org.litvin.autodetect.DetectSettings(), emptyList()),
            )
            val points = listOf(rough("a", 30_000), rough("b", 50_000))
            review(points, dir, labelMode = true, setup = { range = 20_000L..80_000L }) {
                // The start row starts at the range start, the end row ends at the range end; no row before 20 s
                assertEquals(listOf("start:|a", "weak:22", "end:b|"), window.labelKeys)
                assertEquals(listOf(20_000L, 22_000L, 60_000L), window.labelItems.map { it.startMs })
                assertEquals(80_000L, window.labelItems.last().endMs)
                assertEquals("Label mode: 5 open", window.labelStatusText)
                list.selectedIndex = (0 until list.model.size).first { list.model.getElementAt(it).toString().contains("id=b") }
                assertEquals(listOf("Point 2 of 2"), window.chipTextsForTest.take(1))
                // The weak row at 22 s has no point before it: the side shows no point, not point 2
                list.selectedIndex = (0 until list.model.size).first { list.model.getElementAt(it).toString().contains("key=weak:22") }
                assertEquals(emptyList(), window.chipTextsForTest)
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `a row that the fault rule removed shows in the list, comes back with Add, goes again with Ctrl+Z, and closes with Nothing missing`() {
        val dir = Files.createTempDirectory("removed-rows").toFile()
        try {
            // The run: a has the serve side "ad"; the row 22-27 s was removed by the same-side fault rule
            val folder = File(dir, org.litvin.autodetect.DetectImport.FOLDER).apply { mkdirs() }
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "result-1.json"),
                org.litvin.autodetect.DetectResult(
                    settings = mapOf("level" to "basic", "mode" to "rough"),
                    rallies = listOf(
                        org.litvin.autodetect.DetectedRally(start = 10.0, end = 20.0, serverNear = true, serveSide = "ad", serveSure = true),
                        org.litvin.autodetect.DetectedRally(start = 30.0, end = 40.0),
                    ),
                ),
            )
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "import-1.json"),
                org.litvin.autodetect.ImportRecord(
                    "2026-12-13T10:00:00", "result-1.json", org.litvin.autodetect.DetectSettings(),
                    listOf(org.litvin.autodetect.ImportRow(0, pointId = "a"), org.litvin.autodetect.ImportRow(1, pointId = "b")),
                ),
            )
            val removed = org.litvin.autodetect.DeclinedPoint(
                pointId = "r1", pointStartMs = 22_000, pointEndMs = 27_000, kind = "RALLY", rallyStart = 22.0, rallyEnd = 27.0,
                reason = "fault", removedBy = org.litvin.autodetect.DeclinedPoint.REMOVED_BY_RULE,
            )
            org.litvin.autodetect.DetectDeclined.addAll(dir, listOf(removed))
            fun record() = org.litvin.autodetect.DetectDeclined.read(dir).firstOrNull { it.pointId == "r1" }
            review(listOf(rough("a", 10_000), rough("b", 30_000)), dir, labelMode = false) {
                assertEquals(listOf("r1"), window.removedIds)
                assertTrue(list.model.getElementAt(1).toString().startsWith("RemovedItem"))      // between a and b
                assertEquals(listOf(null, null), window.rowSides)                            // the side text is of the score only
                list.selectedIndex = 1                                                       // option B: the row names itself
                assertEquals(listOf("Removed point · 5.0\u00A0s"), window.chipTextsForTest)
                // Option B: the row has its own actions; the point actions hide, and R runs "Add a point here"
                listOf("review-accept", "review-previous", "review-delete", "review-add").forEach { assertFalse(shown(it), it) }
                key("R")
                assertEquals(listOf("a", "r1", "b"), host.points().map { it.id })
                assertEquals(true, host.points().first { it.id == "r1" }.auto?.checked)
                assertNull(record())
                assertEquals(emptyList(), window.removedIds)
                assertEquals(trUndo("detect.review.removed.back"), text("review-message"))
                key(AppShortcuts.UNDO.keyStroke)                                                             // the point goes; the row is open again
                assertEquals(listOf("a", "b"), host.points().map { it.id })
                assertEquals(emptyList(), host.declined)                                  // not a delete of the user
                assertEquals(true, record()?.openRemoved)
                assertEquals(listOf("r1"), window.removedIds)
                list.selectedIndex = (0 until list.model.size).first { list.model.getElementAt(it).toString().startsWith("RemovedItem") }
                key("N")                                                                  // N does nothing on a row to check
                assertEquals(listOf("a", "b"), host.points().map { it.id })
                key("DELETE")                                                             // the removal is right: the row closes
                assertEquals(emptyList(), window.removedIds)
                assertEquals(true, record()?.kept)
                assertTrue(shown("review-accept"))                                        // a point is selected again
            }
            review(listOf(rough("a", 10_000), rough("b", 30_000)), dir, labelMode = false) {
                assertEquals(emptyList(), window.removedIds)                              // the kept row stays closed
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `a gap item of the run shows as a row, R adds a point there, Delete closes it, Ctrl+Z undoes both, and Accept all leaves it open`() {
        val dir = Files.createTempDirectory("gap-items").toFile()
        try {
            // The import made the gap items of the run: the review computes no gap rows from the points of now
            val folder = File(dir, org.litvin.autodetect.DetectImport.FOLDER).apply { mkdirs() }
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "import-1.json"),
                org.litvin.autodetect.ImportRecord(
                    "2026-12-14T10:00:00", "result-1.json", org.litvin.autodetect.DetectSettings(), emptyList(),
                    gapRule = org.litvin.autodetect.GapItems.RULE,
                ),
            )
            val item = org.litvin.autodetect.DeclinedPoint(
                pointId = "g1", pointStartMs = 40_000, pointEndMs = 100_000,
                reason = org.litvin.autodetect.DeclinedPoint.REASON_GAP, removedBy = org.litvin.autodetect.DeclinedPoint.REMOVED_BY_RULE,
            )
            org.litvin.autodetect.DetectDeclined.addAll(dir, listOf(item))
            fun record() = org.litvin.autodetect.DetectDeclined.read(dir).first { it.pointId == "g1" }
            val points = listOf(rough("a", 10_000), rough("b", 30_000), rough("c", 110_000))
            fun ids(host: Host) = host.points().sortedBy { it.startMs }.map { it.id }
            review(points, dir, labelMode = false) {
                assertEquals(listOf("g1"), window.removedIds)
                assertTrue((0 until list.model.size).none { list.model.getElementAt(it).toString().startsWith("GapItem") })
                assertEquals("To review: 3 of 3 points", text("review-count"))
                assertEquals("1 long gap to check", text("review-chip-gap"))            // option B: the line of the rows to check
                val index = (0 until list.model.size).first { list.model.getElementAt(it).toString().startsWith("RemovedItem") }
                val close = assertNotNull(window.gapButtonBounds(index, ReviewGapAction.CLOSE))
                val tip = java.awt.event.MouseEvent(list, java.awt.event.MouseEvent.MOUSE_MOVED, 0, 0, close.x + 2, close.y + 2, 0, false)
                assertEquals(trUndo("detect.review.gapItem.closeTip", "key" to AppShortcuts.DELETE.display), list.getToolTipText(tip))
                key("G")                                                                  // G goes to the gap item
                assertTrue(window.chipTextsForTest.single().startsWith(tr("detect.review.tag.gap")), window.chipTextsForTest.toString())
                key("R")                                                                  // R adds a point in the gap
                assertEquals(listOf("a", "b", "new0", "c"), ids(host))
                assertEquals(45_000 to 95_000, host.points().first { it.id == "new0" }.let { it.startMs to it.endMs })
                assertEquals(true to "new0", record().kept to record().addedId)
                assertEquals(emptyList(), window.removedIds)
                assertEquals(trUndo("detect.review.added"), text("review-message"))
                key(AppShortcuts.UNDO.keyStroke)                                                             // the point goes; the item is open again
                assertEquals(listOf("a", "b", "c"), ids(host))
                assertEquals(true, record().openRemoved)
                assertNull(record().addedId)
                key("G")
                key("DELETE")                                                             // Delete closes the item; no point goes
                assertEquals(listOf("a", "b", "c"), ids(host))
                assertEquals(emptyList(), host.declined)
                assertEquals(true, record().kept)
                assertEquals(tr("detect.review.gapClosed"), text("review-message"))
                assertEquals("To review: 3 of 3 points", text("review-count"))
                assertFalse(shown("review-chips"))
                key(AppShortcuts.UNDO.keyStroke)                                                             // the item is open again
                assertEquals(listOf("g1"), window.removedIds)
                assertEquals(tr("detect.review.gapItem.reopened"), text("review-message"))
                window.acceptAll()                                                // the points only
                assertEquals(emptyList(), host.open())
                assertEquals(true, record().openRemoved)
            }
            val checked = points.map { it.copy(auto = it.auto?.copy(checked = true)) }
            review(checked, dir, labelMode = false) {
                assertEquals(listOf("g1"), window.removedIds)                             // still open in the next review
                assertEquals("All 3 points are reviewed", text("review-count"))
                assertEquals("1 long gap to check", text("review-chip-gap"))
            }
            review(points, dir, labelMode = true) {
                assertEquals(emptyList(), window.removedIds)                              // label mode has its own gap rows
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    /**
     * The user (2026-12-28): "when I click 'not a point' on a point suggestion on detection review, the block disappears
     * and the point that turns out to be under the mouse after that is also clicked and selected." The events come as the
     * system sends them: the press runs the button and the list changes, then a drag of 1 px, the release, the click, and
     * the second click of a double click. None of them selects the row that is now under the pointer.
     */
    @Test
    fun `a click on a card button does one thing, also with a small drag and a double click`() {
        val dir = Files.createTempDirectory("card-click").toFile()
        try {
            val folder = File(dir, org.litvin.autodetect.DetectImport.FOLDER).apply { mkdirs() }
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "import-1.json"),
                org.litvin.autodetect.ImportRecord(
                    "2026-12-14T10:00:00", "result-1.json", org.litvin.autodetect.DetectSettings(), emptyList(),
                    gapRule = org.litvin.autodetect.GapItems.RULE,
                ),
            )
            org.litvin.autodetect.DetectDeclined.addAll(
                dir,
                listOf(
                    org.litvin.autodetect.DeclinedPoint(
                        pointId = "g1", pointStartMs = 40_000, pointEndMs = 100_000,
                        reason = org.litvin.autodetect.DeclinedPoint.REASON_GAP, removedBy = org.litvin.autodetect.DeclinedPoint.REMOVED_BY_RULE,
                    ),
                ),
            )
            val points = listOf(rough("a", 10_000), rough("b", 30_000), rough("c", 110_000))
            review(points, dir, labelMode = false) {
                list.setSize(RoughReview.SIDE_MIN_WIDTH, 8 * RoughReview.ROW_HEIGHT)
                val index = (0 until list.model.size).first { list.model.getElementAt(it).toString().startsWith("RemovedItem") }
                val close = assertNotNull(window.gapButtonBounds(index, ReviewGapAction.CLOSE))
                val x = close.x + close.width / 2
                val y = close.y + close.height / 2
                fun mouse(id: Int, dx: Int = 0, clicks: Int = 1) {
                    val down = if (id == java.awt.event.MouseEvent.MOUSE_PRESSED || id == java.awt.event.MouseEvent.MOUSE_DRAGGED) {
                        java.awt.event.InputEvent.BUTTON1_DOWN_MASK
                    } else {
                        0
                    }
                    list.dispatchEvent(java.awt.event.MouseEvent(list, id, 0L, down, x + dx, y, clicks, false, java.awt.event.MouseEvent.BUTTON1))
                }
                val pressed = java.awt.event.MouseEvent.MOUSE_PRESSED
                val dragged = java.awt.event.MouseEvent.MOUSE_DRAGGED
                val released = java.awt.event.MouseEvent.MOUSE_RELEASED
                val clicked = java.awt.event.MouseEvent.MOUSE_CLICKED

                mouse(pressed)                                                            // "Nothing missing": the card goes
                assertEquals(emptyList(), window.removedIds)
                val rowNow = list.model.getElementAt(list.locationToIndex(java.awt.Point(x, y))).toString()
                assertTrue(rowNow.startsWith("PointItem") && rowNow.contains("id=c,"), "the point c is under the pointer now: $rowNow")
                val selected = window.selectedPointId
                val time = player.timeMs
                mouse(dragged, dx = 1)
                mouse(released, dx = 1)
                mouse(clicked, dx = 1)
                mouse(pressed, clicks = 2)                                                // the second click of a double click
                mouse(dragged, dx = 1, clicks = 2)
                mouse(released, clicks = 2)
                mouse(clicked, clicks = 2)
                assertEquals(selected, window.selectedPointId)
                assertEquals(time, player.timeMs)                                         // the video does not jump
                assertEquals(listOf("a", "b", "c"), host.points().map { it.id })

                val text = RoughReview.START_X - x                                       // on the text of the row, not on its star
                mouse(pressed, dx = text)                                                 // a new click selects as before
                mouse(released, dx = text)
                mouse(clicked, dx = text)
                assertEquals("c", window.selectedPointId)
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `in an Advanced list with games, R on a point with a serve warning answers it, and a new warning after the accept shows`() {
        // The manager (2026-12-30): R on a point that shows the warning is the answer "it is right" (as Dismiss)
        val dir = Files.createTempDirectory("serve-accept").toFile()
        try {
            val points = ('a'..'d').mapIndexed { i, c -> rough(c.toString(), 10_000 + i * 20_000) }
            // b: the run sees deuce, the score expects ad after a point of Anna
            val seen = listOf(
                org.litvin.autodetect.DetectedRally(serverNear = true, serveSide = "deuce", serveSure = true),
                org.litvin.autodetect.DetectedRally(serverNear = true, serveSide = "deuce", serveSure = true),
                org.litvin.autodetect.DetectedRally(serverNear = true, serveSide = "ad", serveSure = true),
                org.litvin.autodetect.DetectedRally(serverNear = true, serveSide = "deuce", serveSure = true),
            ).mapIndexed { i, r ->
                // Only a has a detected server: the game of b, c and d is not checked (a point with no server), so its
                // warnings show
                r.copy(start = 10.0 + i * 20, end = 20.0 + i * 20, winner = "P1", confidence = 0.9, confidentLevel = 3, server = if (i == 0) "P1" else null)
            }
            val folder = File(dir, org.litvin.autodetect.DetectImport.FOLDER).apply { mkdirs() }
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "result-1.json"),
                org.litvin.autodetect.DetectResult(settings = mapOf("level" to "advanced"), rallies = seen),
            )
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "import-1.json"),
                org.litvin.autodetect.ImportRecord(
                    "2026-12-30T10:00:00", "result-1.json", org.litvin.autodetect.DetectSettings(),
                    seen.indices.map { org.litvin.autodetect.ImportRow(it, pointId = points[it].id) },
                ),
            )
            withScoring(points) { scoring ->
                val setup: Host.() -> Unit = { this.scoring = scoring; rules = org.litvin.scoring.MatchRulesV1() }
                advancedReview(points, dir, paid = true, setup = setup) {
                    assertTrue(window.gameHeadTexts.isNotEmpty(), "a list with games")
                    window.selectPoint("a")
                    key("Q")                                                          // a: Anna, so the score expects ad at b
                    assertTrue("b" in window.gameWarningIds, window.gameWarningIds.toString())
                    // c is accepted before b has a winner
                    window.selectPoint("c")
                    key("Q")
                    key("R")
                    // b: Anna. Now the score expects deuce at c, and the run saw ad: a warning that comes after the accept
                    // of c, so it shows
                    window.selectPoint("b")
                    key("Q")
                    assertTrue("c" in window.gameWarningIds, window.gameWarningIds.toString())
                    // b shows its warning: R answers it
                    window.selectPoint("b")
                    val warning = window.warningTextForTest("b")
                    assertTrue(warning != null, "b shows a warning before R")
                    key("R")
                    assertFalse(
                        "b" in window.gameWarningIds,
                        "before R: $warning; after R: ${window.warningTextForTest("b")}; heads ${window.gameHeadTexts}; selected ${window.selectedPointId}",
                    )
                    assertTrue("c" in window.gameWarningIds, window.gameWarningIds.toString())
                }
                // The answer is saved: a new review of the project keeps the warning of b closed, and c keeps its warning
                advancedReview(points, dir, paid = true, setup = setup) {
                    assertFalse("b" in window.gameWarningIds, window.gameWarningIds.toString())
                    assertTrue("c" in window.gameWarningIds, window.gameWarningIds.toString())
                }
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `the serve check warns where the sure server end or serve side of the run does not agree with the score`() {
        val dir = Files.createTempDirectory("serve-check").toFile()
        try {
            val points = ('a'..'f').mapIndexed { i, c -> rough(c.toString(), 10_000 + i * 20_000) }
            // The run: a near and deuce (right); b deuce (the score says ad); c far (the server end changes in the game);
            // d not sure (no check); e and f no data
            val seen = listOf(
                org.litvin.autodetect.DetectedRally(serverNear = true, serveSide = "deuce", serveSure = true),
                org.litvin.autodetect.DetectedRally(serverNear = true, serveSide = "deuce", serveSure = true),
                org.litvin.autodetect.DetectedRally(serverNear = false, serveSide = "deuce", serveSure = true),
                org.litvin.autodetect.DetectedRally(serverNear = false, serveSide = "deuce", serveSure = false),
            ).mapIndexed { i, r -> r.copy(start = 10.0 + i * 20, end = 20.0 + i * 20) }
            val folder = File(dir, org.litvin.autodetect.DetectImport.FOLDER).apply { mkdirs() }
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "result-1.json"),
                org.litvin.autodetect.DetectResult(settings = mapOf("level" to "basic", "mode" to "rough"), rallies = seen),
            )
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "import-1.json"),
                org.litvin.autodetect.ImportRecord(
                    "2026-12-13T10:00:00", "result-1.json", org.litvin.autodetect.DetectSettings(),
                    seen.indices.map { org.litvin.autodetect.ImportRow(it, pointId = points[it].id) },
                ),
            )
            withScoring(points) { scoring ->
                review(points, dir, labelMode = false, setup = { this.scoring = scoring }) {
                    // No winner yet: the games of b and c are not known, so no check
                    assertEquals(emptyList(), window.gameWarningIds)
                    listOf("Q", "R", "Q", "R", "Q", "R", "E", "R").forEach(::key)        // a, b, c: Anna; d: Bea
                    assertEquals(listOf("b", "c"), window.gameWarningIds)
                    list.selectedIndex = 1                                            // b
                    assertTrue(shown("review-game-warning-card"))
                    assertTrue((window.find("review-game-warning") as JLabel).text.contains("expects the ad side"))
                    list.selectedIndex = 2                                            // c
                    // The facts (the user, 2026-12-17): c is at the far end, a and b were at the near end
                    (window.find("review-game-warning") as JLabel).text.let { assertTrue(it.contains("The server is detected at the far end, but at the other points of this game they were at the near end."), it) }
                    list.selectedIndex = 0                                            // a
                    key("W")                                                          // a: no point, so the score expects deuce at b
                    assertEquals(listOf("c"), window.gameWarningIds)
                    // Dismiss (the user, 2026-12-17): the end warning of c closes and stays closed; Ctrl+Z opens it again.
                    // The user (2026-12-18): the side warning of c closes with it, and the red sign of the row goes.
                    fun selectC() { list.selectedIndex = (0 until list.model.size).first { list.model.getElementAt(it).toString().contains("id=c") } }
                    fun endText() = (window.find("review-game-warning") as JLabel).text.orEmpty().contains("The server is detected")
                    selectC()
                    assertTrue(endText())
                    assertTrue(shown("review-ends-answers"))
                    click("review-ends-dismiss")
                    assertFalse(endText())
                    assertFalse(shown("review-ends-answers"))
                    assertFalse(shown("review-game-warning-card"))
                    assertEquals(emptyList(), window.gameWarningIds)
                    assertEquals(listOf("c"), org.litvin.autodetect.EndsRecord.read(dir).dismissed)
                    assertEquals(1, org.litvin.autodetect.EndsRecord.read(dir).dismissedChecks.count { it.startsWith("side|c|") })
                    window.undoLast()
                    assertTrue(endText())
                    assertEquals(listOf("c"), window.gameWarningIds)
                    assertEquals(emptyList(), org.litvin.autodetect.EndsRecord.read(dir).dismissed)
                    assertEquals(emptyList(), org.litvin.autodetect.EndsRecord.read(dir).dismissedChecks)
                    click("review-ends-dismiss")
                }
                // A new review of the project keeps the warnings closed. The side warning comes back when the facts change:
                // another winner of a point before it in the game. The end warning stays closed.
                review(points, dir, labelMode = false, setup = { this.scoring = scoring }) {
                    fun selectC() { list.selectedIndex = (0 until list.model.size).first { list.model.getElementAt(it).toString().contains("id=c") } }
                    selectC()
                    assertFalse((window.find("review-game-warning") as JLabel).text.orEmpty().contains("The server is detected"))
                    assertEquals(emptyList(), window.gameWarningIds)
                    list.selectedIndex = (0 until list.model.size).first { list.model.getElementAt(it).toString().contains("id=b") }
                    key("E")                                                          // b: Bea, and not Anna
                    assertEquals(listOf("c"), window.gameWarningIds)
                    selectC()
                    (window.find("review-game-warning") as JLabel).text.let {
                        assertTrue(it.contains("expects the ad side"), it)
                        assertFalse(it.contains("The server is detected"), it)
                    }
                    assertTrue(shown("review-ends-answers"))
                    // The author (2026-12-18, way A): a collapsed list shows a label over the video, and Dismiss under the
                    // video with the full warning in its tooltip; a click on the label shows the list
                    assertNull(window.videoWarningForTest)
                    window.setSideCollapsed(true)
                    assertEquals("Warning at this point", window.videoWarningForTest)
                    assertTrue(shown("review-dock-dismiss"))
                    assertTrue((window.find("review-dock-dismiss") as javax.swing.JComponent).toolTipText.contains("expects the ad side"))
                    window.openVideoWarning()
                    assertFalse(window.sideCollapsed)
                    assertNull(window.videoWarningForTest)
                    window.setSideCollapsed(true)
                    click("review-dock-dismiss")
                    assertEquals(emptyList(), window.gameWarningIds)
                    assertNull(window.videoWarningForTest)
                    assertFalse(shown("review-dock-dismiss"))
                }
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `a serve warning shows the possible point of the curve in the gap before it, and its decision stays (idea 6)`() {
        org.litvin.autodetect.GapItems.enabled = false                                       // as in the release
        val dir = Files.createTempDirectory("warn-candidates").toFile()
        try {
            val points = ('a'..'f').mapIndexed { i, c -> rough(c.toString(), 10_000 + i * 20_000) }
            // The run as in the serve-check test: the warnings come at b (serve side) and c (server end)
            val seen = listOf(
                org.litvin.autodetect.DetectedRally(serverNear = true, serveSide = "deuce", serveSure = true),
                org.litvin.autodetect.DetectedRally(serverNear = true, serveSide = "deuce", serveSure = true),
                org.litvin.autodetect.DetectedRally(serverNear = false, serveSide = "deuce", serveSure = true),
                org.litvin.autodetect.DetectedRally(serverNear = false, serveSide = "deuce", serveSure = false),
            ).mapIndexed { i, r -> r.copy(start = 10.0 + i * 20, end = 20.0 + i * 20) }
            // The curve: 2 s at 22 s (the gap of b: too short) and 5 s at 42 s (the gap of c, 40-50 s)
            val prob = MutableList<Double?>(120) { 0.0 }
            (22..23).forEach { prob[it] = 0.5 }
            (42..46).forEach { prob[it] = 0.2 }
            val folder = File(dir, org.litvin.autodetect.DetectImport.FOLDER).apply { mkdirs() }
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "result-1.json"),
                org.litvin.autodetect.DetectResult(
                    settings = mapOf("level" to "basic", "mode" to "rough"), rallies = seen,
                    curve = org.litvin.autodetect.ResultCurve(1.0, listOf(org.litvin.autodetect.CurvePart(0, prob))),
                ),
            )
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "import-1.json"),
                org.litvin.autodetect.ImportRecord(
                    "2026-12-14T10:00:00", "result-1.json", org.litvin.autodetect.DetectSettings(padBeforeMs = 3_000, padAfterMs = 1_000),
                    seen.indices.map { org.litvin.autodetect.ImportRow(it, pointId = points[it].id) },
                ),
            )
            fun records() = org.litvin.autodetect.DetectDeclined.read(dir)
            withScoring(points) { scoring ->
                review(points, dir, labelMode = false, setup = { this.scoring = scoring }) {
                    // R1 (the user, 2026-12-20): no warning yet, but the curve rises to 0.2 for 5 s in the gap of c
                    assertEquals(listOf("cand:curve:42000"), window.removedIds)
                    val reasonRow = (0 until list.model.size).first { list.model.getElementAt(it).toString().startsWith("RemovedItem") }
                    assertEquals(listOf(tr("detect.review.candidate.curve.why")), window.reasonsForTest(reasonRow))
                    listOf("Q", "R", "Q", "R", "Q", "R", "E", "R").forEach(::key)        // a, b, c: Anna; d: Bea
                    assertEquals(listOf("b", "c"), window.gameWarningIds)
                    // The warning candidate goes first: the curve candidate of the same place does not show again
                    assertEquals(listOf("cand:c"), window.removedIds)                     // the gap of b has no stretch of 3 s
                    assertEquals("1 possible point to check", text("review-chip-candidate"))
                    val index = (0 until list.model.size).first { list.model.getElementAt(it).toString().startsWith("RemovedItem") }
                    val add = assertNotNull(window.gapButtonBounds(index, ReviewGapAction.ADD))
                    val tip = java.awt.event.MouseEvent(list, java.awt.event.MouseEvent.MOUSE_MOVED, 0, 0, add.x + 2, add.y + 2, 0, false)
                    assertEquals(trUndo("detect.review.candidate.addTip"), list.getToolTipText(tip))
                    list.selectedIndex = 0
                    key("G")                                                              // G goes to the possible point
                    assertTrue(window.chipTextsForTest.single().startsWith(tr("detect.review.tag.candidate")), window.chipTextsForTest.toString())
                    key("R")                                                              // R makes it a point
                    val added = host.points().single { it.id !in points.map(PointV1::id) }
                    // The stretch 42-47 s with the padding of the import (3 s, 1 s), cut at the end of b (40 s)
                    assertEquals(40_000 to 48_000, added.startMs to added.endMs)
                    assertEquals(true, added.auto?.checked)
                    assertEquals(Outcome.NONE, host.winnerOf(added.id))
                    assertEquals(added.id, records().single().addedId)
                    assertEquals(trUndo("detect.review.candidate.back"), text("review-message"))
                    assertEquals(emptyList(), window.removedIds)
                    key(AppShortcuts.UNDO.keyStroke)                                                         // the point and the record go
                    assertEquals(points.map(PointV1::id), host.points().map(PointV1::id))
                    assertEquals(emptyList(), records())
                    assertEquals(listOf("cand:c"), window.removedIds)
                    assertEquals(tr("detect.review.candidate.reopened"), text("review-message"))
                    list.selectedIndex = 0
                    key("G")
                    key("DELETE")                                                         // Not a point: no point goes
                    assertEquals(points.map(PointV1::id), host.points().map(PointV1::id))
                    assertEquals(emptyList(), host.declined)
                    assertEquals(true to (42_000 to 47_000), records().single().let { it.kept to (it.pointStartMs to it.pointEndMs) })
                    assertEquals(trUndo("detect.review.candidate.closed"), text("review-message"))
                    assertEquals(emptyList(), window.removedIds)
                }
                review(points, dir, labelMode = false, setup = { this.scoring = scoring }) {
                    assertEquals(listOf("b", "c"), window.gameWarningIds)
                    assertEquals(emptyList(), window.removedIds)                          // the decision stays
                }
            }
            review(points, dir, labelMode = true) {
                assertEquals(emptyList(), window.removedIds)                              // none in label mode
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    /** The run of [points] (a 10-20 s, b 30-40 s, c 50-60 s…) with a curve that rises for 5 s at 42 s: the possible point "cand:curve:42000". */
    private fun writeCandidateRun(dir: File, points: List<PointV1>) {
        val seen = (0 until 4).map { i -> org.litvin.autodetect.DetectedRally(start = 10.0 + i * 20, end = 20.0 + i * 20) }
        val prob = MutableList<Double?>(120) { 0.0 }
        (42..46).forEach { prob[it] = 0.2 }
        val folder = File(dir, org.litvin.autodetect.DetectImport.FOLDER).apply { mkdirs() }
        org.litvin.autodetect.DetectJson.mapper.writeValue(
            File(folder, "result-1.json"),
            org.litvin.autodetect.DetectResult(
                settings = mapOf("level" to "basic", "mode" to "rough"), rallies = seen,
                curve = org.litvin.autodetect.ResultCurve(1.0, listOf(org.litvin.autodetect.CurvePart(0, prob))),
            ),
        )
        org.litvin.autodetect.DetectJson.mapper.writeValue(
            File(folder, "import-1.json"),
            org.litvin.autodetect.ImportRecord(
                "2026-12-14T10:00:00", "result-1.json", org.litvin.autodetect.DetectSettings(padBeforeMs = 3_000, padAfterMs = 1_000),
                seen.indices.map { org.litvin.autodetect.ImportRow(it, pointId = points[it].id) },
            ),
        )
    }

    private val outcomeButtons = listOf("points-player-1-point", "points-no-point", "points-player-2-point")

    @Test
    fun `a winner pick on a possible point makes it a point with that winner, and the point before keeps its winner (2026-12-27)`() {
        org.litvin.autodetect.GapItems.enabled = false                                       // as in the release
        val dir = Files.createTempDirectory("candidate-pick").toFile()
        try {
            val points = ('a'..'f').mapIndexed { i, c -> rough(c.toString(), 10_000 + i * 20_000) }
            writeCandidateRun(dir, points)
            review(points, dir, labelMode = false, setup = { winners["b"] = Outcome.P2 }) {
                fun selectRow() {
                    list.selectedIndex = (0 until list.model.size).first { list.model.getElementAt(it).toString().startsWith("RemovedItem") }
                }
                fun added() = host.points().single { it.id !in points.map(PointV1::id) }
                fun outcome(name: String) = window.find(name) as org.litvin.ui.tabs.points.ui.OutcomeButton
                assertEquals(listOf("cand:curve:42000"), window.removedIds)
                selectRow()
                // The user saw the winner of b here: no outcome shows as picked, and the serve and Override score wait
                outcomeButtons.forEach { assertTrue(outcome(it).isEnabled, it); assertFalse(outcome(it).isOn, it) }
                assertFalse(window.find("points-serve")!!.isEnabled)
                assertFalse(window.find("points-override-score")!!.isEnabled)
                key(AppShortcuts.SWITCH_SERVE.keyStroke)                                  // S changes no point
                assertEquals(emptyList(), host.serverSwitches)
                // Q while the clip plays at 44 s: a point with Anna as the winner; the video does not start again
                player.timeMs = 44_000
                player.playing = true
                key("Q")
                assertEquals(40_000 to 48_000, added().startMs to added().endMs)
                assertEquals(Outcome.P1, host.winners[added().id])
                assertEquals(Outcome.P2, host.winners["b"])
                assertEquals(added().id, window.selectedPointId)
                assertEquals(true, added().auto?.checked)
                assertTrue(outcome("points-player-1-point").isOn)
                assertEquals(44_000L, player.timeMs)
                assertTrue(player.playing)
                assertEquals(trUndo("detect.review.candidate.back"), text("review-message"))
                assertEquals(emptyList(), window.removedIds)
                // One Ctrl+Z: the point and its winner go, and the row is open again; b keeps its winner
                key(AppShortcuts.UNDO.keyStroke)
                assertEquals(points.map(PointV1::id), host.points().map(PointV1::id))
                assertEquals(listOf("cand:curve:42000"), window.removedIds)
                assertEquals(emptyList(), org.litvin.autodetect.DetectDeclined.read(dir))
                assertEquals(Outcome.P2, host.winners["b"])
                // The button of Bea does the same
                selectRow()
                click("points-player-2-point")
                assertEquals(Outcome.P2, host.winners[added().id])
                assertEquals(added().id, window.selectedPointId)
                key(AppShortcuts.UNDO.keyStroke)
                // W ("No winner") makes it a point with no winner
                selectRow()
                key("W")
                assertEquals(Outcome.NONE, host.winners[added().id])
                assertEquals(added().id, window.selectedPointId)
                assertEquals(Outcome.P2, host.winners["b"])
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `X on a removed point brings it back with the serve fault, a pick with no room saves nothing, and a long gap changes no point (2026-12-27)`() {
        val dir = Files.createTempDirectory("removed-pick").toFile()
        try {
            val folder = File(dir, org.litvin.autodetect.DetectImport.FOLDER).apply { mkdirs() }
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "result-1.json"),
                org.litvin.autodetect.DetectResult(
                    settings = mapOf("level" to "basic", "mode" to "rough"),
                    rallies = listOf(
                        org.litvin.autodetect.DetectedRally(start = 10.0, end = 20.0),
                        org.litvin.autodetect.DetectedRally(start = 30.0, end = 40.0),
                    ),
                ),
            )
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "import-1.json"),
                org.litvin.autodetect.ImportRecord(
                    "2026-12-13T10:00:00", "result-1.json", org.litvin.autodetect.DetectSettings(),
                    listOf(org.litvin.autodetect.ImportRow(0, pointId = "a"), org.litvin.autodetect.ImportRow(1, pointId = "b")),
                ),
            )
            fun removed(id: String, startMs: Int, endMs: Int) = org.litvin.autodetect.DeclinedPoint(
                pointId = id, pointStartMs = startMs, pointEndMs = endMs, kind = "RALLY", rallyStart = startMs / 1000.0, rallyEnd = endMs / 1000.0,
                reason = "fault", removedBy = org.litvin.autodetect.DeclinedPoint.REMOVED_BY_RULE,
            )
            // r1 is free; r2 is over b, so it has no room; g1 is a long gap with no clip
            org.litvin.autodetect.DetectDeclined.addAll(dir, listOf(
                removed("r1", 22_000, 27_000), removed("r2", 35_000, 38_000),
                org.litvin.autodetect.DeclinedPoint(
                    pointId = "g1", pointStartMs = 45_000, pointEndMs = 105_000,
                    reason = org.litvin.autodetect.DeclinedPoint.REASON_GAP, removedBy = org.litvin.autodetect.DeclinedPoint.REMOVED_BY_RULE,
                ),
            ))
            val points = listOf(rough("a", 10_000), rough("b", 30_000), rough("c", 110_000))
            review(points, dir, labelMode = false, setup = { advanced = true; winners["a"] = Outcome.P1; winners["b"] = Outcome.P2 }) {
                fun selectRow(id: String) {
                    list.selectedIndex = (0 until list.model.size).first { list.model.getElementAt(it).toString().let { s -> s.startsWith("RemovedItem") && "pointId=$id," in s } }
                }
                val before = host.winners.toMap()
                assertEquals(listOf("r1", "r2", "g1"), window.removedIds)
                // Advanced mode: X on r1 brings it back with the serve fault
                selectRow("r1")
                key(AppShortcuts.SERVE_FAULT.keyStroke)
                assertEquals(listOf("a", "r1", "b", "c"), host.points().map { it.id })
                assertEquals<Map<String, ScoreRequest>>(mapOf("r1" to ScoreRequest.Fault), host.serveEndings)
                assertEquals("r1", window.selectedPointId)
                assertEquals(trUndo("detect.review.removed.back"), text("review-message"))
                assertEquals(before, host.winners - "r1")
                key(AppShortcuts.UNDO.keyStroke)
                assertEquals(listOf("a", "b", "c"), host.points().map { it.id })
                assertEquals(listOf("r1", "r2", "g1"), window.removedIds)
                // r2 has no room: the message of today, and nothing changes
                selectRow("r2")
                key("Q")
                assertEquals(tr("detect.review.noRoom"), text("review-message"))
                assertEquals(listOf("a", "b", "c"), host.points().map { it.id })
                assertEquals(before, host.winners - "r1")
                assertEquals(listOf("r1", "r2", "g1"), window.removedIds)
                // The long gap: the markup is not active, and no key changes a point
                selectRow("g1")
                assertFalse((window.find("points-player-1-point") as org.litvin.ui.tabs.points.ui.OutcomeButton).isEnabled)
                assertFalse(window.find("points-serve-fault")!!.isEnabled)
                listOf("Q", "W", "E", AppShortcuts.SERVE_FAULT.keyStroke, AppShortcuts.LET.keyStroke, AppShortcuts.SWITCH_SERVE.keyStroke).forEach(::key)
                assertEquals(listOf("a", "b", "c"), host.points().map { it.id })
                assertEquals(before, host.winners - "r1")
                assertEquals<Map<String, ScoreRequest>>(mapOf("r1" to ScoreRequest.Fault), host.serveEndings)
                assertEquals(emptyList(), host.serverSwitches)
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `the bar shows the range of each possible point, also before the first point`() {
        org.litvin.autodetect.GapItems.enabled = false                                       // as in the release
        val dir = Files.createTempDirectory("candidate-range").toFile()
        try {
            // No point is before the first possible point; the second one is 60 s after point a
            val points = listOf(rough("a", 40_000), rough("b", 140_000))
            val rows = listOf(40.0, 140.0).map { org.litvin.autodetect.DetectedRally(start = it, end = it + 10) }
            val finds = listOf(25.0, 110.0).map { org.litvin.autodetect.DeepFind(toss = it, end = it + 5) }
            val folder = File(dir, org.litvin.autodetect.DetectImport.FOLDER).apply { mkdirs() }
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "result-1.json"),
                org.litvin.autodetect.DetectResult(
                    settings = mapOf("level" to "basic", "mode" to "rough"), rallies = rows,
                    curve = org.litvin.autodetect.ResultCurve(1.0, listOf(org.litvin.autodetect.CurvePart(0, List<Double?>(170) { 0.0 }))),
                    deepSearch = org.litvin.autodetect.DeepSearchRecord(ran = true, engine = "fake", gaps = 3, finds = finds),
                ),
            )
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "import-1.json"),
                org.litvin.autodetect.ImportRecord(
                    "2026-12-27T10:00:00", "result-1.json", org.litvin.autodetect.DetectSettings(),
                    rows.indices.map { org.litvin.autodetect.ImportRow(it, pointId = points[it].id) },
                ),
            )
            review(points, dir, labelMode = false) {
                val bar = window.find("review-bounds-bar") as ReviewBoundsBar
                bar.setSize(1000, 60)
                val places = org.litvin.autodetect.DeepFinds.candidates(finds, emptyList())
                assertEquals(2, places.size)
                assertEquals(places.map { it.id }, window.removedIds)
                places.forEach { place ->
                    window.playPlaceForTest(place.id)
                    // The window is around the possible point: 8 s before it and 8 s after it
                    val range = place.startMs - 8_000..place.endMs + 8_000
                    assertEquals(range, window.shownRange)
                    assertEquals(range, bar.windowForTest)
                    assertEquals(place.startMs, player.timeMs)
                    // It plays to its end. Space then plays it again from its start
                    assertEquals(PlayerStatus.PLAYING, player.status())
                    window.onTime(place.endMs)
                    assertEquals(PlayerStatus.PAUSED, player.status())
                    player.timeMs = place.endMs
                    key("SPACE")
                    assertEquals(PlayerStatus.PLAYING, player.status())
                    assertEquals(place.startMs, player.timeMs)
                    // A click on the bar moves the playhead
                    val x = bar.xForTest(place.startMs + 2_000)
                    bar.dragForTest(x, x)
                    assertTrue(kotlin.math.abs(player.timeMs - (place.startMs + 2_000)) < 200, player.timeMs.toString())
                    // The bar does not show the edges of the point before the row, so I and O do not change it
                    key("I")
                    key("O")
                    assertEquals(points.map { it.startMs to it.endMs }, host.points().map { it.startMs to it.endMs })
                }
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    /**
     * Step 5 of the advanced plan: a project with one import of a result of [level]. The rallies of the points: a sure
     * winner (level 3), a winner that is not sure (level 1), a reviewed point (level 4), and a point with no detection.
     */
    private fun advancedProject(level: String, block: (File, List<PointV1>) -> Unit) {
        val dir = Files.createTempDirectory("advanced-review").toFile()
        try {
            val points = listOf(
                rough("a", 10_000), rough("b", 30_000),
                rough("c", 50_000).let { it.copy(auto = it.auto!!.copy(checked = true)) },
                PointV1(id = "d", startMs = 70_000, endMs = 80_000),
            )
            val rallies = listOf(
                // the shots of the shot chain: the serve of the near player (in, 150 km/h), the return of the far player (net)
                org.litvin.autodetect.DetectedRally(
                    start = 10.0, end = 20.0, winner = "P1", confidence = 0.95, confidentLevel = 3, p1Near = true,
                    chain = org.litvin.autodetect.ShotChain(shots = listOf(
                        org.litvin.autodetect.ChainShot(t = 11.0, near = true, end = "in", kmh = 150.0, court = listOf(1.0, 4.0), tEnd = 11.6),
                        org.litvin.autodetect.ChainShot(t = 12.0, near = false, end = "net", tEnd = 12.7),
                    )),
                ),
                // a 2nd serve: the detection saw a fault before the start
                org.litvin.autodetect.DetectedRally(
                    start = 30.0, end = 40.0, winner = "P2", confidence = 0.55, confidentLevel = 0, p1Near = true,
                    fault = org.litvin.autodetect.DetectedFault(t = 27.0),
                ),
                org.litvin.autodetect.DetectedRally(start = 50.0, end = 60.0, winner = "P1", confidence = 0.99, confidentLevel = 4),
            )
            val folder = File(dir, org.litvin.autodetect.DetectImport.FOLDER).apply { mkdirs() }
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "result-1.json"),
                org.litvin.autodetect.DetectResult(settings = mapOf("level" to level), rallies = rallies),
            )
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "import-1.json"),
                org.litvin.autodetect.ImportRecord(
                    "2026-12-30T10:00:00", "result-1.json", org.litvin.autodetect.DetectSettings(),
                    rallies.indices.map { org.litvin.autodetect.ImportRow(it, pointId = points[it].id) },
                ),
            )
            block(dir, points)
        } finally {
            dir.deleteRecursively()
        }
    }

    /**
     * The review of [points] in [dir] in the paid app ([paid]) or in the free app. The edition property is set too: the
     * import reads an Advanced result as a Basic one in the free app (DetectImport.levelOf).
     */
    private fun advancedReview(
        points: List<PointV1>, dir: File, paid: Boolean, labTools: Boolean = false, setup: Host.() -> Unit = {},
        analytics: org.litvin.analytics.Analytics = org.litvin.analytics.DisabledAnalytics,
        clipJudge: org.litvin.autodetect.ClipJudge? = null, block: Opened.() -> Unit,
    ) {
        val edition = System.getProperty(org.litvin.shared.util.Edition.PROPERTY)
        System.setProperty(org.litvin.shared.util.Edition.PROPERTY, paid.toString())
        try {
            advancedReviewOf(points, dir, paid, labTools, setup, analytics, clipJudge, block)
        } finally {
            if (edition == null) System.clearProperty(org.litvin.shared.util.Edition.PROPERTY)
            else System.setProperty(org.litvin.shared.util.Edition.PROPERTY, edition)
        }
    }

    private fun advancedReviewOf(
        points: List<PointV1>, dir: File, paid: Boolean, labTools: Boolean, setup: Host.() -> Unit,
        analytics: org.litvin.analytics.Analytics, clipJudge: org.litvin.autodetect.ClipJudge?, block: Opened.() -> Unit,
    ) {
        SwingUtilities.invokeAndWait {
            val host = Host(points).apply(setup)
            val player = Player()
            lateinit var opened: Opened
            val window = RoughReview(
                player, File("video.mp4"), AdjustmentsV1(), host, null, dir, labelMode = false, analytics = analytics, paid = { paid }, labTools = labTools,
                clipJudge = clipJudge,
            ) {
                opened.closedCalls++
            }
            opened = Opened(window, host, player)
            try {
                opened.block()
            } finally {
                window.close()
            }
        }
    }

    /**
     * An Advanced result of 12 points in [dir] for the games list: Anna serves points 1 to 4 and wins them (a game that
     * fits), Bea serves points 5 to 8 and wins 3 of them, so the score does not end the game there (a game to check;
     * Bea at point 8 makes it fit), and Anna serves
     * points 9 to 12 and wins 3 of them (the last game: it does not end, so no check). [winners] has the winner of each point.
     */
    private fun gamesProject(
        pNearWins: Boolean = false,
        // S5 (2026-12-30): the last game is 3:1 for Anna, so it does not end and stays open (Not checked)
        won: List<Int> = listOf(1, 1, 1, 1, 2, 2, 2, 1, 1, 1, 2, 1),
        servers: List<String> = listOf("P1", "P1", "P1", "P1", "P2", "P2", "P2", "P2", "P1", "P1", "P1", "P1"),
        checked: Set<Int> = emptySet(),
        block: (File, List<PointV1>, Map<String, Outcome>) -> Unit,
    ) {
        val dir = Files.createTempDirectory("advanced-games").toFile()
        try {
            // A winner 0: the detection found no winner
            val points = won.indices.map { i ->
                rough("g$i", 10_000 + i * 20_000).let { if (i in checked) it.copy(auto = it.auto!!.copy(checked = true)) else it }
            }
            val rallies = points.indices.map { i ->
                org.litvin.autodetect.DetectedRally(
                    start = 10.0 + i * 20, end = 20.0 + i * 20, winner = won[i].takeIf { it != 0 }?.let { "P$it" }, confidence = 0.9, confidentLevel = 3,
                    p1Near = true, server = servers[i],
                    // Player 1 is at the near end: the detection gives each winner 0.9
                    pNearWins = if (!pNearWins || won[i] == 0) null else if (won[i] == 1) 0.9 else 0.1,
                )
            }
            val folder = File(dir, org.litvin.autodetect.DetectImport.FOLDER).apply { mkdirs() }
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "result-1.json"),
                org.litvin.autodetect.DetectResult(settings = mapOf("level" to "advanced"), rallies = rallies),
            )
            // The Kotlin mapper writes pNearWins as "pnearWins", and the reader then does not know it. The lab writes
            // "pNearWins", so the file gets the name of the lab.
            File(folder, "result-1.json").let { it.writeText(it.readText().replace("\"pnearWins\"", "\"pNearWins\"")) }
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "import-1.json"),
                org.litvin.autodetect.ImportRecord(
                    "2026-12-30T10:00:00", "result-1.json", org.litvin.autodetect.DetectSettings(),
                    rallies.indices.map { org.litvin.autodetect.ImportRow(it, pointId = points[it].id) },
                ),
            )
            block(dir, points, points.indices.filter { won[it] != 0 }.associate { points[it].id to if (won[it] == 1) Outcome.P1 else Outcome.P2 })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `opening or closing a game and a new winner keep the scroll place of the list`() {
        // The user (2026-12-30): "if I do something that doesn't change the selected point, I don't want it to scroll back"
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless())
        // 7 games: game 1 fits (closed), games 2 to 6 do not end where the server changes (open), game 7 is the last game
        val won = listOf(1, 1, 1, 1) + listOf(2, 2, 2, 1, 1, 1, 1, 2).let { it + it + listOf(2, 2, 2, 1) } + listOf(1, 1, 2, 1)
        val servers = (0 until 7).flatMap { game -> List(4) { if (game % 2 == 0) "P1" else "P2" } }
        gamesProject(won = won, servers = servers) { dir, points, winners ->
            advancedReview(points, dir, paid = true, setup = { rules = org.litvin.scoring.MatchRulesV1(); this.winners += winners }) {
                val frame = javax.swing.JFrame().apply {
                    contentPane = window
                    setSize(1300, 700)
                    addNotify()
                    validate()
                }
                try {
                    frame.validate()
                    window.scrollForTest()
                    assertEquals(7, window.gameHeadTexts.size, window.gameHeadTexts.toString())
                    // Scroll away from the selected point: the header of game 4 near the top of the view
                    window.scrollListToForTest(0)
                    val head = window.rowScreenYForTest("game#4")!!
                    window.scrollListToForTest(head - 10)
                    frame.validate()
                    val y = window.rowScreenYForTest("game#4")!!
                    assertEquals(10, y, "the list can scroll to the header of game 4")
                    // Close and open game 4 (a click or T): its header stays at its place
                    window.toggleGameForTest(4)
                    frame.validate()
                    assertEquals(y, window.rowScreenYForTest("game#4"))
                    window.toggleGameForTest(4)
                    frame.validate()
                    assertEquals(y, window.rowScreenYForTest("game#4"))
                    // Close and open game 2 above the view: game 4 is at its place again after the two clicks
                    window.toggleGameForTest(2)
                    frame.validate()
                    window.toggleGameForTest(2)
                    frame.validate()
                    assertEquals(y, window.rowScreenYForTest("game#4"))
                    // A new winner of the selected point: the list is made again, but it does not scroll
                    val selected = window.selectedPointId!!
                    key("W")
                    frame.validate()
                    assertEquals(selected, window.selectedPointId)
                    assertEquals(y, window.rowScreenYForTest("game#4"))
                } finally {
                    frame.dispose()
                }
            }
        }
    }

    @Test
    fun `a point with no winner has the warning sign until the user decides it, and a checked point has no warning look`() {
        // The manager (2026-12-30), game 16 of a real match: Dima, Dima, Dima, none, Oksana (checked), Oksana, Dima, Dima
        val dir = Files.createTempDirectory("no-winner").toFile()
        try {
            val points = (0 until 8).map { i ->
                rough("n$i", 10_000 + i * 20_000).let { if (i == 4) it.copy(auto = it.auto!!.copy(checked = true)) else it }
            }
            val won = listOf(1, 1, 1, 0, 2, 2, 1, 1)
            val winners = points.indices.filter { won[it] != 0 }.associate { points[it].id to if (won[it] == 1) Outcome.P1 else Outcome.P2 }
            advancedReview(points, dir, paid = true, setup = { this.winners += winners }) {
                assertEquals(listOf("n3"), window.probableRowIds)
                assertEquals(listOf("n3" to "No winner found. Select who won this point."), window.suspectRows)
                assertFalse("n4" in window.gameWarningIds, "no warning after a point with no winner in the same game")
                // The user decides the point: the sign goes at once
                window.selectPoint("n3")
                key("Q")
                assertEquals(emptyList(), window.probableRowIds)
                assertEquals(emptyList(), window.suspectRows)
            }
        } finally {
            dir.deleteRecursively()
        }
        // The same game as the last game of a list with games (after a game of Bea): it ends exactly at its last point when
        // its fourth point is Bea's, so it turns green and closes, and the review has no more points to look at (the
        // manager, 2026-12-30). The last game is checked only after a game with a server change.
        gamesProject(
            won = listOf(2, 2, 2, 2) + listOf(1, 1, 1, 0, 2, 2, 1, 1), servers = List(4) { "P2" } + List(8) { "P1" }, checked = setOf(8),
        ) { dir, points, winners ->
            advancedReview(points, dir, paid = true, setup = { rules = org.litvin.scoring.MatchRulesV1(); this.winners += winners }) {
                assertEquals(listOf("g7"), window.probableRowIds)
                assertEquals("No winner found. Select who won this point.", window.suspectRows.toMap()["g7"])
                assertFalse("g8" in window.gameWarningIds)
                assertFalse("g8" in window.suspectRows.map { it.first })
                window.selectPoint("g7")
                key("E")
                val head = window.gameHeadTexts.last()
                assertTrue(head.contains("Score fits") && head.endsWith("closed"), head)
                assertEquals(emptyList(), window.probableRowIds)
                assertEquals("All 12 points are reviewed", text("review-count"))
            }
        }
    }

    @Test
    fun `the list of an Advanced result has a header for each game, a game that fits is closed, and T, a click and a selection open it`() {
        gamesProject { dir, points, winners ->
            advancedReview(points, dir, paid = true, setup = { rules = org.litvin.scoring.MatchRulesV1(); this.winners += winners }) {
                val heads = window.gameHeadTexts
                assertEquals(3, heads.size, heads.toString())
                assertTrue(heads[0].startsWith("Game 1 · Anna") && heads[0].contains("Anna serves · 4 points · Score fits · closed"), heads[0])
                assertEquals("Game 2 · Bea won it · Bea serves · 4 points · 1 winner to check · open", heads[1])
                assertEquals("Game 3 · Anna serves · 4 points · Not checked · open", heads[2])
                // The game that fits is closed; the review starts in the first game to check
                assertEquals((4 until 12).map { "g$it" }, window.shownPointIds)
                assertEquals("g4", window.selectedPointId)
                // R jumps over the game that fits: after the last point, the first open point of the other games
                window.selectPoint("g11")
                key("R")
                assertEquals("g4", window.selectedPointId)
                // A click on the header opens the game, and another click closes it. The selection stays.
                window.toggleGameForTest(1)
                assertEquals((0 until 12).map { "g$it" }, window.shownPointIds)
                assertTrue(window.gameHeadTexts[0].endsWith("· open"))
                window.toggleGameForTest(1)
                assertEquals((4 until 12).map { "g$it" }, window.shownPointIds)
                // T closes and opens the game of the selected point; the closed game keeps the selection on its header
                key("T")
                assertEquals((8 until 12).map { "g$it" }, window.shownPointIds)
                assertEquals("g4", window.selectedPointId)
                assertEquals(1, list.selectedIndex)
                key("T")
                assertEquals((4 until 12).map { "g$it" }, window.shownPointIds)
                // Going to a point of a closed game opens the game
                window.selectPoint("g1")
                assertEquals((0 until 12).map { "g$it" }, window.shownPointIds)
                assertEquals("g1", window.selectedPointId)
            }
            // Without the rules of the score (no project score), the list is not grouped
            advancedReview(points, dir, paid = true) {
                assertEquals(emptyList(), window.gameHeadTexts)
                assertEquals(12, window.shownPointIds.size)
            }
            // The free app: no groups
            advancedReview(points, dir, paid = false, setup = { rules = org.litvin.scoring.MatchRulesV1() }) {
                assertEquals(emptyList(), window.gameHeadTexts)
            }
        }
    }

    @Test
    fun `a game to check shows its suspicious point with the warning look, and the winner that fits makes the game close`() {
        gamesProject { dir, points, winners ->
            advancedReview(points, dir, paid = true, setup = { rules = org.litvin.scoring.MatchRulesV1(); this.winners += winners }) {
                // No message with buttons: the game to check has only its header and its rows
                assertEquals(emptyList(), window.gameNoteTexts)
                // Point 8 is the suspicious point of game 2; the tooltip says why in one sentence
                val suspects = window.suspectRows
                assertEquals(listOf("g7"), suspects.map { it.first })
                assertEquals("Probably the wrong winner. The game fits if Bea won this point. " +
                    "The score does not end this game at point 8, the last point that Bea serves.", suspects.single().second)
                // The only change gives the game to Bea: the header says it
                assertTrue(window.gameHeadTexts[1].startsWith("Game 2 · Bea won it · Bea serves · 4 points · 1 winner to check"), window.gameHeadTexts[1])
                // The named point is a most probable fault: the warning sign too
                assertEquals(listOf("g7"), window.probableRowIds)
                assertTrue(window.gameWarningIds.isEmpty(), "no server warning for the same reason")
                // Selected: the line beside the winner buttons tells which winner makes the game fit
                window.selectPoint("g7")
                val line = window.advancedLineForTest?.get(1).orEmpty()
                assertTrue(line.endsWith(" · The game fits if Bea won this point."), line)
                // The app changes no winner by itself. E (as for each point) makes the game fit: it closes, and the
                // highlight goes at once.
                assertEquals(Outcome.P1, host.winners["g7"])
                key("E")
                assertEquals(Outcome.P2, host.winners["g7"])
                assertEquals("Game 2 · Bea serves · 4 points · Score fits now · closed", window.gameHeadTexts[1].replace(Regex("^Game 2 · Bea( [0-9]–[0-9])? · "), "Game 2 · "))
                assertEquals(emptyList(), window.suspectRows)
            }
        }
    }

    @Test
    fun `a winner that the user selects with Q or E is the decision of the user in the game check, also with no accept`() {
        // The manager (2026-12-30): sure, never a suspect, never a change; "To review" does not change (no accept)
        gamesProject { dir, points, winners ->
            advancedReview(points, dir, paid = true, setup = { rules = org.litvin.scoring.MatchRulesV1(); this.winners += winners }) {
                val toReview = text("review-count")
                // Game 2: the detection gives g5 to Bea. The user gives it to Anna, with no R.
                window.selectPoint("g5")
                key("Q")
                assertEquals(Outcome.P1, host.winners["g5"])
                assertTrue(window.checkGamesForTest.isNotEmpty(), "game 2 does not fit")
                assertFalse("g5" in window.suspectRows.map { it.first }, window.suspectRows.toString())
                assertFalse("g5" in window.probableRowIds, window.probableRowIds.toString())
                assertFalse(window.checkGamesForTest.any { (_, game) -> game.changes.any { it.pointId == "g5" } })
                assertFalse(host.points().single { it.id == "g5" }.auto!!.checked, "Q is no accept")
                assertEquals(toReview, text("review-count"))
            }
        }
    }

    @Test
    fun `a game with a score that the user typed is done - Score set by you, closed, no suspect, not in the progress`() {
        // The manager (2026-12-30): the players lost the score on the court (Oksana, game 11), and the user typed it
        gamesProject { dir, points, winners ->
            advancedReview(points, dir, paid = true, setup = { rules = org.litvin.scoring.MatchRulesV1(); this.winners += winners }) {
                assertTrue(window.gameHeadTexts[1].contains("1 winner to check"), window.gameHeadTexts[1])
                assertEquals("To review: 8 of 8 points", text("review-count"))
            }
            // The user typed the score after g5, inside game 2
            advancedReview(points, dir, paid = true, setup = { rules = org.litvin.scoring.MatchRulesV1(); this.winners += winners; scoreSet = setOf("g5") }) {
                val head = window.gameHeadTexts[1]
                assertTrue(head.contains("Score set by you") && head.endsWith("closed"), head)
                assertTrue(
                    window.gameHeadTipsForTest[1].startsWith("You set the score in this game by hand, so the app does not check it."),
                    window.gameHeadTipsForTest[1],
                )
                val game2 = listOf("g4", "g5", "g6", "g7")
                assertTrue(window.suspectRows.none { it.first in game2 }, window.suspectRows.toString())
                assertTrue(window.probableRowIds.none { it in game2 }, window.probableRowIds.toString())
                assertTrue(window.gameWarningIds.none { it in game2 }, window.gameWarningIds.toString())
                assertTrue(window.checkGamesForTest.none { (number, _) -> number == 2 })
                // As a game that fits: its points are not in the progress
                assertEquals("To review: 4 of 4 points", text("review-count"))
            }
        }
    }

    @Test
    fun `the progress leaves out the games that fit, Accept all points of a game marks them, and Ctrl+Z removes the marks`() {
        gamesProject { dir, points, winners ->
            advancedReview(points, dir, paid = true, setup = { rules = org.litvin.scoring.MatchRulesV1(); this.winners += winners }) {
                // Game 1 fits: its 4 points are not in the progress
                assertEquals("To review: 8 of 8 points", text("review-count"))
                window.toggleGameForTest(1)
                assertEquals(listOf("Accept all points of this game"), window.gameNoteButtonsForTest(1))
                window.runGameNoteForTest(1, 0)
                val marked = host.points().filter { it.auto?.gameAccepted == true }.map { it.id }
                assertEquals(listOf("g0", "g1", "g2", "g3"), marked)
                // The lab truth stays: the user did not check these points
                assertTrue(host.points().filter { it.id in marked }.none { it.auto!!.checked })
                assertEquals(emptyList(), window.gameNoteButtonsForTest(1))
                window.undoLast()
                assertTrue(host.points().none { it.auto?.gameAccepted == true })
                // Accept again, then delete a point of game 1: the game does not fit, the marks go in the same undo step
                window.runGameNoteForTest(1, 0)
                window.selectPoint("g1")
                window.deleteSelectedAs(null)
                assertTrue(host.points().none { it.auto?.gameAccepted == true })
                window.undoLast()
                assertEquals(listOf("g0", "g1", "g2", "g3"), host.points().filter { it.auto?.gameAccepted == true }.map { it.id })
            }
        }
    }

    @Test
    fun `a winner change that breaks a good game removes the marks, and the old winner makes it a good game again with no mark`() {
        gamesProject { dir, points, winners ->
            advancedReview(points, dir, paid = true, setup = { rules = org.litvin.scoring.MatchRulesV1(); this.winners += winners }) {
                window.toggleGameForTest(1)
                window.runGameNoteForTest(1, 0)
                assertEquals(4, host.points().count { it.auto?.gameAccepted == true })
                // E: Bea wins point 2. Game 1 does not fit any more: its points are to review again, with no mark.
                window.selectPoint("g1")
                key("E")
                assertEquals(Outcome.P2, host.winners["g1"])
                assertTrue(host.points().none { it.auto?.gameAccepted == true })
                assertEquals("To review: 12 of 12 points", text("review-count"))
                // Q: the old winner again. The game fits again, and its points leave the progress, also with no mark.
                key("Q")
                assertEquals(Outcome.P1, host.winners["g1"])
                assertTrue(host.points().none { it.auto?.gameAccepted == true })
                assertEquals("To review: 8 of 8 points", text("review-count"))
            }
        }
    }

    @Test
    fun `a review that ends with good games not looked at sends as before - the marked points count in no sent value`() {
        gamesProject { dir, points, winners ->
            val analytics = org.litvin.analytics.RecordingAnalytics()
            advancedReview(points, dir, paid = true, analytics = analytics, setup = { rules = org.litvin.scoring.MatchRulesV1(); this.winners += winners }) {
                window.selectPoint("g4")
                repeat(8) { key("R") }
                window.finishForTest()
                assertEquals(4, host.points().count { it.auto?.gameAccepted == true })
            }
            // Not all points are checked by the user: no "review done", but the "review left" of today, with the share of
            // the points that the user looked at. The points of game 1 are not looked at.
            val looked = org.litvin.autodetect.ReviewStatsRecord.read(dir)!!.looked
            assertTrue(looked.none { it in setOf("g0", "g1", "g2", "g3") }, looked.toString())
            assertEquals(false, org.litvin.autodetect.ReviewStatsRecord.read(dir)!!.sent)
            assertEquals(emptyList(), analytics.events.filterIsInstance<org.litvin.analytics.AnalyticsEvent.DetectReviewDone>())
            assertEquals(
                listOf<Double?>(100.0 * looked.size / 12),
                analytics.events.filterIsInstance<org.litvin.analytics.AnalyticsEvent.DetectReviewLeft>().map { it.lookedPercent },
            )
        }
    }

    @Test
    fun `the end of the review accepts the games that fit with their game, and the review is reviewed`() {
        gamesProject { dir, points, winners ->
            advancedReview(points, dir, paid = true, setup = { rules = org.litvin.scoring.MatchRulesV1(); this.winners += winners }) {
                // The user looks at the 8 points of games 2 and 3: no point is left to review, so the review ends (later
                // in the event queue) with no question about game 1
                window.selectPoint("g4")
                repeat(8) { key("R") }
                assertEquals("All 12 points are reviewed", text("review-count"))
                assertTrue(host.points().filter { it.id in setOf("g0", "g1", "g2", "g3") }.none { it.auto!!.gameAccepted })
                window.finishForTest()
                val now = host.points().associateBy { it.id }
                assertEquals(listOf(true, true, true, true), listOf("g0", "g1", "g2", "g3").map { now.getValue(it).auto!!.gameAccepted })
                assertEquals(listOf(false, false, false, false), listOf("g0", "g1", "g2", "g3").map { now.getValue(it).auto!!.checked })
                assertTrue((4 until 12).all { now.getValue("g$it").auto!!.checked })
            }
        }
    }

    @Test
    fun `in a list grouped by games the bars and the not sure count use the probability with the score of the game`() {
        gamesProject(pNearWins = true) { dir, points, winners ->
            // Each winner of the detection has 0.9 (3 bars, sure). The score of game 2 makes a winner of that game not sure.
            advancedReview(points, dir, paid = true, setup = { this.winners += winners }) {
                assertEquals(null, window.notSureText, "no rules: no games, the values of the detection")
            }
            advancedReview(points, dir, paid = true, setup = { rules = org.litvin.scoring.MatchRulesV1(); this.winners += winners }) {
                val text = window.notSureText
                assertTrue(text != null, "the game to check has a winner that is not sure")
                window.toggleNotSure()
                assertTrue(window.notSureOnly)
                val notSure = window.shownPointIds
                assertTrue(notSure.isNotEmpty() && notSure.all { it in setOf("g4", "g5", "g6", "g7") }, notSure.toString())
                assertTrue(window.rowSure.all { it?.notSure == true })
            }
        }
    }

    @Test
    fun `step 5 - the paid app shows how sure the winners of an Advanced result are, and filters the winners that are not sure`() {
        advancedProject("advanced") { dir, points ->
            val files = File(dir, org.litvin.autodetect.DetectImport.FOLDER).listFiles()!!.associate { it.name to it.readBytes().toList() }
            advancedReview(points, dir, paid = true) {
                // a reviewed point and a point with no detection show no "sure" value
                assertEquals(listOf(AdvancedReview.Sure(4, false), AdvancedReview.Sure(0, true), null, null), window.rowSure)
                assertEquals(tr("detect.review.notSure.count", "count" to 1), window.notSureText)
                window.toggleNotSure()
                assertTrue(window.notSureOnly)
                assertEquals(listOf(AdvancedReview.Sure(0, true)), window.rowSure)
                assertEquals("b", window.selectedPointId)
                key("R")                                                                 // the last point that is not sure
                assertEquals(false, window.notSureOnly)
                assertEquals(null, window.notSureText)
                assertEquals(4, window.rowSure.size)
            }
            // The review only reads the result and the import record
            assertEquals(files.filterKeys { it.startsWith("result-") || it.startsWith("import-") },
                File(dir, org.litvin.autodetect.DetectImport.FOLDER).listFiles()!!.associate { it.name to it.readBytes().toList() }
                    .filterKeys { it.startsWith("result-") || it.startsWith("import-") })
        }
    }

    @Test
    fun `step 5 - an Advanced point shows the near end, the detected winner and 2nd serve, and Swap players changes the near end`() {
        advancedProject("advanced") { dir, points ->
            advancedReview(points, dir, paid = true) {
                window.selectPoint("a")
                assertEquals(listOf(tr("detect.review.near", "name" to "Anna"),
                    tr("detect.review.detected", "name" to "Anna", "sure" to tr("detect.review.detected.likely"))), window.advancedLineForTest)
                assertTrue(tr("points.serve.second") !in window.chipTextsForTest)
                window.selectPoint("b")
                assertEquals(tr("detect.review.detected", "name" to "Bea", "sure" to tr("detect.review.detected.notSure")),
                    window.advancedLineForTest?.get(1))
                assertTrue(tr("points.serve.second") in window.chipTextsForTest)
                window.selectPoint("d")                                                  // no detection: no line
                assertEquals(null, window.advancedLineForTest)
                window.selectPoint("a")
                window.swapPlayers(SwapScope.FROM_POINT)
                // the points of the result from "a" on; "d" is not of the result
                assertEquals(listOf(setOf("a", "b", "c")), host.swaps)
                // the near end and the detected winner follow the swap
                assertEquals(listOf(tr("detect.review.near", "name" to "Bea"),
                    tr("detect.review.detected", "name" to "Bea", "sure" to tr("detect.review.detected.likely"))), window.advancedLineForTest)
            }
        }
    }

    @Test
    fun `step 5 - the court image shows on the video for a point with shots, and C hides it`() {
        val area = java.awt.geom.Rectangle2D.Double(0.0, 0.0, 1280.0, 720.0)
        advancedProject("advanced") { dir, points ->
            advancedReview(points, dir, paid = true) {
                window.selectPoint("a")
                assertTrue(window.courtShown)
                assertTrue(window.find("review-court")!!.isVisible)
                val with = player.overlay!!.assEvents(area).size
                player.seek(11_700)                                                      // the serve bounced in
                assertTrue(window.courtEventForTest!!.contains("150"))
                // The court is under the chips of the review at the top right ("Point 1 of 4", the side), not on them
                val chips = ReviewChipsAss.place(window.chipsForTest, area)
                val court = window.courtShapesForTest(area).filterIsInstance<org.litvin.media.OverlayShape.Rect>().first()
                assertTrue(chips.isNotEmpty())
                assertTrue(chips.all { court.y >= it.y + it.height }, "court top ${court.y}, chips ${chips.map { it.y + it.height }}")
                key("C")
                assertEquals(false, window.courtShown)
                assertTrue(player.overlay == null || player.overlay!!.assEvents(area).size < with)
                key("C")
                assertTrue(window.courtShown)
                // part 4: the shots as marks under the bar, in the hitter color, with the speed (C does not hide them)
                assertEquals(listOf(11_000L to "150", 12_000L to null), window.shotMarksForTest.map { it.timeMs to it.label })
                assertEquals(listOf(host.players.color(1), host.players.color(2)), window.shotMarksForTest.map { it.color })
                window.selectPoint("b")                                                  // no shots: no court image, no button
                assertEquals(false, window.courtShown)
                assertEquals(false, window.find("review-court")!!.isVisible)
                assertEquals(emptyList(), window.shotMarksForTest)
            }
        }
        advancedProject("basic") { dir, points ->
            advancedReview(points, dir, paid = true) {
                window.selectPoint("a")
                assertEquals(false, window.courtShown)
                assertEquals(emptyList(), window.shotMarksForTest)
            }
        }
        advancedProject("advanced") { dir, points ->
            advancedReview(points, dir, paid = false) {
                window.selectPoint("a")
                assertEquals(false, window.courtShown)
                assertEquals(emptyList(), window.shotMarksForTest)
            }
        }
    }

    /**
     * The user's project (2026-12-30): I, O and the bar give the time of the player, and the project keeps the bounds in
     * steps of 10 ms. Each way to move a bound must send the bounds that the project keeps to the judge, else its answer
     * is thrown away. While the judge runs, the line says "counting again".
     */
    @Test
    fun `I, O and a drag on the bar send the bounds that the project keeps to the judge`() {
        advancedProject("advanced") { dir, points ->
            val lab = File(dir, "lab").apply { mkdirs() }
            File(lab, "detect.py").writeText("")
            File(lab, org.litvin.autodetect.ClipJudge.SCRIPT).writeText("")
            val resultFile = File(dir, "autodetect/result-1.json")
            val result = org.litvin.autodetect.DetectJson.mapper.readTree(resultFile) as com.fasterxml.jackson.databind.node.ObjectNode
            org.litvin.autodetect.DetectJson.mapper.writeValue(resultFile, result.put("work", File(dir, "work").apply { mkdirs() }.absolutePath))
            val calls = java.util.concurrent.LinkedBlockingQueue<Pair<String, String>>()
            val judge = org.litvin.autodetect.ClipJudge(
                org.litvin.autodetect.DetectLab(python = "python", script = File(lab, "detect.py").absolutePath, workRoot = dir.absolutePath),
                launch = { command, _, _ ->
                    calls += command[command.indexOf("--start") + 1] to command[command.indexOf("--end") + 1]
                    ProcessBuilder(if (System.getProperty("os.name").startsWith("Windows")) listOf("cmd", "/c", "exit") else listOf("true")).start()
                },
            )
            advancedReview(points, dir, paid = true, setup = { round = true }, clipJudge = judge) {
                window.setSize(1300, 780)
                window.addNotify()
                window.validate()
                window.selectPoint("a")
                fun sent(): Pair<String, String> = assertNotNull(calls.poll(5, java.util.concurrent.TimeUnit.SECONDS), "no judge")
                fun kept() = host.points().first { it.id == "a" }.let {
                    String.format(java.util.Locale.ROOT, "%.3f", it.startMs / 1000.0) to String.format(java.util.Locale.ROOT, "%.3f", it.endMs / 1000.0)
                }
                player.timeMs = 10_503
                key("I")
                assertEquals("10.500" to "20.000", sent())
                assertEquals(kept(), "10.500" to "20.000")
                assertTrue(text("review-detected").contains(tr("detect.review.judging")), text("review-detected"))
                player.timeMs = 19_007
                key("O")
                assertEquals("10.500" to "19.010", sent())
                assertEquals(kept(), "10.500" to "19.010")
                val bar = window.find("review-bounds-bar") as ReviewBoundsBar
                bar.dragForTest(bar.xForTest(19_010), bar.xForTest(17_333))
                val dragged = sent()
                assertEquals(kept(), dragged)
                assertTrue(dragged.second.endsWith("0"), dragged.second)
            }
        }
    }

    @Test
    fun `the bounds of the point decide which shots show, also during the drag of a bound (the user, 2026-12-30)`() {
        advancedProject("advanced") { dir, points ->
            advancedReview(points, dir, paid = true) {
                window.setSize(1300, 780)
                window.addNotify()
                window.validate()
                window.selectPoint("a")
                val bar = window.find("review-bounds-bar") as ReviewBoundsBar
                assertEquals(listOf(11_000L, 12_000L), window.shotMarksForTest.map { it.timeMs })
                // During the drag, the start goes after the serve: the serve mark goes away at once
                bar.dragForTest(bar.xForTest(10_000), bar.xForTest(11_500), release = false)
                assertEquals(listOf(12_000L), window.shotMarksForTest.map { it.timeMs })
                assertTrue(window.courtShown)
                // The release keeps the new start
                bar.dragForTest(bar.xForTest(11_500), bar.xForTest(11_500))
                assertEquals(listOf(12_000L), window.shotMarksForTest.map { it.timeMs })
                // A longer point picks up the serve again
                bar.dragForTest(bar.xForTest(11_500), bar.xForTest(10_000))
                assertEquals(listOf(11_000L, 12_000L), window.shotMarksForTest.map { it.timeMs })
            }
        }
    }

    @Test
    fun `the ball and its bounces show on the video of an Advanced result, B hides them, and a run with no ball data has the button off`() {
        val area = java.awt.geom.Rectangle2D.Double(0.0, 0.0, 1280.0, 720.0)
        val data = org.litvin.autodetect.DetectOverlayData(
            ball = listOf(listOf(11.5, 900.0, 500.0), listOf(11.55, 910.0, 520.0)),
            events = listOf(org.litvin.autodetect.OverlayEvent(t = 11.6, kind = "bounce", px = listOf(920.0, 540.0), court = listOf(1.0, 4.0))),
        )
        fun writeBall(dir: File) =
            org.litvin.autodetect.DetectJson.mapper.writeValue(File(File(dir, org.litvin.autodetect.DetectImport.FOLDER), "overlay-1.json"), data)
        advancedProject("advanced") { dir, points ->
            // No overlay file: the button shows, it is off, and its tooltip says why
            advancedReview(points, dir, paid = true) {
                window.selectPoint("a")
                assertEquals(true to false, window.ballButtonForTest.let { it.first to it.second })
                assertEquals(tr("detect.review.ballMissingTip"), window.ballButtonForTest.third)
                assertEquals(false, window.ballShown)
            }
            writeBall(dir)
            advancedReview(points, dir, paid = true) {
                window.selectPoint("a")
                window.readBallNowForTest()
                assertTrue(window.ballShown)
                assertEquals(true to true, window.ballButtonForTest.let { it.first to it.second })
                player.seek(11_700)
                val with = player.overlay!!.assEvents(area).size
                key("B")
                assertEquals(false, window.ballShown)
                assertTrue(player.overlay!!.assEvents(area).size < with)
                key("B")
                assertTrue(window.ballShown)
            }
        }
        // A Basic result has no "Near end" line: no button and no ball
        advancedProject("basic") { dir, points ->
            writeBall(dir)
            advancedReview(points, dir, paid = true) {
                window.selectPoint("a")
                window.readBallNowForTest()
                assertEquals(false, window.ballShown)
            }
        }
    }

    @Test
    fun `step 5 - only the lab tools show the Expert texts and the note of an Advanced point`() {
        advancedProject("advanced") { dir, points ->
            advancedReview(points, dir, paid = true) {
                window.selectPoint("a")
                assertEquals(null, window.expertTextForTest)
            }
            advancedReview(points, dir, paid = true, labTools = true) {
                window.selectPoint("a")
                assertTrue(window.expertTextForTest!!.isNotBlank())
                window.typeNoteForTest("the return was out")
                assertEquals("the return was out", host.notes["a"])
                window.selectPoint("d")                                                  // no detection: no Expert parts
                assertEquals(null, window.expertTextForTest)
            }
        }
        advancedProject("basic") { dir, points ->
            advancedReview(points, dir, paid = true, labTools = true) {
                window.selectPoint("a")
                assertEquals(null, window.expertTextForTest)
            }
        }
    }

    @Test
    fun `step 5 - a Basic result in the paid app, and the free app, show the review of 2_1_0 and keep the advanced data`() {
        advancedProject("basic") { dir, points ->
            advancedReview(points, dir, paid = true) {
                assertEquals(listOf<AdvancedReview.Sure?>(null, null, null, null), window.rowSure)
                assertEquals(null, window.notSureText)
                window.selectPoint("b")
                assertEquals(null, window.advancedLineForTest)
                assertTrue(tr("points.serve.second") !in window.chipTextsForTest)
            }
        }
        advancedProject("advanced") { dir, points ->
            val folder = File(dir, org.litvin.autodetect.DetectImport.FOLDER)
            val before = folder.listFiles()!!.filter { it.name.startsWith("result-") || it.name.startsWith("import-") }.associate { it.name to it.readBytes().toList() }
            advancedReview(points, dir, paid = false) {
                assertEquals(listOf<AdvancedReview.Sure?>(null, null, null, null), window.rowSure)
                window.selectPoint("a")
                assertEquals(null, window.advancedLineForTest)
                assertEquals(null, window.notSureText)
                window.toggleNotSure()                                                   // nothing to filter
                assertEquals(false, window.notSureOnly)
                key("R")
                key("R")
            }
            assertEquals(before, before.keys.associateWith { File(folder, it).readBytes().toList() })
        }
    }

    @Test
    fun `B-83 - a deep search find is a possible point with no duplicate, and its point gets the sure serve`() {
        org.litvin.autodetect.GapItems.enabled = false                                       // as in the release
        val dir = Files.createTempDirectory("deep-candidates").toFile()
        try {
            val points = ('a'..'d').mapIndexed { i, c -> rough(c.toString(), 10_000 + i * 20_000) }
            val rows = points.indices.map { org.litvin.autodetect.DetectedRally(start = 10.0 + it * 20, end = 20.0 + it * 20) }
            // The curve rises for 5 s at 42 s: the R1 candidate of the gap 40-50 s
            val prob = MutableList<Double?>(100) { 0.0 }
            (42..46).forEach { prob[it] = 0.2 }
            val finds = listOf(
                org.litvin.autodetect.DeepFind(toss = 25.0, end = 29.0, serverNear = true, serveSide = "deuce", serveSure = true),
                org.litvin.autodetect.DeepFind(toss = 33.0, end = 38.0),                  // in the row of b: no row
                // the toss of the R1 row 42-47 s (S5 joins them): the R1 row gets its serve
                org.litvin.autodetect.DeepFind(toss = 43.0, end = 48.0, serverNear = false, serveSide = "ad", serveSure = true, r1Start = 42.0, r1End = 47.0),
            )
            val folder = File(dir, org.litvin.autodetect.DetectImport.FOLDER).apply { mkdirs() }
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "result-1.json"),
                org.litvin.autodetect.DetectResult(
                    settings = mapOf("level" to "basic", "mode" to "rough"), rallies = rows,
                    curve = org.litvin.autodetect.ResultCurve(1.0, listOf(org.litvin.autodetect.CurvePart(0, prob))),
                    deepSearch = org.litvin.autodetect.DeepSearchRecord(ran = true, engine = "fake", gaps = 4, finds = finds),
                ),
            )
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "import-1.json"),
                org.litvin.autodetect.ImportRecord(
                    "2026-12-22T10:00:00", "result-1.json", org.litvin.autodetect.DetectSettings(),
                    rows.indices.map { org.litvin.autodetect.ImportRow(it, pointId = points[it].id) },
                ),
            )
            var made: PointV1? = null
            var made2: PointV1? = null
            withScoring(points) { scoring ->
                review(points, dir, labelMode = false, setup = { this.scoring = scoring }) {
                    // the find at 43 s is of the R1 candidate, the find at 33 s in the row of b: only the find at 25 s
                    assertEquals(listOf("cand:deep:25000", "cand:curve:42000"), window.removedIds)
                    // the deep search input has the R1 rows of this first open (one rule, S5)
                    val runRows = rows.map { org.litvin.autodetect.rough.RoughRows.Row(it.start, it.end, 0.5) }
                    assertEquals(listOf(42.0..47.0), org.litvin.autodetect.rough.RoughDeepStage.r1Rows(runRows, runRows,
                        org.litvin.autodetect.ResultCurve(1.0, listOf(org.litvin.autodetect.CurvePart(0, prob)))))
                    val row = (0 until list.model.size).first { list.model.getElementAt(it).toString().startsWith("RemovedItem") }
                    // the start: the toss - 0.56 s (24.44 s), the end of the find (29 s)
                    assertEquals(listOf(tr("detect.review.candidate.deep.why")), window.reasonsForTest(row))
                    list.selectedIndex = 0
                    key("G")                                                              // G goes to the possible point
                    key("R")                                                              // R makes it a point
                    val added = host.points().single { it.id !in points.map(PointV1::id) }.also { made = it }
                    assertEquals(24_440 to 29_000, added.startMs to added.endMs)
                    assertEquals(true, added.auto?.checked)
                    assertEquals(listOf("cand:curve:42000"), window.removedIds)
                    // the point has the sure server end and serve side of the find
                    val rally = org.litvin.autodetect.DetectImport.detectionsOfRecords(dir).getValue(added.id).rally
                    assertEquals(Triple(true, "deuce", true), Triple(rally.serverNear, rally.serveSide, rally.serveSure))
                    key("G")                                                              // the R1 row
                    key("R")
                    val r1 = host.points().single { it.id !in points.map(PointV1::id) && it.id != added.id }
                    // the R1 row starts before its find (43 s - 0.56 s), so it keeps its start
                    assertEquals(42_000 to 47_000, r1.startMs to r1.endMs)
                    val joined = org.litvin.autodetect.DetectImport.detectionsOfRecords(dir).getValue(r1.id).rally
                    assertEquals(false to "ad", joined.serverNear to joined.serveSide)
                    // the local record keeps the source of each possible point (not sent)
                    assertEquals(mapOf(added.id to org.litvin.autodetect.DeclinedPoint.SOURCE_DEEP, r1.id to org.litvin.autodetect.DeclinedPoint.SOURCE_CURVE_DEEP),
                        org.litvin.autodetect.DetectDeclined.read(dir).filter { it.addedId != null }.associate { it.addedId!! to it.source })
                    made2 = r1
                }
            }
            val all = (points + made!! + made2!!).sortedBy { it.startMs }
            withScoring(all) { scoring ->
                review(all, dir, labelMode = false, setup = { this.scoring = scoring }) {
                    assertEquals(emptyList<String>(), window.removedIds)                 // the decisions stay
                }
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `step 4 - an accepted possible point of an Advanced result gets its winner and its near player, and the record keeps its id`() {
        org.litvin.autodetect.GapItems.enabled = false                                       // as in the release
        val paid = System.getProperty(org.litvin.shared.util.Edition.PROPERTY)
        System.setProperty(org.litvin.shared.util.Edition.PROPERTY, "true")
        val dir = Files.createTempDirectory("advanced-possible").toFile()
        try {
            val points = ('a'..'d').mapIndexed { i, c -> rough(c.toString(), 10_000 + i * 20_000) }
            val rows = points.indices.map { org.litvin.autodetect.DetectedRally(start = 10.0 + it * 20, end = 20.0 + it * 20) }
            val finds = listOf(org.litvin.autodetect.DeepFind(toss = 25.0, end = 29.0, serverNear = true, serveSide = "deuce", serveSure = true))
            // The Advanced values of the possible point (made-up): player 2 wins, player 1 is at the near end
            val possible = org.litvin.autodetect.DetectedRally(
                id = "cand:deep:25000", start = 24.44, end = 29.0, winner = "P2", confidence = 0.9, p1Near = true,
                serverNear = true, serveSide = "deuce",
            )
            val folder = File(dir, org.litvin.autodetect.DetectImport.FOLDER).apply { mkdirs() }
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "result-1.json"),
                org.litvin.autodetect.DetectResult(
                    settings = mapOf("level" to "advanced"), rallies = rows, possible = listOf(possible),
                    curve = org.litvin.autodetect.ResultCurve(1.0, listOf(org.litvin.autodetect.CurvePart(0, List<Double?>(100) { 0.0 }))),
                    deepSearch = org.litvin.autodetect.DeepSearchRecord(ran = true, engine = "fake", gaps = 4, finds = finds),
                ),
            )
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "import-1.json"),
                org.litvin.autodetect.ImportRecord(
                    "2026-12-29T10:00:00", "result-1.json", org.litvin.autodetect.DetectSettings(),
                    rows.indices.map { org.litvin.autodetect.ImportRow(it, pointId = points[it].id) },
                ),
            )
            withScoring(points) { scoring ->
                review(points, dir, labelMode = false, setup = { this.scoring = scoring }) {
                    assertEquals(listOf("cand:deep:25000"), window.removedIds)
                    list.selectedIndex = 0
                    key("G")
                    key("R")
                    val added = host.points().single { it.id !in points.map(PointV1::id) }
                    assertEquals(Outcome.P2, host.winners[added.id])
                    assertEquals(90, added.auto?.winnerPercent)
                    assertEquals(1, added.auto?.nearPlayer)
                    assertEquals(true, added.auto?.checked)
                    val record = org.litvin.autodetect.DetectDeclined.read(dir).single { it.addedId == added.id }
                    assertEquals("cand:deep:25000", record.candidateId)
                    val detection = org.litvin.autodetect.DetectImport.detectionsOfRecords(dir).getValue(added.id)
                    assertEquals(org.litvin.autodetect.DetectLevel.ADVANCED, detection.level)
                    assertEquals("P2", detection.rally.winner)
                }
            }
        } finally {
            dir.deleteRecursively()
            if (paid == null) System.clearProperty(org.litvin.shared.util.Edition.PROPERTY) else System.setProperty(org.litvin.shared.util.Edition.PROPERTY, paid)
        }
    }

    /**
     * The first-server question at point 1 of 3 games of 4 points, the answer [answer], with the server marks [marks] in
     * the score before it: the servers of the first point of each game, and the server marks after the answer.
     */
    private fun answerFirstServer(answer: Int, marks: Map<String, Outcome> = emptyMap()): Pair<List<Int?>, Map<String, Outcome>> {
        val dir = Files.createTempDirectory("ends-answer").toFile()
        try {
            val points = ('a'..'l').mapIndexed { i, c -> rough(c.toString(), 10_000 + i * 20_000) }
            val folder = File(dir, org.litvin.autodetect.DetectImport.FOLDER).apply { mkdirs() }
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "result-1.json"),
                org.litvin.autodetect.DetectResult(
                    settings = mapOf("level" to "basic", "mode" to "rough"),
                    rallies = listOf(org.litvin.autodetect.DetectedRally(start = 10.0, end = 20.0, serverNear = true, serveSide = "deuce", serveSure = true)),
                ),
            )
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "import-1.json"),
                org.litvin.autodetect.ImportRecord("2026-12-14T10:00:00", "result-1.json", org.litvin.autodetect.DetectSettings(), listOf(org.litvin.autodetect.ImportRow(0, pointId = "a"))),
            )
            var servers: List<Int?> = emptyList()
            var saved: Map<String, Outcome> = emptyMap()
            withScoringDir(points, ScoreV1(scoreSettingsReviewed = true, serverMarks = marks)) { scoring, scoreDir ->
                review(points, dir, labelMode = false, setup = { this.scoring = scoring }) {
                    assertEquals("a", window.endsAskId)
                    click("review-ends-p$answer")
                    assertNull(window.endsAskId)
                    repeat(points.size) { listOf("Q", "R").forEach(::key) }           // Anna wins each point: 3 games
                    servers = listOf("a", "e", "i").map { host.serverOf(it) }
                }
                saved = ScoreIO.readForProjectDir(scoreDir.path).serverMarks
            }
            return servers to saved
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `the answer to the first-server question sets the player that the user picks (window check m1016)`() {
        // Before the fix, the answer toggled the server of the score; with no server mark that always gave player 1
        assertEquals(listOf(1, 2, 1), answerFirstServer(1).first)
        assertEquals(listOf(2, 1, 2), answerFirstServer(2).first)
        assertEquals(listOf<Int?>(2, 1, 2) to mapOf("a" to Outcome.P2), answerFirstServer(2))
    }

    /**
     * The run of [points] in [dir]: the rows [rows] (the index of the point and its serve read). [EndsRecord] [ends]
     * when it is not null.
     */
    private fun writeRun(dir: File, points: List<PointV1>, rows: List<Pair<Int, org.litvin.autodetect.DetectedRally>>, ends: org.litvin.autodetect.EndsRecord? = null) {
        val folder = File(dir, org.litvin.autodetect.DetectImport.FOLDER).apply { mkdirs() }
        val rallies = rows.map { (i, r) -> r.copy(start = points[i].startMs / 1000.0, end = points[i].endMs / 1000.0) }
        org.litvin.autodetect.DetectJson.mapper.writeValue(
            File(folder, "result-1.json"),
            org.litvin.autodetect.DetectResult(settings = mapOf("level" to "basic", "mode" to "rough"), rallies = rallies),
        )
        org.litvin.autodetect.DetectJson.mapper.writeValue(
            File(folder, "import-1.json"),
            org.litvin.autodetect.ImportRecord(
                "2026-12-18T10:00:00", "result-1.json", org.litvin.autodetect.DetectSettings(),
                rows.mapIndexed { k, (i, _) -> org.litvin.autodetect.ImportRow(k, pointId = points[i].id) },
            ),
        )
        ends?.let { org.litvin.autodetect.EndsRecord.write(dir, it) }
    }

    private fun unsure(near: Boolean = true) = org.litvin.autodetect.DetectedRally(serverNear = near, serveSide = "deuce", serveSure = false)

    private fun sure(near: Boolean) = org.litvin.autodetect.DetectedRally(serverNear = near, serveSide = "deuce", serveSure = true)

    @Test
    fun `with no sure serve read the review asks who serves at the first point, and the answer stays after a reload (Set 3)`() {
        val dir = Files.createTempDirectory("ends-no-sure").toFile()
        try {
            val points = ('a'..'l').mapIndexed { i, c -> rough(c.toString(), 10_000 + i * 20_000) }
            writeRun(dir, points, points.indices.map { it to unsure() })
            withScoringDir(points) { scoring, scoreDir ->
                review(points, dir, labelMode = false, setup = { this.scoring = scoring }) {
                    assertEquals("a", window.endsAskId)
                    assertEquals(tr("review.ends.askWhyScore"), (window.find("review-ends-ask-why") as org.litvin.ui.commons.WrapText).text)
                    click("review-ends-p2")
                    assertNull(window.endsAskId)
                    assertEquals(2, host.serverOf("a"))
                }
                assertEquals(mapOf("a" to Outcome.P2), ScoreIO.readForProjectDir(scoreDir.path).serverMarks)
                review(points, dir, labelMode = false, setup = { this.scoring = scoring }) {
                    assertNull(window.endsAskId)                                         // no question after a reload
                    assertNull(window.endsWarningId)                                     // no sure read: no check across games
                }
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `with sure serve reads later in the match the question is at the first point, and the ends check uses the answer`() {
        val dir = Files.createTempDirectory("ends-later-sure").toFile()
        try {
            // 3 games of 4 points. The run is not sure at point 1; it sees Bea near in game 2 (e) and Anna near in game 3
            // (i). Anna serves game 1, so by the rules she serves game 3 from the far end: a warning at i.
            val points = ('a'..'l').mapIndexed { i, c -> rough(c.toString(), 10_000 + i * 20_000) }
            writeRun(dir, points, listOf(0 to unsure(), 4 to sure(near = true), 8 to sure(near = true)))
            withScoring(points) { scoring ->
                review(points, dir, labelMode = false, setup = { this.scoring = scoring }) {
                    assertEquals("a", window.endsAskId)
                    assertEquals(tr("review.ends.askWhyBoth"), (window.find("review-ends-ask-why") as org.litvin.ui.commons.WrapText).text)
                    click("review-ends-p1")
                    assertNull(window.endsAskId)
                    repeat(points.size) { listOf("Q", "R").forEach(::key) }           // Anna wins each point
                    assertEquals("i", window.endsWarningId)
                }
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `an answer of before at a later point stays, and a server mark in the score asks no question (Set 2)`() {
        val dir = Files.createTempDirectory("ends-old-answer").toFile()
        try {
            val points = ('a'..'l').mapIndexed { i, c -> rough(c.toString(), 10_000 + i * 20_000) }
            writeRun(dir, points, listOf(0 to unsure(), 4 to sure(near = true)), org.litvin.autodetect.EndsRecord(firstPoint = "e", firstServer = 1))
            withScoring(points) { scoring ->
                review(points, dir, labelMode = false, setup = { this.scoring = scoring }) {
                    assertNull(window.endsAskId)
                }
            }
            org.litvin.autodetect.EndsRecord.write(dir, org.litvin.autodetect.EndsRecord())
            withScoringDir(points, ScoreV1(scoreSettingsReviewed = true, serverMarks = mapOf("i" to Outcome.P1))) { scoring, _ ->
                review(points, dir, labelMode = false, setup = { this.scoring = scoring }) {
                    assertNull(window.endsAskId)                                         // the score knows the server
                }
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `the first-server question turns on the check across games, and They stayed on their ends switches the rule (items 33-34)`() {
        val dir = Files.createTempDirectory("ends-check").toFile()
        try {
            // 3 games of 4 points; the run sees the first point of each game. By the rules Anna (the first server) is near
            // in game 1, the players change ends after game 1, so Anna serves game 3 from the far end. The players did
            // not change ends: the run sees her near in game 3.
            val points = ('a'..'l').mapIndexed { i, c -> rough(c.toString(), 10_000 + i * 20_000) }
            val seen = listOf(0 to true, 4 to true, 8 to true).map { (i, near) ->
                i to org.litvin.autodetect.DetectedRally(
                    start = 10.0 + i * 20, end = 20.0 + i * 20, serverNear = near, serveSide = "deuce", serveSure = true,
                )
            }
            val folder = File(dir, org.litvin.autodetect.DetectImport.FOLDER).apply { mkdirs() }
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "result-1.json"),
                org.litvin.autodetect.DetectResult(settings = mapOf("level" to "basic", "mode" to "rough"), rallies = seen.map { it.second }),
            )
            org.litvin.autodetect.DetectJson.mapper.writeValue(
                File(folder, "import-1.json"),
                org.litvin.autodetect.ImportRecord(
                    "2026-12-13T10:00:00", "result-1.json", org.litvin.autodetect.DetectSettings(),
                    seen.mapIndexed { k, (i, _) -> org.litvin.autodetect.ImportRow(k, pointId = points[i].id) },
                ),
            )
            withScoring(points) { scoring ->
                review(points, dir, labelMode = false, setup = { this.scoring = scoring }) {
                    assertEquals("a", window.endsAskId)
                    assertTrue(shown("review-ends-ask"))
                    click("review-ends-p1")                                           // Anna serves at point 1
                    assertNull(window.endsAskId)
                    assertFalse(shown("review-ends-ask"))
                    assertEquals(1, host.serverOf("a"))
                    repeat(points.size) { listOf("Q", "R").forEach(::key) }           // Anna wins each point
                    assertEquals("i", window.endsWarningId)                          // game 3: the server is not at the far end
                    assertTrue("i" in window.gameWarningIds)
                    list.selectedIndex = (0 until list.model.size).first { list.model.getElementAt(it).toString().contains("id=i") }
                    assertTrue(shown("review-ends-answers"))
                    // The facts (the user, 2026-12-17): the server is at the near end at i; by the score Anna serves there at the far end
                    (window.find("review-game-warning") as JLabel).text.let {
                        assertTrue(it.contains("The server is detected at the near end, but according to the score, Anna should serve from the far end."), it)
                    }
                    // Dismiss (the user, 2026-12-17): the ends of game 3 in the video are right from here on; Ctrl+Z undoes it
                    click("review-ends-dismiss")
                    assertNull(window.endsWarningId)
                    assertFalse("i" in window.gameWarningIds)
                    window.undoLast()
                    assertEquals("i", window.endsWarningId)
                    click("review-ends-dismiss")
                    assertNull(window.endsWarningId)
                }
            }
            val record = org.litvin.autodetect.EndsRecord.read(dir)
            assertEquals(
                listOf("a", 1, listOf(org.litvin.autodetect.EndsSwitch("i", 2, changes = true)), listOf("i")),
                listOf(record.firstPoint, record.firstServer, record.switches, record.dismissed),
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    private companion object {
        /** A point of a Rough run: a rally with no winner and no near end. */
        fun rough(id: String, startMs: Int) = PointV1(id = id, startMs = startMs, endMs = startMs + 10_000, auto = AutoMarkV1(AutoKind.RALLY, null, false))
    }

    @Test
    fun `the racket of the server is white on a dark player color and dark on a light player color`() {
        assertEquals(org.litvin.ui.commons.Palette.PURE_WHITE, serverInk(java.awt.Color(0xC62828)))
        assertEquals(org.litvin.ui.commons.Palette.PURE_WHITE, serverInk(java.awt.Color(0x1565C0)))
        assertEquals(org.litvin.ui.commons.Palette.ON_LIGHT, serverInk(java.awt.Color(0xFFD54F)))
        assertEquals(org.litvin.ui.commons.Palette.ON_LIGHT, serverInk(java.awt.Color(0xB2FF59)))
    }
}

private fun Container.find(name: String): Component? {
    for (child in components) {
        if (child.name == name) return child
        if (child is Container) child.find(name)?.let { return it }
    }
    return null
}
