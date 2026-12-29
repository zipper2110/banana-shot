package org.litvin.app

import org.litvin.adjustments.AdjustmentsSession
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectJson
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.ImportRecord
import org.litvin.autodetect.rough.RoughPipeline
import org.litvin.i18n.tr
import org.litvin.license.AllowNewWork
import org.litvin.license.TestExpiry
import org.litvin.points.AutoKind
import org.litvin.points.AutoMarkV1
import org.litvin.points.EdlIO
import org.litvin.points.EdlV1
import org.litvin.points.PointV1
import org.litvin.projects.FileProjectsRepository
import org.litvin.projects.ManifestIO
import org.litvin.projects.ProjectManifestV1
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoreV1
import org.litvin.scoring.Sport
import org.litvin.ui.tabs.points.SwingPointsPanel
import org.litvin.ui.tabs.points.detect.RoughWizard
import org.litvin.ui.tabs.projects.SwingProjectsPanel
import java.awt.Component
import java.awt.Container
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import java.util.concurrent.ScheduledThreadPoolExecutor
import javax.imageio.ImageIO
import javax.swing.AbstractButton
import javax.swing.JFrame
import javax.swing.SwingUtilities
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The Detect tab in the app (the author, 2026-12-27, B-87): only a tennis project has it, and it follows each project
 * change. An old project of another sport with an added detection keeps the tab for the review. The app has empty model
 * files, so it has the Detect tab, but no run can start. No window shows on the screen. With -Ddetect.snapshot=<folder>
 * the test writes a picture of the sidebar.
 */
class DetectTennisOnlyTest {
    private lateinit var root: File
    private lateinit var handle: SwingApplicationHandle
    private var modelsBefore: String? = null

    @BeforeTest
    fun setUp() {
        root = Files.createTempDirectory("detect-tennis-only").toFile()
        val models = File(root, "models").apply { mkdirs() }
        listOf(RoughPipeline.DINO_FILE, RoughPipeline.RALLY_FILE).forEach { File(models, it).writeText("") }
        modelsBefore = System.setProperty(MODELS, models.absolutePath)
        val appData = File(root, "appdata").apply { mkdirs() }
        val services = AppServices(
            paths = AppDataPaths(appData),
            preferences = PreferencesProvider { RoughAppRunMain.MemoryPreferences() },
            executors = RoughAppRunMain.Executors(),
            mediaPlayers = RoughAppRunMain.Players(600_000.0),
            renderService = RoughAppRunMain.NoOpRenderService,
            filePicker = RoughAppRunMain.NoOpFilePicker,
            dialogs = RoughAppRunMain.LogDialogs,
            projectsRepository = FileProjectsRepository(File(root, "projects"), newWork = AllowNewWork),
            completedRenders = RoughAppRunMain.NoRenders,
            adjustments = AdjustmentsSession(ScheduledThreadPoolExecutor(1), 60_000),
            expiry = TestExpiry.controller(appData),
        )
        edt { handle = SwingApplicationFactory.create(services, show = false) }
    }

    @AfterTest
    fun tearDown() {
        edt { handle.close(); handle.frame.dispose() }
        modelsBefore?.let { System.setProperty(MODELS, it) } ?: System.clearProperty(MODELS)
        root.deleteRecursively()
    }

    private val frame: JFrame get() = handle.frame
    private val points: SwingPointsPanel get() = frame.contentPane.all().filterIsInstance<SwingPointsPanel>().single()
    private val projects: SwingProjectsPanel get() = frame.contentPane.all().filterIsInstance<SwingProjectsPanel>().single()
    private fun nav(name: String) = frame.contentPane.all().first { it.name == name } as AbstractButton

    /** A project of [sport]. With [detected], it has two added points of a detection, and one is not reviewed. */
    private fun project(name: String, sport: Sport, detected: Boolean = false): String {
        val dir = File(root, name).apply { mkdirs() }
        val video = File(dir, "source.mp4").apply { writeText("not a real video") }
        val manifest = ManifestIO.manifestFilePath(dir.absolutePath)
        ManifestIO.write(manifest, ProjectManifestV1(
            id = name, name = name, createdAt = ManifestIO.nowIsoUtc(), lastOpenedAt = ManifestIO.nowIsoUtc(), sourceVideo = video.absolutePath,
        ))
        ScoreIO.writeForProjectDir(dir.absolutePath, ScoreV1(sport = sport, scoreSettingsReviewed = true))
        EdlIO.writeForProjectDir(dir.absolutePath, EdlV1(points = if (!detected) emptyList() else listOf(
            PointV1(id = "a", startMs = 1_000, endMs = 6_000, auto = AutoMarkV1(AutoKind.RALLY, checked = true)),
            PointV1(id = "b", startMs = 20_000, endMs = 26_000, auto = AutoMarkV1(AutoKind.RALLY, checked = false)),
        )))
        if (detected) {
            val folder = File(dir, DetectImport.FOLDER).apply { mkdirs() }
            File(folder, "result-1.json").writeText("""{"videoSeconds": 600, "rallies": [{"start": 1.0, "end": 6.0}, {"start": 20.0, "end": 26.0}]}""")
            DetectJson.mapper.writeValue(File(folder, "import-1.json"), ImportRecord("1", "result-1.json", DetectSettings(), emptyList()))
        }
        return manifest
    }

