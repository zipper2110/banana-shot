package org.litvin.ui.tabs.export

import org.junit.jupiter.api.extension.ExtendWith
import org.litvin.shared.util.PaidEdition
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.litvin.ActiveQueueSnapshot
import org.litvin.CompletedRender
import org.litvin.RenderJob
import org.litvin.RenderStatus
import org.litvin.adjustments.AdjustmentsIO
import org.litvin.adjustments.AdjustmentsSession
import org.litvin.adjustments.AdjustmentsV1
import org.litvin.adjustments.WhiteBalanceV1
import org.litvin.export.CompletedRendersRepository
import org.litvin.export.EncoderCapabilities
import org.litvin.export.RenderService
import org.litvin.i18n.AppLanguage
import org.litvin.points.EdlIO
import org.litvin.points.EdlV1
import org.litvin.points.PointV1
import org.litvin.projects.ManifestIO
import org.litvin.projects.ProjectManifestV1
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoreV1
import org.litvin.scoring.ScoringMode
import org.litvin.ui.commons.FilePicker
import org.litvin.ui.commons.UserDialogService
import java.awt.Component
import java.awt.Container
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.prefs.AbstractPreferences
import javax.swing.JButton
import javax.swing.JComboBox
import javax.swing.JToggleButton
import javax.swing.SwingUtilities
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@ExtendWith(PaidEdition::class)
class SwingExportPanelTest {
    @Test
    fun aQueuedExportKeepsTheAdjustmentsOfItsProjectWhenTheUserOpensAnotherProject(@TempDir root: File) {
        val scheduler = ScheduledThreadPoolExecutor(1)
        val adjustments = AdjustmentsSession(scheduler, saveDelayMs = 60_000L)
        val render = RecordingRenderService()
        val adjustmentsA = AdjustmentsV1(zoom = 1.5f, panX = 0.4f, brightness = 1.2f, whiteBalance = WhiteBalanceV1())
        val manifestA = createProject(root, "a", adjustmentsA)
        val manifestB = createProject(root, "b", AdjustmentsV1(zoom = 2.0f, panX = -0.6f, saturation = 0.3f))
        var panel: SwingExportPanel? = null
        try {
            SwingUtilities.invokeAndWait {
                adjustments.load(File(manifestA).parent)
                panel = SwingExportPanel(
                    ExportSettingsPreferences(MemoryPreferences()),
                    render,
                    adjustments,
                    EmptyCompletedRendersRepository,
                    FixedFilePicker(File(root, "a-export.mp4")),
                    AcceptingDialogs(),
                    CompletableFuture.completedFuture(EncoderCapabilities.NONE),
                )
                panel!!.setProjectManifest(manifestA)
                findButton(panel!!, "export-initialize").doClick()

                // The user changes the adjustments of A, then opens project B while the export waits in the queue.
                adjustments.set { it.copy(rotationDeg = 12.0f) }
                adjustments.load(File(manifestB).parent)
                panel!!.setProjectManifest(manifestB)
            }

            assertEquals(adjustmentsA, render.jobs.single().adjustments)
        } finally {
            SwingUtilities.invokeAndWait { panel?.close() }
            adjustments.close()
            scheduler.shutdownNow()
        }
    }

    /** B-38 T5: the save dialog refuses the source video, shows a message, and asks again. */
    @Test
    fun theSaveDialogRefusesTheSourceVideoAndAsksAgain(@TempDir root: File) {
        val scheduler = ScheduledThreadPoolExecutor(1)
        val adjustments = AdjustmentsSession(scheduler, saveDelayMs = 60_000L)
        val render = RecordingRenderService()
        val manifest = createProject(root, "a", AdjustmentsV1())
        val source = File(root, "a.mp4")
        val target = File(root, "a-export.mp4")
        val picker = ScriptedFilePicker(listOf(source, target))
        val dialogs = RecordingDialogs()
        var panel: SwingExportPanel? = null
        try {
            SwingUtilities.invokeAndWait {
                adjustments.load(File(manifest).parent)
                panel = exportPanel(adjustments, render, picker, dialogs)
                panel!!.setProjectManifest(manifest)
                findButton(panel!!, "export-initialize").doClick()
            }

            assertEquals(1, dialogs.warnings.size)
            assertTrue(source.path in dialogs.warnings.single(), dialogs.warnings.single())
            assertEquals(2, picker.suggestions.size)
            // The dialog opens again in the folder of the refused file, with the suggested name.
            assertEquals(picker.suggestions[0].name, picker.suggestions[1].name)
            assertEquals(source.parentFile, picker.suggestions[1].parentFile)
            assertEquals(target.absolutePath, render.jobs.single().outputPath)
            assertEquals("video", source.readText())
        } finally {
            SwingUtilities.invokeAndWait { panel?.close() }
            adjustments.close()
            scheduler.shutdownNow()
        }
    }

