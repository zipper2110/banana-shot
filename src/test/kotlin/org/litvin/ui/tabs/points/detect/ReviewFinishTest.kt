package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Assumptions.assumeFalse
import org.litvin.adjustments.AdjustmentsV1
import org.litvin.analytics.Analytics
import org.litvin.analytics.AnalyticsEvent
import org.litvin.analytics.DisabledAnalytics
import org.litvin.analytics.RecordingAnalytics
import org.litvin.autodetect.CurvePart
import org.litvin.autodetect.DeclinedPoint
import org.litvin.autodetect.DeepFind
import org.litvin.autodetect.DeepSearchRecord
import org.litvin.autodetect.DetectDeclined
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectJson
import org.litvin.autodetect.DetectResult
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.DetectedRally
import org.litvin.autodetect.ImportRecord
import org.litvin.autodetect.ImportRow
import org.litvin.autodetect.ResultCurve
import org.litvin.i18n.tr
import org.litvin.media.MediaScreen
import org.litvin.media.SwingMediaPlayer
import org.litvin.points.AutoKind
import org.litvin.points.AutoMarkV1
import org.litvin.points.PointV1
import org.litvin.scoring.Outcome
import org.litvin.ui.commons.UiButton
import org.litvin.ui.commons.WrapText
import org.litvin.ui.flow.fakes.FakeMediaPlayer
import org.litvin.ui.tabs.points.ui.ScorePlayers
import java.awt.Component
import java.awt.Container
import java.awt.GraphicsEnvironment
import java.awt.event.ActionEvent
import java.io.File
import java.nio.file.Files
import javax.swing.AbstractButton
import javax.swing.JComponent
import javax.swing.JDialog
import javax.swing.JLabel
import javax.swing.KeyStroke
import javax.swing.SwingUtilities
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The end of the review (the user, 2026-12-27; design/review-finish): after the last point, a user who is happy with the
 * points can finish the review and leave the possible points.
 */
class ReviewFinishTest {
    private lateinit var dir: File

    @BeforeTest
    fun setUp() {
        dir = Files.createTempDirectory("review-finish").toFile()
    }

    @AfterTest
    fun tearDown() {
        dir.deleteRecursively()
    }

    private class Host(var list: List<PointV1>) : ReviewPoints {
        override val players = ScorePlayers("Anna", "Bea")
        val winners = HashMap<String, Outcome>()
        var marks: Map<String, ReviewGameMarks.Mark> = emptyMap()
        var servers: Map<String, Int> = emptyMap()
        var layers = emptySet<String>()
        override fun points() = list.sortedBy { it.startMs }
        override fun winnerOf(pointId: String) = winners[pointId] ?: Outcome.NONE
        override fun winnerSet(pointId: String) = winners[pointId]
        override fun gameMarks() = marks
        override fun serverOf(pointId: String) = servers[pointId]
        override fun gamePlaces() = if (servers.isEmpty()) emptyMap() else list.associate { it.id to ReviewGameMarks.Place(0) }
        override fun setBounds(pointId: String, startMs: Long, endMs: Long) = true
        override fun deletePoint(pointId: String) {
            list = list.filter { it.id != pointId }
        }
        override fun restorePoint(point: PointV1, winner: Outcome): Boolean {
            list = list + point
            return true
        }
        override fun addPoint(startMs: Long, endMs: Long): String {
            list = list + PointV1(id = "new", startMs = startMs.toInt(), endMs = endMs.toInt())
            return "new"
        }
        override fun markChecked(pointIds: Collection<String>) {
            list = list.map { if (it.id in pointIds) it.copy(auto = it.auto?.copy(checked = true)) else it }
        }
        override fun overlayLayers() = layers
        override fun setOverlayLayers(layers: Set<String>) {
            this.layers = layers
        }
    }

    /** The fake player with a video of 10 minutes. */
    private class LongVideo : SwingMediaPlayer by FakeMediaPlayer(MediaScreen.REPLAY_EDITOR) {
        override fun totalDurationMs() = 600_000L
    }