    private fun open(manifest: String) = edt { projects.onProjectOpened!!.invoke(manifest) }

    private fun assertTab(tab: String) = assertTrue(tr(tab) in frame.title, frame.title)

    @Test
    fun `the Detect tab follows the sport of each project that opens`() {
        val tennis = project("tennis", Sport.TENNIS)
        // With no open project, no tab of a project shows
        assertFalse(nav("nav-detect").isVisible)
        open(tennis)
        edt {
            assertTrue(nav("nav-detect").isVisible)
            assertTrue(points.canDetect)
            snapshot("sidebar-tennis")
            nav("nav-detect").doClick()
            assertTab("tab.detect")
            assertEquals(RoughWizard.Step.NOTICE, points.detectTab!!.wizard!!.step)
        }
        for (sport in Sport.entries.filter { it != Sport.TENNIS }) {
            // The Detect tab is the current tab at the change: the app goes to the Points tab
            open(project(sport.name, sport))
            edt {
                assertFalse(nav("nav-detect").isVisible, "$sport")
                assertTrue(nav("nav-points").isVisible, "$sport")
                assertFalse(points.canDetect, "$sport")
                assertTab("tab.points")
                assertFalse(points.detectTab!!.active, "$sport")
                snapshot("sidebar-${sport.name.lowercase()}")
                // "Create and detect points" cannot come here for this sport. If it does, no wizard opens.
                projects.onStartDetection!!.invoke()
            }
            edt { assertTab("tab.points") }
            open(tennis)
            edt {
                assertTrue(nav("nav-detect").isVisible, "tennis after $sport")
                projects.onStartDetection!!.invoke()
            }
            edt { assertTab("tab.detect") }
        }
        // The user goes from Projects, as usual
        edt { nav("nav-projects").doClick() }
        open(project("padel-2", Sport.PADEL))
        edt { assertFalse(nav("nav-detect").isVisible) }
    }

    @Test
    fun `an old padel project with an added detection keeps the review, with no new run`() {
        open(project("tennis", Sport.TENNIS))
        edt { nav("nav-detect").doClick() }
        // The Detect tab is the current tab: it must show the new project, not the steps of the old one
        open(project("old-padel", Sport.PADEL, detected = true))
        edt {
            assertTrue(nav("nav-detect").isVisible)
            assertFalse(points.canDetect)
            // A review that is not complete opens the Detect tab, as for tennis
            assertTab("tab.detect")
            assertEquals(RoughWizard.Step.EARLIER, points.detectTab!!.wizard!!.step)
            assertNull(points.detectTab!!.all().firstOrNull { it.name == "detect-reset" })
            nav("nav-points").doClick()
            assertTab("tab.points")
            // "Go to review" of the dialogs for a review that is not complete
            points.openReviewFromOutside()
            assertTab("tab.detect")
            assertNotNull(points.detectTab!!.review)
        }
        open(project("padel", Sport.PADEL))
        edt {
            assertFalse(nav("nav-detect").isVisible)
            assertTab("tab.points")
            assertNull(points.detectTab!!.review)
        }
    }

    /** Writes a picture of the sidebar when the property `detect.snapshot` names a folder. For a check by eye. */
    private fun snapshot(name: String) {
        val folder = System.getProperty("detect.snapshot") ?: return
        frame.addNotify()
        frame.setSize(1280, 800)
        frame.validate()
        val sidebar = generateSequence(nav("nav-projects") as Component) { it.parent }.first { it.parent === frame.contentPane }
        val image = BufferedImage(sidebar.width * 2, sidebar.height * 2, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.scale(2.0, 2.0)
        sidebar.printAll(g)
        g.dispose()
        ImageIO.write(image, "png", File(folder, "$name.png").apply { parentFile.mkdirs() })
    }

    private fun Container.all(): List<Component> = components.flatMap { listOf(it) + ((it as? Container)?.all() ?: emptyList()) }

    private fun edt(block: () -> Unit) = SwingUtilities.invokeAndWait(block)

    private companion object {
        const val MODELS = "bananashot.roughModels"
    }
}