    /** B-38 T5: a cancel after the message adds no export. */
    @Test
    fun aCancelAfterTheSourceVideoMessageAddsNoExport(@TempDir root: File) {
        val scheduler = ScheduledThreadPoolExecutor(1)
        val adjustments = AdjustmentsSession(scheduler, saveDelayMs = 60_000L)
        val render = RecordingRenderService()
        val manifest = createProject(root, "a", AdjustmentsV1())
        val picker = ScriptedFilePicker(listOf(File(root, "sub/../a.mp4")))
        val dialogs = RecordingDialogs()
        var panel: SwingExportPanel? = null
        try {
            SwingUtilities.invokeAndWait {
                adjustments.load(File(manifest).parent)
                panel = exportPanel(adjustments, render, picker, dialogs)
                panel!!.setProjectManifest(manifest)
                findButton(panel!!, "export-initialize").doClick()
            }

            assertEquals(1, dialogs.warnings.size)
            assertEquals(2, picker.suggestions.size)
            assertTrue(render.jobs.isEmpty())
        } finally {
            SwingUtilities.invokeAndWait { panel?.close() }
            adjustments.close()
            scheduler.shutdownNow()
        }
    }

    /**
     * The author (2026-12-18): when the detection review is not complete, a check shows before the export starts.
     * "Go to review" and Esc start no export; "Go to review" opens the review.
     */
    @Test
    fun aReviewThatIsNotCompleteAsksBeforeTheExport(@TempDir root: File) {
        val scheduler = ScheduledThreadPoolExecutor(1)
        val adjustments = AdjustmentsSession(scheduler, saveDelayMs = 60_000L)
        val render = RecordingRenderService()
        val manifest = createProject(root, "a", AdjustmentsV1())
        val auto = { checked: Boolean -> org.litvin.points.AutoMarkV1(org.litvin.points.AutoKind.RALLY, checked = checked) }
        EdlIO.writeForProjectDir(
            File(manifest).parent,
            EdlV1(
                points = listOf(
                    PointV1(id = "p1", startMs = 0, endMs = 1_000, auto = auto(true)),
                    PointV1(id = "p2", startMs = 2_000, endMs = 3_000, auto = auto(false)),
                ),
            ),
        )
        val picker = ScriptedFilePicker(emptyList())
        val asked = mutableListOf<Pair<Int, Int>>()
        var answer = org.litvin.ui.commons.ExportReviewChoice.REVIEW
        var reviews = 0
        var panel: SwingExportPanel? = null
        try {
            SwingUtilities.invokeAndWait {
                adjustments.load(File(manifest).parent)
                panel = exportPanel(adjustments, render, picker, RecordingDialogs())
                panel!!.exportReviewAsk = org.litvin.ui.commons.ExportReviewAsk { _, open, total ->
                    asked += open to total
                    answer
                }
                panel!!.onGoToReview = { reviews++ }
                panel!!.setProjectManifest(manifest)
                findButton(panel!!, "export-initialize").doClick()
                answer = org.litvin.ui.commons.ExportReviewChoice.CANCEL
                findButton(panel!!, "export-initialize").doClick()
            }

            assertEquals(listOf(1 to 2, 1 to 2), asked)
            assertEquals(1, reviews)
            assertTrue(picker.suggestions.isEmpty())
            assertTrue(render.jobs.isEmpty())
        } finally {
            SwingUtilities.invokeAndWait { panel?.close() }
            adjustments.close()
            scheduler.shutdownNow()
        }
    }

