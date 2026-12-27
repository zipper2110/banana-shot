package org.litvin.ui.tabs.points.detect

import org.litvin.analytics.AnalyticsEvent.DetectStep
import org.junit.jupiter.api.Test
import org.litvin.adjustments.AdjustmentsV1
import org.litvin.adjustments.TrimRange
import org.litvin.autodetect.DetectEngine
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.DetectState
import org.litvin.autodetect.ImportPlan
import org.litvin.media.MediaScreen
import org.litvin.points.AutoKind
import org.litvin.points.AutoMarkV1
import org.litvin.points.PointV1
import org.litvin.scoring.Outcome
import org.litvin.ui.flow.fakes.FakeMediaPlayer
import org.litvin.ui.tabs.points.ui.ScorePlayers
import java.awt.Component
import java.awt.Container
import java.io.File
import java.nio.file.Files
import javax.swing.SwingUtilities
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * S6 (the user, 2026-12-15): the Detect tab holds the wizard and the review in the main window. No window shows on the
 * screen.
 */
class DetectTabTest {
    private class Engine : DetectEngine {
        override var state: DetectState = DetectState.Idle
        private val listeners = mutableListOf<(DetectState) -> Unit>()
        override fun listen(listener: (DetectState) -> Unit): () -> Unit {
            listeners += listener
            return { listeners -= listener }
        }
        override fun start(projectDir: File, workName: String, video: File, settings: DetectSettings, videoSeconds: Double?, rangeMs: LongRange?) = false
        override fun stop() {}
        override fun reset() {}
        override fun estimateSeconds(video: File, rangeMs: LongRange?): Double? = null
        fun publish(next: DetectState) {
            state = next
            listeners.toList().forEach { it(next) }
        }
        val listening get() = listeners.size
    }

    private class Host(override val projectDir: File, override val video: File) : DetectHost {
        override val videoSeconds: Double? = 600.0
        override val trimRangeMs: LongRange? = null
        override val advancedScoring = false
        override val players = ScorePlayers("Anna", "Bea")
        override fun autoPoints() = emptyList<PointV1>()
        override fun openReview() {}
        override fun applyMatchRange(range: TrimRange, durationMs: Long) {}
        override fun importResult(resultFile: File, settings: DetectSettings, swapped: Boolean, rangeMs: LongRange?, lookSwaps: List<Boolean>?): ImportPlan? = null

        /** The videos of step 2, and the number of closes. */
        val videos = mutableListOf<RangeVideo>()
        var closes = 0
        override fun openRangeVideo(): RangeVideo =
            RangeVideo(FakeMediaPlayer(MediaScreen.POINTS), video, 600_000L, initial = null) { closes++ }.also { videos += it }
    }

    private class Points(var list: List<PointV1>) : ReviewPoints {
        override val players = ScorePlayers("Anna", "Bea")
        override fun points() = list
        override val matchRangeMs: LongRange? = null
        override fun winnerOf(pointId: String) = Outcome.NONE
        override fun setBounds(pointId: String, startMs: Long, endMs: Long) = true
        override fun deletePoint(pointId: String) {
            list = list.filter { it.id != pointId }
        }
        override fun restorePoint(point: PointV1, winner: Outcome): Boolean {
            list = (list + point).sortedBy { it.startMs }
            return true
        }
        override fun addPoint(startMs: Long, endMs: Long): String? = null
        override fun markChecked(pointIds: Collection<String>) {
            list = list.map { if (it.id in pointIds) it.copy(auto = it.auto?.copy(checked = true)) else it }
        }
    }

    private fun auto(id: String, startMs: Int) =
        PointV1(id = id, startMs = startMs, endMs = startMs + 5_000, auto = AutoMarkV1(AutoKind.RALLY, null, false))

    private fun edt(block: () -> Unit) = SwingUtilities.invokeAndWait(block)

    private fun Component.find(name: String): Component? {
        if (this.name == name) return this
        if (this is Container) components.forEach { child -> child.find(name)?.let { return it } }
        return null
    }