    /** One opened review. Each call runs in its own event, so the window at the end of the review can come after it. */
    private inner class Opened(val host: Host, analytics: Analytics = DisabledAnalytics, labelMode: Boolean = false) {
        val asked = ArrayList<ReviewFinishFacts>()
        var answer = ReviewFinishChoice.CHECK
        var closedCalls = 0
        lateinit var window: RoughReview

        init {
            edt {
                window = RoughReview(LongVideo(), File("video.mp4"), AdjustmentsV1(), host, null, dir, labelMode, analytics) { closedCalls++ }
                window.finishAsk = ReviewFinishAsk { _, facts -> asked += facts; answer }
            }
        }

        /** Runs [block], and then the events that it sent. */
        fun <T> edt(block: () -> T): T {
            var result: T? = null
            SwingUtilities.invokeAndWait { result = block() }
            repeat(3) { SwingUtilities.invokeAndWait { } }
            @Suppress("UNCHECKED_CAST")
            return result as T
        }

        fun key(key: String) = edt { window.actionMap.get("review.$key").actionPerformed(null) }
        fun click(name: String) = edt { (window.find(name) as AbstractButton).doClick() }
        fun shown(name: String) = edt { window.find(name)?.isVisible == true }
        fun text(name: String): String = edt { window.find(name).let { (it as? AbstractButton)?.text ?: (it as JLabel).text } }
        fun chip() = edt { window.chipTextsForTest.firstOrNull().orEmpty() }
        fun close() = edt { window.close() }
    }

    private fun point(id: String, second: Int, checked: Boolean = false) =
        PointV1(id = id, startMs = second * 1000, endMs = second * 1000 + 10_000, auto = AutoMarkV1(AutoKind.RALLY, null, checked))

    /** The project of a run with the points a (20 s) and b (120 s), and possible points at [finds] (seconds). */
    private fun host(vararg finds: Double, checked: Boolean = false): Host {
        val points = listOf(point("a", 20, checked), point("b", 120, checked))
        val rows = points.map { DetectedRally(start = it.startMs / 1000.0, end = it.endMs / 1000.0) }
        val folder = File(dir, DetectImport.FOLDER).apply { mkdirs() }
        DetectJson.mapper.writeValue(
            File(folder, "result-1.json"),
            DetectResult(
                settings = mapOf("level" to "basic", "mode" to "rough"), rallies = rows,
                curve = ResultCurve(1.0, listOf(CurvePart(0, List<Double?>(200) { 0.0 }))),
                deepSearch = DeepSearchRecord(ran = true, engine = "fake", gaps = 3, finds = finds.map { DeepFind(toss = it, end = it + 5) }),
            ),
        )
        DetectJson.mapper.writeValue(
            File(folder, "import-1.json"),
            ImportRecord("2026-12-27T10:00:00", "result-1.json", DetectSettings(), rows.indices.map { ImportRow(it, pointId = points[it].id) }, existingPointIds = emptyList()),
        )
        return Host(points)
    }

    private fun candidateChip() = tr("detect.review.tag.candidate")

    @Test
    fun `after the last point, the window asks one time, and Check possible points goes to the first possible point`() {
        val host = host(50.0, 80.0)
        val review = Opened(host)
        review.key("ENTER")
        assertEquals(emptyList(), review.asked)                                // b is still open
        assertTrue(review.shown("review-accept"))
        assertFalse(review.shown("review-finish"))
        review.key("ENTER")                                                    // Enter accepts the last point
        // No winner is set, so the window tells no score
        assertEquals(listOf(ReviewFinishFacts(points = 2, possible = 2, warnings = 0, score = null)), review.asked)
        assertEquals(0, review.closedCalls)
        assertTrue(review.chip().startsWith(candidateChip()), review.chip())
        assertEquals(review.window.removedIds.first(), review.edt { review.window.selectedRowForTest })
        // "Finish review" is in the place of "Accept, next", with its note
        assertTrue(review.shown("review-finish"))
        assertTrue(review.shown("review-finish-note"))
        assertFalse(review.shown("review-accept"))
        // Also when a point is selected. Enter there does not finish the review
        review.edt { review.window.selectPoint("a") }
        assertTrue(review.shown("review-finish"))
        assertTrue(review.shown("review-delete"))
        review.key("ENTER")
        assertEquals(0, review.closedCalls)
        // A point is open again: "Finish review" goes away until the point is reviewed. The window does not show again
        review.edt {
            host.list = host.list.map { if (it.id == "b") it.copy(auto = it.auto?.copy(checked = false)) else it }
            review.window.pointsChanged()
            review.window.selectPoint("b")
        }
        assertFalse(review.shown("review-finish"))
        assertTrue(review.shown("review-accept"))
        review.key("R")
        assertTrue(review.shown("review-finish"))
        assertEquals(1, review.asked.size)
        review.click("review-finish")
        assertEquals(1, review.closedCalls)
        assertTrue(review.window.closedDone)
    }