    /** Possible points that are not checked do not make the review incomplete (the user, 2026-12-27): no question before the export. */
    @Test
    fun aFinishedReviewWithOpenPossiblePointsDoesNotAskBeforeTheExport(@TempDir root: File) {
        val scheduler = ScheduledThreadPoolExecutor(1)
        val adjustments = AdjustmentsSession(scheduler, saveDelayMs = 60_000L)
        val manifest = createProject(root, "a", AdjustmentsV1())
        EdlIO.writeForProjectDir(
            File(manifest).parent,
            EdlV1(points = listOf(PointV1(id = "p1", startMs = 0, endMs = 1_000, auto = org.litvin.points.AutoMarkV1(org.litvin.points.AutoKind.RALLY, checked = true)))),
        )
        org.litvin.autodetect.DetectDeclined.addAll(File(manifest).parentFile, listOf(org.litvin.autodetect.DeclinedPoint(
            pointId = "r1", pointStartMs = 2_000, pointEndMs = 3_000, kind = "RALLY", rallyStart = 2.0, rallyEnd = 3.0,
            reason = "fault", removedBy = org.litvin.autodetect.DeclinedPoint.REMOVED_BY_RULE,
        )))
        val picker = ScriptedFilePicker(emptyList())
        var asked = 0
        var panel: SwingExportPanel? = null
        try {
            SwingUtilities.invokeAndWait {
                adjustments.load(File(manifest).parent)
                panel = exportPanel(adjustments, RecordingRenderService(), picker, RecordingDialogs())
                panel!!.exportReviewAsk = org.litvin.ui.commons.ExportReviewAsk { _, _, _ ->
                    asked++
                    org.litvin.ui.commons.ExportReviewChoice.CANCEL
                }
                panel!!.setProjectManifest(manifest)
                findButton(panel!!, "export-initialize").doClick()
            }

            assertEquals(0, asked)
            assertEquals(1, picker.suggestions.size)
        } finally {
            SwingUtilities.invokeAndWait { panel?.close() }
            adjustments.close()
            scheduler.shutdownNow()
        }
    }

    /** The option "Serve faults and lets" is only for "Only points" and "Only favorites". A full video does not show it. */
    @Test
    fun aFullVideoExportDoesNotShowTheServeFaultsOption(@TempDir root: File) {
        val scheduler = ScheduledThreadPoolExecutor(1)
        val adjustments = AdjustmentsSession(scheduler, saveDelayMs = 60_000L)
        val manifest = createProject(root, "a", AdjustmentsV1())
        ScoreIO.writeForProjectDir(File(manifest).parent, ScoreV1(scoringMode = ScoringMode.ADVANCED))
        var panel: SwingExportPanel? = null
        try {
            val shown = mutableListOf<Boolean>()
            SwingUtilities.invokeAndWait {
                adjustments.load(File(manifest).parent)
                panel = newPanel(RecordingRenderService(), adjustments, root)
                panel!!.setProjectManifest(manifest)
                val tile = findNamed(panel!!, "export-serve-clips")
                (findNamed(panel!!, "export-content-points") as JToggleButton).doClick()
                shown += tile.isVisible
                (findNamed(panel!!, "export-content-full") as JToggleButton).doClick()
                shown += tile.isVisible
                (findNamed(panel!!, "export-content-points") as JToggleButton).doClick()
                shown += tile.isVisible
            }

            assertEquals(listOf(true, false, true), shown)
        } finally {
            SwingUtilities.invokeAndWait { panel?.close() }
            adjustments.close()
            scheduler.shutdownNow()
        }
    }

    /** B-91: the arrow shows only for an export of two or more points. */
    @Test
    fun theSeparateVideosMenuShowsOnlyForAnExportOfMoreThanOnePoint(@TempDir root: File) {
        val scheduler = ScheduledThreadPoolExecutor(1)
        val adjustments = AdjustmentsSession(scheduler, saveDelayMs = 60_000L)
        val manifest = createProject(root, "a", AdjustmentsV1())
        fun points(count: Int, favorites: Int) = EdlIO.writeForProjectDir(
            File(manifest).parent,
            EdlV1(points = (1..count).map { PointV1(id = "p$it", startMs = it * 2_000, endMs = it * 2_000 + 1_000, favorite = it <= favorites) }),
        )
        val shown = mutableListOf<Boolean>()
        var panel: SwingExportPanel? = null
        try {
            SwingUtilities.invokeAndWait {
                adjustments.load(File(manifest).parent)
                panel = newPanel(RecordingRenderService(), adjustments, root)
                val menu = findNamed(panel!!, "export-menu")
                fun select(content: String) {
                    (findNamed(panel!!, "export-content-$content") as JToggleButton).doClick()
                    shown += menu.isVisible
                }
                // One point: a separate video is the same as one video.
                panel!!.setProjectManifest(manifest)
                select("points")
                points(count = 3, favorites = 1)
                panel!!.onActivated()
                select("points")
                select("full")
                select("favorites")
                points(count = 3, favorites = 2)
                panel!!.onActivated()
                select("favorites")
            }

            assertEquals(listOf(false, true, false, false, true), shown)
        } finally {
            SwingUtilities.invokeAndWait { panel?.close() }
            adjustments.close()
            scheduler.shutdownNow()
        }
    }