    private fun withTab(block: (DetectTab, Engine, Host, MutableList<String?>) -> Unit) {
        val root = Files.createTempDirectory("detect-tab").toFile()
        val project = File(root, "project").apply { mkdirs() }
        val video = File(root, "match.mp4").apply { writeBytes(ByteArray(1024)) }
        val engine = Engine()
        val host = Host(project, video)
        val reviews = mutableListOf<String?>()
        lateinit var tab: DetectTab
        edt {
            tab = DetectTab(
                engine,
                {
                    RoughWizard(
                        engine, host, null,
                        workDir = { _, _ -> null },
                        loadSettings = { DetectSettings() },
                        saveSettings = {},
                        computerCheckPart = null,
                        liveLoadPart = null,
                        confirmErase = { true },
                    )
                },
                openReview = { id -> reviews += id },
            )
        }
        try {
            block(tab, engine, host, reviews)
        } finally {
            edt { tab.close() }
            root.deleteRecursively()
        }
    }

    @Test
    fun `the tab makes the wizard at the first open, and step 2 gives the video back while the user is on another tab`() =
        withTab { tab, _, host, _ ->
            edt {
                assertNull(tab.wizard)                                              // no computer check at the app start
                tab.activated()
                val wizard = assertNotNull(tab.wizard)
                assertEquals(RoughWizard.Step.NOTICE, wizard.step)
                assertNotNull(tab.find("detect-wizard-steps"))
                assertNull(tab.find("detect-cancel"))                               // no Cancel: the user goes to another tab
                wizard.show(RoughWizard.Step.RANGE)
                assertEquals(1, host.videos.size)
                tab.deactivated()
                assertEquals(1, host.closes)                                        // the Points tab has its video again
                tab.activated()
                assertSame(wizard, tab.wizard)                                      // the same wizard, at the same step
                assertEquals(RoughWizard.Step.RANGE, wizard.step)
                assertEquals(2, host.videos.size)
                assertEquals(TrimRange(0L, 600_000L), host.videos[1].initial)       // the range of the user again
            }
        }

    @Test
    fun `detection steps - the tab tells the wizard step that shows, Back, and a leave to another tab`() =
        withTab { tab, _, _, _ ->
            val analytics = org.litvin.analytics.RecordingAnalytics()
            edt {
                tab.analytics = analytics
                tab.activated()
                val wizard = assertNotNull(tab.wizard)
                wizard.show(RoughWizard.Step.RANGE)
                assertNotNull(tab.find("detect-back") as? javax.swing.AbstractButton).doClick()
                tab.deactivated()
                wizard.show(RoughWizard.Step.RANGE)                                // a change on a hidden tab shows nothing
                tab.activated()
            }
            fun shown(s: org.litvin.analytics.AnalyticsEvent.DetectStep?, left: Boolean = false) =
                org.litvin.analytics.AnalyticsEvent.DetectWizardStep(s, left)
            assertEquals(
                listOf(
                    shown(DetectStep.NOTICE), shown(DetectStep.RANGE), org.litvin.analytics.AnalyticsEvent.DetectWizardBack(DetectStep.RANGE),
                    shown(DetectStep.NOTICE), shown(null, left = true), shown(null), shown(DetectStep.RANGE),
                ),
                analytics.events.fold(mutableListOf<org.litvin.analytics.AnalyticsEvent>()) { list, e ->
                    // The tab may tell the same step twice in a row; the analytics count a step change only once
                    if (list.lastOrNull() != e) list += e
                    list
                },
            )
        }

    @Test
    fun `the review shows in the tab, closes when the user leaves, and opens again at the same point`() =
        withTab { tab, _, _, reviews ->
            edt {
                tab.activated()
                var closed = 0
                var done = 0
                tab.onReviewDone = { done++ }
                fun review(points: Points) = RoughReview(FakeMediaPlayer(MediaScreen.REPLAY_EDITOR), File("video.mp4"), AdjustmentsV1(), points, "b") {
                    closed++
                    tab.reviewClosed()
                }
                val points = Points(listOf(auto("a", 10_000), auto("b", 30_000)))
                val first = review(points)
                tab.showReview(first)
                assertSame(first, tab.review)
                assertTrue(first.isVisible && first.parent != null)
                assertNull(tab.find("detect-review-steps"))                         // option B: no step row above the review
                val step = tab.find("review-step") as javax.swing.JLabel            // the head of the list names the step
                assertTrue(step.isVisible && step.text.endsWith(" · " + WizardTexts.ROW_REVIEW.uppercase(java.util.Locale.ROOT)), step.text)
                tab.deactivated()
                assertEquals(1, closed)
                assertNull(tab.review)
                assertEquals(0, done)                                               // the user left: no jump to the Points tab
                tab.activated()
                assertEquals(listOf<String?>("b"), reviews)                         // the review again, at the point of before
                val second = review(points)
                tab.showReview(second)
                second.acceptAll()
                assertEquals(2, closed)
                assertEquals(0, done)                                               // Accept all: step 0 of the tab, not the Points tab
                assertFalse(tab.review != null)
                val third = review(points)
                tab.showReview(third)
                third.actionMap.get("review.ESCAPE").actionPerformed(null)          // Esc (the user, 2026-12-17: no Continue later button)
                assertEquals(1, done)                                               // Later: the app shows the Points tab
            }
        }