    @Test
    fun `with no open possible point, the review closes by itself with no window`() {
        val review = Opened(host())
        review.key("R")
        review.key("R")
        assertEquals(1, review.closedCalls)
        assertTrue(review.window.closedDone)
        assertEquals(emptyList(), review.asked)
    }

    @Test
    fun `the review closes by itself after the answer for the last possible point`() {
        val review = Opened(host(50.0))
        review.key("R")
        review.key("R")
        assertEquals(1, review.asked.size)
        review.key("DELETE")                                                   // Not a point
        assertEquals(1, review.closedCalls)
        assertTrue(review.window.closedDone)
    }

    @Test
    fun `a hand-added point hides Finish review until the user accepts it`() {
        // The new point is from 35 s to 115 s; the possible point is after b
        val review = Opened(host(150.0))
        review.key("R")
        review.key("R")
        review.edt { review.window.selectPoint("a") }
        review.key("N")
        assertEquals("new", review.edt { review.window.selectedPointId })
        assertFalse(review.shown("review-finish"))
        assertTrue(review.shown("review-accept"))
        review.key("R")
        assertTrue(review.shown("review-finish"))
        assertEquals(1, review.asked.size)
        review.close()
    }

    @Test
    fun `a hand-added point over the last possible point closes the review only when the user accepts it`() {
        val review = Opened(host(50.0))
        review.key("R")
        review.key("R")
        review.edt { review.window.selectPoint("a") }
        review.key("N")                                                        // the new point covers the possible point
        assertEquals(emptyList(), review.window.removedIds)
        assertEquals(0, review.closedCalls)                                    // the user corrects its start and end
        assertTrue(review.shown("review-accept"))
        review.key("R")
        assertEquals(1, review.closedCalls)
        assertTrue(review.window.closedDone)
    }

    @Test
    fun `with the list hidden, Finish review and the answers of the possible point are under the video`() {
        val review = Opened(host(50.0, 80.0).apply { layers = setOf(RoughReview.SIDE_COLLAPSED) })
        assertFalse(review.shown("review-dock-row-add"))
        review.key("R")
        review.key("R")
        assertEquals(1, review.asked.size)
        assertTrue(review.edt { review.window.sideCollapsed })
        fun inDock(name: String) = review.edt { generateSequence(review.window.find(name)) { it.parent }.any { it.name == "review-dock" } }
        listOf("review-finish", "review-dock-finish-note", "review-dock-row-add", "review-dock-row-close").forEach {
            assertTrue(inDock(it), it)
            assertTrue(review.shown(it), it)
        }
        assertEquals("All 2 points are reviewed · 2 possible points to check", review.text("review-dock-count"))
        assertEquals(tr("detect.review.candidate.add"), review.text("review-dock-row-add"))
        assertEquals(tr("detect.review.candidate.close"), review.text("review-dock-row-close"))
        review.click("review-dock-row-close")
        assertEquals(1, review.window.removedIds.size)
        // The list shows again: the button goes back to it
        review.edt { review.window.setSideCollapsed(false) }
        assertFalse(inDock("review-finish"))
        assertTrue(review.shown("review-finish"))
        assertFalse(review.shown("review-dock-row-add"))
        review.click("review-finish")
        assertEquals(1, review.closedCalls)
    }

    @Test
    fun `Finish review counts as a finished review, and the next open shows the possible points and does not close`() {
        val host = host(50.0)
        // A row that a rule of the run removed is open too: it blocked "finished" before
        DetectDeclined.addAll(dir, listOf(DeclinedPoint(
            pointId = "r1", pointStartMs = 80_000, pointEndMs = 85_000, kind = "RALLY", rallyStart = 80.0, rallyEnd = 85.0,
            reason = "fault", removedBy = DeclinedPoint.REMOVED_BY_RULE,
        )))
        val analytics = RecordingAnalytics()
        fun dones() = analytics.events.filterIsInstance<AnalyticsEvent.DetectReviewDone>()
        fun lefts() = analytics.events.filterIsInstance<AnalyticsEvent.DetectReviewLeft>()
        val review = Opened(host, analytics)
        review.answer = ReviewFinishChoice.FINISH
        review.key("R")
        review.key("R")
        assertEquals(2, review.asked.single().possible)
        assertEquals(1, review.closedCalls)
        assertTrue(review.window.closedDone)
        // The open rows are not in the numbers
        assertEquals(100.0 to 0.0, dones().single().let { it.keptPercent to it.backPercent })
        assertEquals(emptyList(), lefts())
        assertEquals(true, DetectDeclined.read(dir).single().openRemoved)
        // The next open: the rows are there, the review stays open, and the user can finish again
        val again = Opened(host, analytics)
        assertEquals(2, again.window.removedIds.size)
        assertEquals(0, again.closedCalls)
        assertEquals(emptyList(), again.asked)
        assertTrue(again.shown("review-finish"))
        again.key("ESCAPE")
        assertEquals(1, dones().size)
        assertEquals(emptyList(), lefts())
        val third = Opened(host, analytics)
        third.click("review-finish")
        assertTrue(third.window.closedDone)
        assertEquals(1, dones().size)
    }