    /** B-91: one job writes all points to a new folder in the folder that the user selects. */
    @Test
    fun theSeparateVideosEntryAddsOneJobForANewFolder(@TempDir root: File) {
        val scheduler = ScheduledThreadPoolExecutor(1)
        val adjustments = AdjustmentsSession(scheduler, saveDelayMs = 60_000L)
        val render = RecordingRenderService()
        val manifest = createProject(root, "a", AdjustmentsV1())
        EdlIO.writeForProjectDir(
            File(manifest).parent,
            EdlV1(
                points = listOf(
                    PointV1(id = "p1", startMs = 0, endMs = 1_000),
                    PointV1(id = "p2", startMs = 2_000, endMs = 3_000, favorite = true),
                    PointV1(id = "p3", startMs = 4_000, endMs = 5_000, favorite = true),
                ),
            ),
        )
        val target = File(root, "out").apply { mkdirs() }
        // An earlier export: the new one must not write to its folder.
        File(target, "a-favs").mkdirs()
        val picker = object : FilePicker {
            var folder: File? = null
            override fun chooseSourceVideo(parent: Component?, title: String, initialDirectory: File?, suggestedFile: File?): File? = null
            override fun chooseExportDestination(parent: Component?, title: String, initialDirectory: File?, suggestedFile: File?): File? =
                error("The export of separate videos asks for a folder")
            override fun chooseExportFolder(parent: Component?, title: String, initialDirectory: File?): File? = folder
        }
        val preferences = ExportSettingsPreferences(MemoryPreferences())
        var refusals = 0
        var panel: SwingExportPanel? = null
        try {
            SwingUtilities.invokeAndWait {
                adjustments.load(File(manifest).parent)
                panel = SwingExportPanel(
                    preferences, render, adjustments, EmptyCompletedRendersRepository, picker, AcceptingDialogs(),
                    CompletableFuture.completedFuture(EncoderCapabilities.NONE),
                )
                panel!!.onNewExportRefused = { refusals++ }
                panel!!.setProjectManifest(manifest)
                (findNamed(panel!!, "export-content-favorites") as JToggleButton).doClick()
                val item = (findNamed(panel!!, "export-menu") as ExportMenuButton).separateItem

                // A cancel of the folder dialog and the expired mode add no export.
                item.doClick()
                picker.folder = target
                panel!!.newExportRefused = true
                item.doClick()
                assertTrue(render.jobs.isEmpty())

                panel!!.newExportRefused = false
                item.doClick()
            }

            val job = render.jobs.single()
            assertEquals(1, refusals)
            assertEquals(File(target, "a-favs_1").absolutePath, job.outputPath)
            assertEquals(mapOf("p2" to 2, "p3" to 3), job.separateVideos?.pointNumbers)
            assertEquals(target.absoluteFile, preferences.loadOutputDirectory())
        } finally {
            SwingUtilities.invokeAndWait { panel?.close() }
            adjustments.close()
            scheduler.shutdownNow()
        }
    }

    private fun exportPanel(
        adjustments: AdjustmentsSession,
        render: RenderService,
        picker: FilePicker,
        dialogs: UserDialogService,
    ) = SwingExportPanel(
        ExportSettingsPreferences(MemoryPreferences()),
        render,
        adjustments,
        EmptyCompletedRendersRepository,
        picker,
        dialogs,
        CompletableFuture.completedFuture(EncoderCapabilities.NONE),
    )

    /** E8-S1: in expired mode, a click on the start button shows the dialog and does not add an export. */
    @Test
    fun inExpiredModeTheStartButtonCallsTheRefusalAndAddsNoExport(@TempDir root: File) {
        val scheduler = ScheduledThreadPoolExecutor(1)
        val adjustments = AdjustmentsSession(scheduler, saveDelayMs = 60_000L)
        val render = RecordingRenderService()
        val manifest = createProject(root, "a", AdjustmentsV1())
        var panel: SwingExportPanel? = null
        var refusals = 0
        try {
            SwingUtilities.invokeAndWait {
                adjustments.load(File(manifest).parent)
                panel = SwingExportPanel(
                    ExportSettingsPreferences(MemoryPreferences()),
                    render,
                    adjustments,
                    EmptyCompletedRendersRepository,
                    FixedFilePicker(File(root, "a-export.mp4")),
                    AcceptingDialogs(),
                    CompletableFuture.completedFuture(EncoderCapabilities.NONE),
                )
                panel!!.setProjectManifest(manifest)
                panel!!.onNewExportRefused = { refusals++ }
                panel!!.newExportRefused = true
                findButton(panel!!, "export-initialize").doClick()

                assertEquals(1, refusals)
                assertTrue(render.jobs.isEmpty())

                // Normal mode again: the same click starts the export.
                panel!!.newExportRefused = false
                findButton(panel!!, "export-initialize").doClick()
            }

            assertEquals(1, refusals)
            assertEquals(1, render.jobs.size)
        } finally {
            SwingUtilities.invokeAndWait { panel?.close() }
            adjustments.close()
            scheduler.shutdownNow()
        }
    }

