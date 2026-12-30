package org.litvin.ui.tabs.stats

import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectJson
import org.litvin.autodetect.DetectResult
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.ImportRecord
import org.litvin.points.EdlIO
import org.litvin.points.EdlV1
import org.litvin.points.PointV1
import org.litvin.scoring.MatchRulesV1
import org.litvin.scoring.Outcome
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoreOverrideV1
import org.litvin.scoring.ScorePairV1
import org.litvin.scoring.ScoreV1
import org.litvin.stats.MatchStat
import org.litvin.stats.StatRows
import org.litvin.stats.StatSection
import org.litvin.stats.StatsIO
import org.litvin.stats.StatsSettingsV1
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.UserDialogService
import org.litvin.shared.util.Edition
import java.awt.Component
import java.awt.Container
import java.awt.event.MouseEvent
import java.io.File
import java.lang.reflect.Proxy
import java.nio.file.Files
import javax.swing.AbstractButton
import javax.swing.JCheckBox
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JSlider
import javax.swing.SwingUtilities
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SwingStatsPanelTest {
    private val projectDir: File = Files.createTempDirectory("stats-panel").toFile()

    @AfterTest
    fun cleanUp() {
        projectDir.deleteRecursively()
    }

    @Test
    fun aPaidProjectWithAnAdvancedResultShowsTheAdvancedLayout() {
        writeProject("1111" + "2222" + "1111")
        writeDetection("advanced")

        withPaid(true) {
            onEdt {
                val panel = openPanel()

                assertTrue(panel.find<SectionJumpRow>("stats-jump")!!.isVisible)
                assertTrue(panel.find<GroupHeaderRow>("stats-section-return")!!.isVisible)
                val names = allComponents(panel).filterIsInstance<SectionPill>().map { it.section }.toList()
                // The ratings come first when they have rows, then Overview and Serve
                assertEquals(listOf(StatSection.OVERVIEW, StatSection.SERVE), names.filter { it != StatSection.RATINGS }.take(2))
                if (StatSection.RATINGS in names) assertEquals(StatSection.RATINGS, names.first())
                assertTrue(StatSection.RETURN in names)
                // No facts file and no lab to make it: the rows from the detection give the reason, with no number
                assertTrue(StatSection.SHOTS in names)
                val reason = panel.find<WrapText>("stats-reason-${MatchStat.AVERAGE_SHOT_SPEED.key}")!!
                assertTrue(reason.isVisible)
                assertEquals(org.litvin.i18n.tr("stats.reason.noFacts"), reason.text)
                assertFalse(panel.find<CourtMapPanel>("stats-map-bounces")!!.isVisible)   // no map without facts
                assertEquals("8", panel.label("stats-value-points_won-p1-text").text)
            }
        }
    }

    @Test
    fun withoutAnAdvancedResultOrInTheFreeAppTheTabStaysClassic() {
        writeProject("1111" + "2222" + "1111")
        writeDetection("basic")
        withPaid(true) { onEdt { assertClassic(openPanel()) } }
        writeDetection("advanced")
        withPaid(false) { onEdt { assertClassic(openPanel()) } }
    }

    private fun assertClassic(panel: SwingStatsPanel) {
        assertFalse(panel.find<SectionJumpRow>("stats-jump")!!.isVisible)
        assertNull(panel.find<GroupHeaderRow>("stats-section-return"))         // the Return group is only in the Advanced layout
    }

    private fun writeDetection(level: String) {
        val folder = File(projectDir, DetectImport.FOLDER).apply { mkdirs() }
        val stamp = (folder.listFiles()?.size ?: 0).toString()
        DetectJson.mapper.writeValue(File(folder, "result-$stamp.json"), DetectResult(settings = mapOf("level" to level)))
        DetectJson.mapper.writeValue(File(folder, "import-$stamp.json"), ImportRecord(stamp, "result-$stamp.json", DetectSettings(), emptyList()))
    }

    private fun <T> withPaid(paid: Boolean, block: () -> T): T {
        val old = System.getProperty(Edition.PROPERTY)
        System.setProperty(Edition.PROPERTY, paid.toString())
        try {
            return block()
        } finally {
            if (old == null) System.clearProperty(Edition.PROPERTY) else System.setProperty(Edition.PROPERTY, old)
        }
    }

    @Test
    fun showsTheStatisticsOfTheScoredPoints() {
        writeProject("1111" + "2222" + "1111")

        onEdt {
            val panel = openPanel()

            assertEquals("Alex", panel.label("stats-player-1").text)
            assertEquals("Sam", panel.label("stats-player-2").text)
            assertEquals("8", panel.label("stats-value-points_won-p1-text").text)
            assertEquals("4", panel.label("stats-value-points_won-p2-text").text)
            assertFalse(panel.find<CoverageNote>("stats-coverage")!!.isVisible)
        }
    }

    @Test
    fun withoutScoredPointsTheTabOffersThePointsTab() {
        writeProject("")
        var opened = 0

        onEdt {
            val panel = openPanel(onOpenPoints = { opened++ })

            assertEquals("No points with a winner", panel.label("stats-empty").text)
            panel.find<AbstractButton>("stats-open-points")!!.doClick()
            assertEquals(1, opened)
        }
    }

    @Test
    fun theInVideoCheckboxSavesTheSelection() {
        writeProject("1111")

        onEdt {
            val panel = openPanel()
            val check = panel.find<JCheckBox>("stats-in-video-${MatchStat.GAMES_WON.key}")!!
            assertFalse(check.isSelected)

            check.doClick()
        }

        assertTrue(MatchStat.GAMES_WON.key in StatsIO.readForProjectDir(projectDir.path).videoStats)
    }

    @Test
    fun thePreviewFollowsTheInVideoSelection() {
        writeProject("1111")

        onEdt {
            val panel = openPanel()
            val preview = panel.find<StatsCardPreview>("stats-preview")!!
            // The default rows fit on one page. The card has no momentum chart by default.
            assertEquals(1, preview.pages.size)
            // Without a server mark, the serve rows have no value. No point lasts 13 s or more.
            assertEquals("Match statistics · 3 rows", panel.label("stats-card-summary").text)
            assertFalse(panel.find<AbstractButton>("stats-preview-next")!!.isVisible)

            MatchStat.defaultVideoKeys.forEach { key -> panel.find<JCheckBox>("stats-in-video-$key")!!.doClick() }
            assertEquals(0, preview.pages.size)

            panel.find<JCheckBox>("stats-in-video-momentum")!!.doClick()
            assertEquals(1, preview.pages.size)
            assertEquals("Match statistics · 0 rows and the momentum chart", panel.label("stats-card-summary").text)
        }

        assertTrue(StatsIO.readForProjectDir(projectDir.path).videoMomentum)
    }

    @Test
    fun eachGroupTitleCountsItsRowsInTheVideo() {
        writeProject("1111")

        onEdt {
            val panel = openPanel()
            val overview = panel.find<GroupHeaderRow>("stats-group-overview")!!
            assertEquals("1 of 4", overview.countText)
            assertEquals("1 of 4", panel.find<GroupHeaderRow>("stats-group-time")!!.countText)

            panel.find<JCheckBox>("stats-in-video-${MatchStat.GAMES_WON.key}")!!.doClick()

            assertEquals("2 of 4", overview.countText)
        }
    }

    @Test
    fun theValueOfTheLeadingPlayerIsBrighter() {
        writeProject("1111" + "2222" + "1111")

        onEdt {
            val panel = openPanel()

            assertEquals(Palette.FG_STRONG, panel.label("stats-value-points_won-p1-text").foreground)
            assertEquals(Palette.FG_2, panel.label("stats-value-points_won-p2-text").foreground)
        }
    }

    @Test
    fun aRowWithoutAValueShowsTheReasonUnderItsLabel() {
        writeProject("1111")

        onEdt {
            val panel = openPanel()
            val reason = panel.find<WrapText>("stats-reason-${MatchStat.SERVICE_POINTS_WON.key}")!!

            assertTrue(reason.isVisible)
            assertEquals(StatRows.NEEDS_SERVER, reason.text)
            assertEquals("—", panel.label("stats-value-${MatchStat.SERVICE_POINTS_WON.key}-p1-text").text)
            assertFalse(panel.find<WrapText>("stats-reason-${MatchStat.POINTS_WON.key}")!!.isVisible)
        }
    }

    @Test
    fun theMatchDurationHasItsExplanationInTheTooltip() {
        writeProject("1111")

        onEdt {
            val label = openPanel().label("stats-label-${MatchStat.DURATION.key}")

            assertEquals("Match duration", label.text)
            assertTrue(label.toolTipText.startsWith("The time from the start of the first point with a winner"))
        }
    }

    @Test
    fun theScopeSelectorShowsTheStatisticsOfOneSet() {
        // Sets to 1 game without a tiebreak: 2–0 for player 1, then player 2 leads 1–0 in set 2.
        writeProject("1111" + "1111" + "2222", MatchRulesV1(gamesPerSet = 1, setTiebreak = false))

        onEdt {
            val panel = openPanel()
            assertEquals("8", panel.label("stats-value-points_won-p1-text").text)

            // The control stays at the top: it is not in the scrolled table.
            val table = panel.find<StatsTable>("stats-table")!!
            assertFalse(SwingUtilities.isDescendingFrom(panel.find<AbstractButton>("stats-scope-2"), table))

            panel.find<AbstractButton>("stats-scope-2")!!.doClick()

            assertEquals("0", panel.label("stats-value-points_won-p1-text").text)
            assertEquals("4", panel.label("stats-value-points_won-p2-text").text)
        }
    }

    @Test
    fun oneSetHasNoScopeSelector() {
        writeProject("1111")

        onEdt {
            assertNull(openPanel().find<AbstractButton>("stats-scope-0"))
        }
    }

    @Test
    fun unscoredPointsShowTheCoverage() {
        writeProject("11.1")

        onEdt {
            val coverage = openPanel().find<CoverageNote>("stats-coverage")!!

            assertTrue(coverage.isVisible)
            assertEquals(listOf("Based on 3 of 4 points. The other points have no winner."), coverage.lines)
        }
    }

    @Test
    fun aTypedScoreShowsASeparateNote() {
        writeProject("11.1", overrides = mapOf("p3" to ScoreOverrideV1(games = ScorePairV1(3, 0))))

        onEdt {
            val panel = openPanel()
            val coverage = panel.find<CoverageNote>("stats-coverage")!!
            val overrides = panel.find<CoverageNote>("stats-overrides")!!

            assertEquals(listOf("Based on 3 of 4 points. The other points have no winner."), coverage.lines)
            assertTrue(overrides.isVisible)
            assertEquals(listOf("The score has typed changes (Override score). Some statistics can be wrong."), overrides.lines)
        }
    }

    @Test
    fun withoutATypedScoreTheOverrideNoteIsHidden() {
        writeProject("1111")

        onEdt {
            assertFalse(openPanel().find<CoverageNote>("stats-overrides")!!.isVisible)
        }
    }

    @Test
    fun aClickOnAValueFromOnePointOpensThePoint() {
        writeProject("1222")
        val opened = mutableListOf<String>()

        onEdt {
            val panel = openPanel(onOpenPoint = { opened += it })

            // All points are 5 s long, so the first point is the longest.
            // A release outside the value is not a click, so the values must have a size.
            panel.find<JComponent>("stats-value-longest_point")!!.apply { setSize(100, 40) }.click(5, 5)
            assertTrue(panel.find<JComponent>("stats-value-points_won-p1")!!.mouseListeners.isEmpty())
        }

        assertEquals(listOf("p1"), opened)
    }

    @Test
    fun theMomentumChartShowsTheScoredPointsAndOpensThePointUnderTheMouse() {
        writeProject("12.22")
        val opened = mutableListOf<String>()

        onEdt {
            val chart = openPanel(onOpenPoint = { opened += it }).find<MomentumChart>("stats-momentum")!!
            assertEquals(listOf(1, 0, -1, -2), chart.momentum.points.map { it.difference })

            chart.setSize(560, 170)
            chart.click(555, 80)
        }

        assertEquals(listOf("p5"), opened)
    }

    @Test
    fun theLongPointLimitSavesTheSettingAndChangesTheLabel() {
        writeProject("1111")

        onEdt {
            val panel = openPanel()
            val row = panel.find<StatRowView>("stats-row-${MatchStat.LONG_POINTS_WON.key}")!!
            panel.find<LimitStepper>("stats-long-point-limit")!!.value = 20

            assertEquals("Long points won (\u2265 20\u00a0s)", panel.label("stats-label-${MatchStat.LONG_POINTS_WON.key}").text)
            // The rows change in place, so the stepper keeps the focus.
            assertTrue(row === panel.find<StatRowView>("stats-row-${MatchStat.LONG_POINTS_WON.key}"))
        }

        assertEquals(20, StatsIO.readForProjectDir(projectDir.path).longPointMinSeconds)
    }

    @Test
    fun aShortPointLimitAtTheLongPointLimitMovesTheLongPointLimit() {
        writeProject("1111")

        onEdt {
            val panel = openPanel()
            panel.find<LimitStepper>("stats-short-point-limit")!!.value = 13

            assertEquals(14, panel.find<LimitStepper>("stats-long-point-limit")!!.value)
        }

        assertEquals(14, StatsIO.readForProjectDir(projectDir.path).longPointMinSeconds)
    }

    @Test
    fun theTransparencySliderSavesTheSettingWhenTheUserReleasesIt() {
        writeProject("1111")

        onEdt {
            val panel = openPanel()
            val slider = assertNotNull(panel.find<JSlider>("stats-card-transparency"))
            assertEquals(StatsSettingsV1.DEFAULT_CARD_TRANSPARENCY_PERCENT, slider.value)

            slider.valueIsAdjusting = true
            slider.value = 50
            assertEquals("50%", panel.label("stats-card-transparency-value").text)
            assertEquals(StatsSettingsV1.DEFAULT_CARD_TRANSPARENCY_PERCENT, StatsIO.readForProjectDir(projectDir.path).cardTransparencyPercent)

            slider.valueIsAdjusting = false
        }

        assertEquals(50, StatsIO.readForProjectDir(projectDir.path).cardTransparencyPercent)
    }

    /** A press and a release. The values and the chart do not use the click event of Swing. */
    private fun JComponent.click(x: Int, y: Int) {
        val press = MouseEvent(this, MouseEvent.MOUSE_PRESSED, 0L, 0, x, y, 1, false, MouseEvent.BUTTON1)
        val release = MouseEvent(this, MouseEvent.MOUSE_RELEASED, 0L, 0, x, y, 1, false, MouseEvent.BUTTON1)
        mouseListeners.forEach { it.mousePressed(press) }
        mouseListeners.forEach { it.mouseReleased(release) }
    }

    private fun openPanel(onOpenPoints: () -> Unit = {}, onOpenPoint: (String) -> Unit = {}): SwingStatsPanel =
        SwingStatsPanel(noDialogs(), onOpenPoints, onOpenPoint).apply {
            setProjectManifest(File(projectDir, "match.trproj").path)
            onActivated()
        }

    /** '1' and '2' are the point winners. Any other character leaves the point unscored. */
    private fun writeProject(
        winners: String,
        rules: MatchRulesV1 = MatchRulesV1(),
        overrides: Map<String, ScoreOverrideV1> = emptyMap(),
    ) {
        val points = (1..winners.length).map { PointV1(id = "p$it", startMs = it * 10_000, endMs = it * 10_000 + 5_000) }
        val outcomes = points.zip(winners.toList()).mapNotNull { (point, c) ->
            when (c) {
                '1' -> point.id to Outcome.P1
                '2' -> point.id to Outcome.P2
                else -> null
            }
        }.toMap()
        EdlIO.writeForProjectDir(projectDir.path, EdlV1(points = points))
        ScoreIO.writeForProjectDir(
            projectDir.path,
            ScoreV1(outcomes = outcomes, player1Name = "Alex", player2Name = "Sam", rules = rules, scoreOverrides = overrides),
        )
    }

    private fun noDialogs(): UserDialogService =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(UserDialogService::class.java)) { _, method, _ ->
            error("Unexpected dialog: ${method.name}")
        } as UserDialogService

    private fun onEdt(block: () -> Unit) {
        var failure: Throwable? = null
        SwingUtilities.invokeAndWait { failure = runCatching(block).exceptionOrNull() }
        failure?.let { throw it }
    }

    private fun SwingStatsPanel.label(name: String): JLabel = assertNotNull(find<JLabel>(name), "No label $name")

    private inline fun <reified T : Component> Container.find(name: String): T? =
        allComponents(this).filterIsInstance<T>().firstOrNull { it.name == name }

    private fun allComponents(container: Container): Sequence<Component> = container.components.asSequence().flatMap { child ->
        sequenceOf(child) + if (child is Container) allComponents(child) else emptySequence()
    }
}