    @Test
    fun `a review that the user leaves with an open removed point does not count as finished`() {
        val host = host()
        DetectDeclined.addAll(dir, listOf(DeclinedPoint(
            pointId = "r1", pointStartMs = 80_000, pointEndMs = 85_000, kind = "RALLY", rallyStart = 80.0, rallyEnd = 85.0,
            reason = "fault", removedBy = DeclinedPoint.REMOVED_BY_RULE,
        )))
        val analytics = RecordingAnalytics()
        val review = Opened(host, analytics)
        review.key("R")
        review.key("R")
        review.key("ESCAPE")
        assertEquals(emptyList(), analytics.events.filterIsInstance<AnalyticsEvent.DetectReviewDone>())
        assertEquals(1, analytics.events.filterIsInstance<AnalyticsEvent.DetectReviewLeft>().size)
    }

    @Test
    fun `the window tells the score only when the check of the score saw all points, and it counts the warnings`() {
        fun facts(setup: Host.() -> Unit): ReviewFinishFacts {
            val review = Opened(host(50.0).apply(setup))
            review.key("R")
            review.key("R")
            review.close()
            return review.asked.single()
        }
        val set = mapOf("b" to ReviewGameMarks.Mark(1, 6, 4, set = 1))
        val both = mapOf("a" to Outcome.P1, "b" to Outcome.P1)
        assertEquals("Anna won 6–4", facts { marks = set; winners += both }.score)
        assertNull(facts { marks = set }.score)                                // no winner
        assertNull(facts { winners += both }.score)                            // no finished game
        // The server changes inside a game: a warning at b
        assertEquals(1, facts { winners += both; servers = mapOf("a" to 1, "b" to 2) }.warnings)
    }

    @Test
    fun `label mode shows no window and no Finish review`() {
        val review = Opened(host(50.0), labelMode = true)
        review.key("R")
        review.key("R")
        assertEquals(emptyList(), review.asked)
        assertFalse(review.shown("review-finish"))
        review.close()
    }

    @Test
    fun `the result names the winner after a finished set, else both players`() {
        fun mark(winner: Int, won: Int, lost: Int, set: Int? = null) = ReviewGameMarks.Mark(winner, won, lost, set)
        fun text(vararg marks: ReviewGameMarks.Mark, ended: Boolean = true) = ReviewFinish.text(marks.toList(), ended) { if (it == 1) "Anna" else "Bea" }
        assertNull(text())
        assertEquals("Anna won 6–4", text(mark(1, 5, 4), mark(1, 6, 4, 1)))
        assertEquals("Anna – Bea: 6–4", text(mark(1, 6, 4, 1), ended = false))                // points of the next set
        assertEquals("Bea won 4–6, 6–2, 7–5", text(mark(1, 6, 4, 1), mark(2, 6, 2, 2), mark(2, 7, 5, 3)))
        assertEquals("Anna – Bea: 6–4, 2–6", text(mark(1, 6, 4, 1), mark(2, 6, 2, 2)))        // one set each
        assertEquals("Anna – Bea: 6–4, 2–3", text(mark(1, 6, 4, 1), mark(1, 2, 2), mark(2, 3, 2)))
    }

    // ---- The window ----

    private fun all(root: Component): List<Component> = listOf(root) + ((root as? Container)?.components?.flatMap { all(it) } ?: emptyList())

    private fun JDialog.button(name: String) = all(contentPane).first { it.name == name } as UiButton

    private fun texts(dialog: JDialog) = all(dialog.contentPane).filterIsInstance<WrapText>().map { it.runs.joinToString("") { run -> run.text } }