    @Test
    fun withNoProjectTheLeftColumnShowsANoticeAndTheSettingsShowAfterAProjectOpens(@TempDir root: File) {
        val scheduler = ScheduledThreadPoolExecutor(1)
        val adjustments = AdjustmentsSession(scheduler, saveDelayMs = 60_000L)
        val manifest = createProject(root, "a", AdjustmentsV1())
        var panel: SwingExportPanel? = null
        try {
            SwingUtilities.invokeAndWait {
                panel = newPanel(RecordingRenderService(), adjustments, root)
                assertTrue(findNamed(panel!!, "export-no-project").isVisible)
                assertFalse(isShownInPanel(findButton(panel!!, "export-initialize"), panel!!))

                panel!!.setProjectManifest(manifest)
                assertFalse(findNamed(panel!!, "export-no-project").isVisible)
                assertTrue(isShownInPanel(findButton(panel!!, "export-initialize"), panel!!))

                panel!!.setProjectManifest(null)
                assertTrue(findNamed(panel!!, "export-no-project").isVisible)
            }
        } finally {
            SwingUtilities.invokeAndWait { panel?.close() }
            adjustments.close()
            scheduler.shutdownNow()
        }
    }

    /** B-11 E5-T2: the "Video language" choice. */
    @Test
    fun theVideoLanguageStartsAtTheAppLanguageAndTheProjectKeepsTheSelection(@TempDir root: File) {
        val scheduler = ScheduledThreadPoolExecutor(1)
        val adjustments = AdjustmentsSession(scheduler, saveDelayMs = 60_000L)
        val render = RecordingRenderService()
        val manifestA = createProject(root, "a", AdjustmentsV1())
        val manifestB = createProject(root, "b", AdjustmentsV1())
        var panel: SwingExportPanel? = null
        try {
            SwingUtilities.invokeAndWait {
                adjustments.load(File(manifestA).parent)
                panel = newPanel(render, adjustments, root)
                panel!!.setProjectManifest(manifestA)
                @Suppress("UNCHECKED_CAST")
                val combo = findNamed(panel!!, "export-video-language") as JComboBox<Any>
                assertTrue(isShownInPanel(combo, panel!!))
                assertEquals(AppLanguage.entries.map { it.nativeName }, (0 until combo.itemCount).map { combo.getItemAt(it).toString() })
                assertEquals("English", combo.selectedItem.toString())
                assertNull(ManifestIO.read(manifestA).videoLanguage)

                combo.selectedIndex = AppLanguage.entries.indexOf(AppLanguage.SPANISH_SPAIN)
                assertEquals("es", ManifestIO.read(manifestA).videoLanguage)
                findButton(panel!!, "export-initialize").doClick()

                // Another project has no selection. The first project shows its selection again.
                panel!!.setProjectManifest(manifestB)
                assertEquals("English", combo.selectedItem.toString())
                assertNull(ManifestIO.read(manifestB).videoLanguage)
                panel!!.setProjectManifest(manifestA)
                assertEquals(AppLanguage.SPANISH_SPAIN.nativeName, combo.selectedItem.toString())
            }

            assertEquals("es", render.jobs.single().videoLanguage)
        } finally {
            SwingUtilities.invokeAndWait { panel?.close() }
            adjustments.close()
            scheduler.shutdownNow()
        }
    }

    @Test
    fun withOnlyOneLanguageTheVideoLanguageRowDoesNotShow() {
        SwingUtilities.invokeAndWait {
            assertFalse(VideoLanguageRow({}, listOf(AppLanguage.ENGLISH)).isVisible)
            assertTrue(VideoLanguageRow({}).isVisible)
        }
    }

    @Test
    fun aChangeOfTheVideoLanguageInCodeIsNotASelection() {
        SwingUtilities.invokeAndWait {
            val selections = mutableListOf<AppLanguage>()
            val row = VideoLanguageRow({ selections += it })

            row.language = AppLanguage.SPANISH_LATIN_AMERICA

            assertEquals(AppLanguage.SPANISH_LATIN_AMERICA, row.language)
            assertEquals(emptyList(), selections)
        }
    }