    @Test
    fun `the review that opens again continues the undo steps of the review that closed when the user left`() =
        withTab { tab, _, _, _ ->
            edt {
                tab.activated()
                fun review(points: Points) = RoughReview(FakeMediaPlayer(MediaScreen.REPLAY_EDITOR), File("video.mp4"), AdjustmentsV1(), points, "b") {
                    tab.reviewClosed()
                }
                val points = Points(listOf(auto("a", 10_000), auto("b", 30_000)))
                val first = review(points)
                tab.showReview(first)
                first.deleteSelectedAs(null)                                        // b goes
                assertEquals(listOf("a"), points.list.map { it.id })
                tab.deactivated()
                tab.activated()
                val second = review(points)
                tab.showReview(second)
                second.undoLast()                                                   // Ctrl+Z in the new review: b comes back
                assertEquals(listOf("a", "b"), points.list.map { it.id })
                // A project change forgets the steps
                second.deleteSelectedAs(null)
                tab.deactivated()
                tab.projectChanged()
                tab.activated()
                val third = review(points)
                tab.showReview(third)
                val before = points.list.map { it.id }
                third.undoLast()
                assertEquals(before, points.list.map { it.id })
            }
        }

    @Test
    fun `the review closes by itself after the last open point, shows step 0, and opens again with its undo steps`() =
        withTab { tab, _, _, reviews ->
            var done = 0
            var closed = 0
            val points = Points(listOf(auto("a", 10_000), auto("b", 30_000)))
            fun review() = RoughReview(FakeMediaPlayer(MediaScreen.REPLAY_EDITOR), File("video.mp4"), AdjustmentsV1(), points, "b") {
                closed++
                tab.reviewClosed()
            }
            edt {
                tab.activated()
                tab.onReviewDone = { done++ }
                tab.showReview(review())
                (tab.find("review-delete") as javax.swing.AbstractButton).doClick()   // b goes; a is the last open point
                assertEquals(0, closed)
                (tab.find("review-accept") as javax.swing.AbstractButton).doClick()   // a is accepted: no open item
            }
            edt {
                assertEquals(1, closed)                                             // the review closed by itself
                assertNull(tab.review)
                assertEquals(0, done)                                               // the tab shows step 0, not the Points tab
                assertNotNull(tab.wizard)
                tab.wizard!!.onReview()                                             // "Go back to review"
                assertEquals(listOf<String?>("a"), reviews)                         // at the point where it closed
                val again = review()
                tab.showReview(again)
                assertSame(again, tab.review)                                       // a review with no open item stays open
                again.undoLast()                                                    // the undo steps of the closed review
                assertEquals(listOf("a", "b"), points.list.map { it.id })
                assertNotNull(tab.wizard!!.onPointsTab).invoke()                    // "Open the Points tab" of step 0
                assertEquals(1, done)
            }
        }

    @Test
    fun `the sidebar gets the progress of a run, and a project change makes a new wizard`() = withTab { tab, engine, host, _ ->
        val parts = mutableListOf<Double?>()
        edt {
            tab.onRun = { part, _ -> parts += part }
            tab.activated()
            assertNotNull(tab.wizard)
            engine.publish(DetectState.Running(host.projectDir, videoSeconds = 600.0, ballPass = false))
        }
        edt {
            assertNotNull(parts.last())
            engine.publish(DetectState.Idle)
        }
        edt {
            assertNull(parts.last())
            val before = tab.wizard
            val listening = engine.listening
            tab.projectChanged()
            assertTrue(tab.wizard != null && tab.wizard !== before)                // the tab shows: a new wizard at once
            assertEquals(listening, engine.listening)                               // the old wizard stopped its listener
            // The new project is open: the tab makes the wizard again, because the first one read the old project folder
            val early = tab.wizard
            tab.projectOpened()
            assertTrue(tab.wizard != null && tab.wizard !== early)
            assertEquals(listening, engine.listening)
            // On another tab, the wizard comes with the next open of the tab
            tab.deactivated()
            tab.projectChanged()
            tab.projectOpened()
            assertNull(tab.wizard)
        }
    }
}