    private fun build(facts: ReviewFinishFacts, onChoice: (ReviewFinishChoice) -> Unit = {}): JDialog {
        assumeFalse(GraphicsEnvironment.isHeadless())
        lateinit var dialog: JDialog
        SwingUtilities.invokeAndWait { dialog = ReviewFinishDialog.build(null, facts, onChoice) }
        return dialog
    }

    @Test
    fun `with a clean score, Finish review is the main button`() {
        val choices = ArrayList<ReviewFinishChoice>()
        val dialog = build(ReviewFinishFacts(38, 3, 0, "Anna won 6–4")) { choices += it }
        assertEquals("Nice, all 38 points are reviewed!", dialog.title)
        assertEquals(
            listOf(
                "Nice, all 38 points are reviewed!", "Score: Anna won 6–4, with no warnings", "3 possible points are not checked",
                tr("review.finish.happy") + "\n" + tr("review.finish.missing"),
            ),
            texts(dialog),
        )
        assertEquals(UiButton.Kind.LIME to "Finish review", dialog.button("review-finish-finish").let { it.kind to it.text })
        assertEquals(UiButton.Kind.SECONDARY to "Check possible points", dialog.button("review-finish-check").let { it.kind to it.text })
        SwingUtilities.invokeAndWait { dialog.button("review-finish-finish").doClick() }
        assertEquals(listOf(ReviewFinishChoice.FINISH), choices)
        assertFalse(dialog.isDisplayable)
    }

    @Test
    fun `with no score, the window says nothing about the score`() {
        val dialog = build(ReviewFinishFacts(38, 1, 0, null))
        assertEquals(
            listOf("Nice, all 38 points are reviewed!", "1 possible point is not checked", tr("review.finish.happyPoints") + "\n" + tr("review.finish.missing")),
            texts(dialog),
        )
        SwingUtilities.invokeAndWait { dialog.dispose() }
    }

    @Test
    fun `with score warnings, Check possible points is the main button`() {
        val choices = ArrayList<ReviewFinishChoice>()
        val dialog = build(ReviewFinishFacts(38, 3, 2, "Anna won 6–4")) { choices += it }
        assertEquals("All 38 points are reviewed", dialog.title)
        assertEquals("Score: 2 warnings. A point may be missing, or a winner may be wrong", texts(dialog)[1])
        assertEquals(UiButton.Kind.SECONDARY to "Finish anyway", dialog.button("review-finish-finish").let { it.kind to it.text })
        assertEquals(UiButton.Kind.LIME, dialog.button("review-finish-check").kind)
        SwingUtilities.invokeAndWait { dialog.button("review-finish-check").doClick() }
        assertEquals(listOf(ReviewFinishChoice.CHECK), choices)
    }

    @Test
    fun `Enter presses no button of the window, and Esc stays in the review`() {
        val choices = ArrayList<ReviewFinishChoice>()
        val dialog = build(ReviewFinishFacts(38, 3, 0, null)) { choices += it }
        fun press(component: JComponent, condition: Int, key: String): Boolean {
            val id = component.getInputMap(condition).get(KeyStroke.getKeyStroke(key)) ?: return false
            component.actionMap.get(id).actionPerformed(ActionEvent(component, ActionEvent.ACTION_PERFORMED, ""))
            return true
        }
        SwingUtilities.invokeAndWait {
            assertNull(dialog.rootPane.defaultButton)
            assertTrue(dialog.contentPane.isFocusable)                          // the focus at the start is not on a button
            // Enter is bound to nothing: in the window, and on a button with the focus
            assertTrue(press(dialog.rootPane, JComponent.WHEN_IN_FOCUSED_WINDOW, "ENTER"))
            listOf("review-finish-check", "review-finish-finish").forEach { assertTrue(press(dialog.button(it), JComponent.WHEN_FOCUSED, "ENTER"), it) }
            assertEquals(emptyList(), choices)
            assertTrue(press(dialog.rootPane, JComponent.WHEN_IN_FOCUSED_WINDOW, "ESCAPE"))
        }
        assertEquals(listOf(ReviewFinishChoice.CHECK), choices)
    }

    private fun Container.find(name: String): Component? {
        for (child in components) {
            if (child.name == name) return child
            if (child is Container) child.find(name)?.let { return it }
        }
        return null
    }

    @Test
    fun `a review that is not on the screen shows no window`() {
        assertEquals(ReviewFinishChoice.CHECK, ReviewFinishDialog.ask(javax.swing.JPanel(), ReviewFinishFacts(1, 1, 0, null)))
    }
}