    @Test
    fun thePanelReportsTheNumberOfRunningAndQueuedExports(@TempDir root: File) {
        val scheduler = ScheduledThreadPoolExecutor(1)
        val adjustments = AdjustmentsSession(scheduler, saveDelayMs = 60_000L)
        val render = RecordingRenderService()
        val counts = mutableListOf<Int>()
        var panel: SwingExportPanel? = null
        try {
            SwingUtilities.invokeAndWait {
                panel = newPanel(render, adjustments, root)
                panel!!.onActiveExportCountChanged = { counts += it }
            }
            val running = job("running").apply { status = RenderStatus.RUNNING }
            render.push(ActiveQueueSnapshot(current = running, queued = listOf(job("q1"), job("q2"))))
            SwingUtilities.invokeAndWait { }
            render.push(ActiveQueueSnapshot(current = running.copy(status = RenderStatus.COMPLETED), queued = emptyList()))
            SwingUtilities.invokeAndWait { }

            assertEquals(listOf(0, 3, 0), counts)
            assertEquals(0, panel!!.activeExportCount)
        } finally {
            SwingUtilities.invokeAndWait { panel?.close() }
            adjustments.close()
            scheduler.shutdownNow()
        }
    }

    private fun newPanel(render: RenderService, adjustments: AdjustmentsSession, root: File) = SwingExportPanel(
        ExportSettingsPreferences(MemoryPreferences()),
        render,
        adjustments,
        EmptyCompletedRendersRepository,
        FixedFilePicker(File(root, "export.mp4")),
        AcceptingDialogs(),
        CompletableFuture.completedFuture(EncoderCapabilities.NONE),
    )

    private fun job(id: String) = RenderJob(
        id = id,
        sourcePath = "in.mp4",
        presetId = "p",
        outWidth = 1280,
        outHeight = 720,
        encoderLabel = "x264",
        idleTrim = true,
        outputPath = "$id.mp4",
    )

    /** True when [component] and all its parents up to [panel] are visible. A hidden card hides its children. */
    private fun isShownInPanel(component: Component, panel: Component): Boolean {
        var current: Component? = component
        while (current != null && current !== panel) {
            if (!current.isVisible) return false
            current = current.parent
        }
        return current === panel
    }

    private fun findNamed(root: Component, name: String): Component =
        checkNotNull(findNamedOrNull(root, name)) { "No component named $name" }

    private fun findNamedOrNull(root: Component, name: String): Component? {
        if (root.name == name) return root
        if (root !is Container) return null
        return root.components.firstNotNullOfOrNull { findNamedOrNull(it, name) }
    }

    private fun createProject(root: File, name: String, projectAdjustments: AdjustmentsV1): String {
        val dir = File(root, name).apply { mkdirs() }
        val video = File(root, "$name.mp4").apply { writeText("video") }
        val manifestPath = ManifestIO.manifestFilePath(dir.absolutePath)
        ManifestIO.write(
            manifestPath,
            ProjectManifestV1(
                id = name,
                name = name,
                createdAt = "2026-10-02T00:00:00Z",
                lastOpenedAt = "2026-10-02T00:00:00Z",
                sourceVideo = video.absolutePath,
            ),
        )
        EdlIO.writeForProjectDir(dir.absolutePath, EdlV1(points = listOf(PointV1(id = "p1", startMs = 0, endMs = 1_000))))
        AdjustmentsIO.writeForProjectDir(dir.absolutePath, projectAdjustments)
        return manifestPath
    }

    private class ChoiceDialogs(private val answer: (List<String>) -> Int) : UserDialogService {
        val messages = mutableListOf<String>()
        override fun showInfo(parent: Component?, message: String, title: String) = Unit
        override fun showError(parent: Component?, message: String, title: String) = error("$title: $message")
        override fun confirm(parent: Component?, message: String, title: String) = true
        override fun showErrorChoice(parent: Component?, message: String, title: String, buttons: List<String>, primary: Int, cancel: Int): Int {
            messages += "$title|$message|${buttons[primary]}"
            return answer(buttons)
        }
    }

    private fun failedJob(id: String, encoder: org.litvin.export.ExportEncoder, error: String) =
        job(id).copy(encoderLabel = encoder.jobLabel, sourcePath = "match.mp4").apply {
            status = org.litvin.RenderStatus.FAILED
            org.litvin.export.ExportFailureAdvice.describeExit(this, 1, error, freeBytes = 1)
        }

    /** Pushes the failed [jobs] to a new panel, two times each like the render queue, and then calls [check]. */
    private fun withFailedExports(
        dialogs: ChoiceDialogs, settings: ExportSettingsPreferences, vararg jobs: RenderJob,
        check: (SwingExportPanel, RecordingRenderService, List<String>) -> Unit,
    ) {
        val render = RecordingRenderService()
        val reports = mutableListOf<String>()
        val scheduler = ScheduledThreadPoolExecutor(1)
        val adjustments = AdjustmentsSession(scheduler, saveDelayMs = 60_000L)
        var panel: SwingExportPanel? = null
        try {
            SwingUtilities.invokeAndWait {
                panel = SwingExportPanel(
                    settings, render, adjustments, EmptyCompletedRendersRepository, FixedFilePicker(File("out.mp4")), dialogs,
                    CompletableFuture.completedFuture(
                        EncoderCapabilities(setOf("h264_nvenc"), "h264_nvenc"),
                    ),
                )
                panel!!.onReportFailure = { reports += it.id }
            }
            jobs.forEach { job -> repeat(2) { render.push(ActiveQueueSnapshot(current = job, queued = emptyList())) } }
            render.push(ActiveQueueSnapshot(current = null, queued = emptyList()))
            SwingUtilities.invokeAndWait { }
            SwingUtilities.invokeAndWait { check(panel!!, render, reports) }
        } finally {
            SwingUtilities.invokeAndWait { panel?.close() }
            adjustments.close()
            scheduler.shutdownNow()
        }
    }

    @Test
    fun `a failed export tells the cause and the steps, and stays in the list until the user removes it`() {
        val dialogs = ChoiceDialogs { it.indexOf("Close") }
        val settings = ExportSettingsPreferences(MemoryPreferences())
        val disk = failedJob("disk", org.litvin.export.ExportEncoder.NVENC, "No space left on device")
        withFailedExports(dialogs, settings, disk) { panel, render, reports ->
            val message = dialogs.messages.single()
            listOf(disk.failureReason!!, disk.failureSteps!!, disk.failureDetail!!).forEach { assertTrue(it in message, message) }
            assertTrue(message.endsWith("|Export again"), message)
            assertEquals(emptyList(), reports)
            assertFalse(settings.loadAlwaysSoftware(), "a different encoder does not help on a full disk")

            assertTrue(isShownInPanel(findNamed(panel, "export-failed-disk-error"), panel))
            findButton(panel, "export-failed-disk-report").doClick()
            assertEquals(listOf("disk"), reports)
            findButton(panel, "export-failed-disk-remove").doClick()
            assertEquals(null, findNamedOrNull(panel, "export-failed-disk-error"))
            assertTrue(render.jobs.isEmpty())
        }
    }

    @Test
    fun `an unknown error of a hardware encoder selects the software encoder, and a new try uses it`() {
        val dialogs = ChoiceDialogs { it.indexOf("Export again") }
        val settings = ExportSettingsPreferences(MemoryPreferences())
        withFailedExports(dialogs, settings, failedJob("a", org.litvin.export.ExportEncoder.NVENC, "Something new")) { panel, render, reports ->
            val message = dialogs.messages.single()
            listOf("NVIDIA NVENC", "software encoder", "Something new", "Settings").forEach { assertTrue(it in message, message) }
            assertTrue(settings.loadAlwaysSoftware())
            assertEquals(org.litvin.export.ExportEncoder.SOFTWARE.jobLabel, render.jobs.single().encoderLabel)
            assertEquals(null, findNamedOrNull(panel, "export-failed-a-error"), "the new try takes the place of the failed export")
            assertEquals(emptyList(), reports)

            // The user goes back to the graphics card.
            (findNamed(panel, "export-encoder-h264_nvenc") as javax.swing.AbstractButton).doClick()
            assertFalse(settings.loadAlwaysSoftware())
        }
    }

    @Test
    fun `an unknown error of the software encoder offers the report first`() {
        val dialogs = ChoiceDialogs { it.indexOf("Send a report") }
        val settings = ExportSettingsPreferences(MemoryPreferences())
        withFailedExports(dialogs, settings, failedJob("x", org.litvin.export.ExportEncoder.SOFTWARE, "Something new")) { _, _, reports ->
            assertTrue(dialogs.messages.single().endsWith("|Send a report"))
            assertEquals(listOf("x"), reports)
            assertFalse(settings.loadAlwaysSoftware())
        }
    }

    @Test
    fun `a disk with not enough space asks the user before the export`(@TempDir root: File) {
        val scheduler = ScheduledThreadPoolExecutor(1)
        val adjustments = AdjustmentsSession(scheduler, saveDelayMs = 60_000L)
        val render = RecordingRenderService()
        val manifest = createProject(root, "a", AdjustmentsV1())
        val questions = mutableListOf<String>()
        var answer = false
        val dialogs = object : UserDialogService {
            override fun showInfo(parent: Component?, message: String, title: String) = Unit
            override fun showError(parent: Component?, message: String, title: String) = error("$title: $message")
            override fun confirm(parent: Component?, message: String, title: String) = answer.also { questions += message }
        }
        var panel: SwingExportPanel? = null
        try {
            SwingUtilities.invokeAndWait {
                adjustments.load(File(manifest).parent)
                panel = exportPanel(adjustments, render, FixedFilePicker(File(root, "out.mp4")), dialogs)
                panel!!.diskShortage = { org.litvin.export.ExportDiskSpace.Shortage(40_000_000_000, 3_000_000_000, 20_000_000_000) }
                panel!!.setProjectManifest(manifest)
                findButton(panel!!, "export-initialize").doClick()
            }
            assertEquals(0, render.jobs.size)
            assertTrue("40" in questions.single() && "3" in questions.single(), questions.single())

            answer = true
            SwingUtilities.invokeAndWait { findButton(panel!!, "export-initialize").doClick() }
            assertEquals(1, render.jobs.size)
        } finally {
            SwingUtilities.invokeAndWait { panel?.close() }
            adjustments.close()
            scheduler.shutdownNow()
        }
    }

    private fun findButton(root: Component, name: String): JButton =
        checkNotNull(findButtonOrNull(root, name)) { "No button named $name" }

    private fun findButtonOrNull(root: Component, name: String): JButton? {
        if (root is JButton && root.name == name) return root
        if (root !is Container) return null
        return root.components.firstNotNullOfOrNull { findButtonOrNull(it, name) }
    }

    private class RecordingRenderService : RenderService {
        val jobs = mutableListOf<RenderJob>()
        private val observers = mutableListOf<(ActiveQueueSnapshot) -> Unit>()
        fun push(snapshot: ActiveQueueSnapshot) = observers.forEach { it(snapshot) }
        override fun enqueue(job: RenderJob) { jobs += job }
        override fun cancelCurrent() = Unit
        override fun cancelQueued(jobId: String) = false
        override fun observe(observer: (ActiveQueueSnapshot) -> Unit): AutoCloseable {
            observers += observer
            observer(ActiveQueueSnapshot(current = null, queued = emptyList()))
            return AutoCloseable { observers -= observer }
        }
        override fun close() = Unit
    }

    private object EmptyCompletedRendersRepository : CompletedRendersRepository {
        override fun loadAll() = emptyList<CompletedRender>()
        override fun append(job: RenderJob) = Unit
        override fun clear() = Unit
    }

    private class FixedFilePicker(private val destination: File) : FilePicker {
        override fun chooseSourceVideo(parent: Component?, title: String, initialDirectory: File?, suggestedFile: File?): File? = null
        override fun chooseExportDestination(parent: Component?, title: String, initialDirectory: File?, suggestedFile: File?): File =
            destination
    }

    /** Gives the files in order, then null (cancel). Records the suggested file of each call. */
    private class ScriptedFilePicker(files: List<File>) : FilePicker {
        private val remaining = ArrayDeque(files)
        val suggestions = mutableListOf<File>()
        override fun chooseSourceVideo(parent: Component?, title: String, initialDirectory: File?, suggestedFile: File?): File? = null
        override fun chooseExportDestination(parent: Component?, title: String, initialDirectory: File?, suggestedFile: File?): File? {
            suggestions += checkNotNull(suggestedFile)
            return remaining.removeFirstOrNull()
        }
    }

    private class RecordingDialogs : UserDialogService {
        val warnings = mutableListOf<String>()
        override fun showInfo(parent: Component?, message: String, title: String) = Unit
        override fun showWarning(parent: Component?, message: String, title: String) { warnings += message }
        override fun showError(parent: Component?, message: String, title: String) = error("$title: $message")
        override fun confirm(parent: Component?, message: String, title: String): Boolean = true
    }

    private class AcceptingDialogs : UserDialogService {
        override fun showInfo(parent: Component?, message: String, title: String) = Unit
        override fun showError(parent: Component?, message: String, title: String) = error("$title: $message")
        override fun confirm(parent: Component?, message: String, title: String): Boolean = true
    }

    private class MemoryPreferences : AbstractPreferences(null, "") {
        private val values = mutableMapOf<String, String>()
        override fun putSpi(key: String, value: String) { values[key] = value }
        override fun getSpi(key: String): String? = values[key]
        override fun removeSpi(key: String) { values.remove(key) }
        override fun removeNodeSpi() = Unit
        override fun keysSpi(): Array<String> = values.keys.toTypedArray()
        override fun childrenNamesSpi(): Array<String> = emptyArray()
        override fun childSpi(name: String) = MemoryPreferences()
        override fun syncSpi() = Unit
        override fun flushSpi() = Unit
    }
}
