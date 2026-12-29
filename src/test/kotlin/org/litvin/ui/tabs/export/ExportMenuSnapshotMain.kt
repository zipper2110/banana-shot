package org.litvin.ui.tabs.export

import org.litvin.ActiveQueueSnapshot
import org.litvin.CompletedRender
import org.litvin.RenderJob
import org.litvin.adjustments.AdjustmentsSession
import org.litvin.export.CompletedRendersRepository
import org.litvin.export.EncoderCapabilities
import org.litvin.export.RenderService
import org.litvin.i18n.AppLanguage
import org.litvin.i18n.I18n
import org.litvin.i18n.Messages
import org.litvin.points.EdlIO
import org.litvin.points.EdlV1
import org.litvin.points.PointV1
import org.litvin.projects.ManifestIO
import org.litvin.projects.ProjectManifestV1
import org.litvin.ui.commons.FilePicker
import org.litvin.ui.commons.UserDialogService
import java.awt.Component
import java.awt.Container
import java.awt.Dimension
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.prefs.Preferences
import javax.imageio.ImageIO
import javax.swing.JComponent
import javax.swing.JFrame
import javax.swing.JPopupMenu
import javax.swing.SwingUtilities
import kotlin.io.path.createTempDirectory

/**
 * The fit check of the start button of the Export tab with its arrow (B-91), and of the menu of the arrow, in each
 * language of -Dexport.languages (default: all). Each language gives two PNGs in args[0]: the left column with the
 * "Start export" text and the menu, without and with the mouse on the entry. The check also uses the "Enqueue export" text.
 */
object ExportMenuSnapshotMain {
    private const val SCALE = 2

    @JvmStatic
    fun main(args: Array<String>) {
        SwingUtilities.invokeAndWait { org.litvin.ui.commons.AppLook.start(org.litvin.ui.commons.AppTheme.DEFAULT) }
        val out = File(args[0]).apply { mkdirs() }
        val languages = System.getProperty("export.languages")?.split(",")?.map(String::trim) ?: AppLanguage.entries.map { it.code }
        val work = createTempDirectory("export-menu").toFile()
        val preferences = Preferences.userRoot().node("bananashot-export-menu-snapshot")
        var problems = 0
        try {
            val manifest = project(work)
            for (code in languages) {
                I18n.install(Messages.of(AppLanguage.entries.first { it.code == code }))
                SwingUtilities.invokeAndWait { problems += page(out, code, manifest, ExportSettingsPreferences(preferences)) }
            }
        } finally {
            preferences.removeNode()
            work.deleteRecursively()
        }
        println(if (problems == 0) "ALL FIT" else "$problems FIT PROBLEMS")
        System.exit(if (problems == 0) 0 else 1)
    }

    private fun page(out: File, code: String, manifest: String, preferences: ExportSettingsPreferences): Int {
        val scheduler = ScheduledThreadPoolExecutor(1)
        val adjustments = AdjustmentsSession(scheduler, saveDelayMs = 60_000L)
        val panel = SwingExportPanel(
            preferences, FakeRenderService(), adjustments, NoCompletedRenders, NoFilePicker, NoDialogs,
            CompletableFuture.completedFuture(EncoderCapabilities.NONE),
            previewPlayers = { error("The snapshot does not open the preview") },
        )
        panel.setProjectManifest(manifest)
        val frame = JFrame().apply {
            contentPane.add(panel)
            contentPane.preferredSize = Dimension(1280, 700)
            pack()
        }
        fun <T : Component> find(name: String, type: Class<T>): T = all(panel).first { it.name == name }.let(type::cast)
        val start = find("export-initialize", StartExportButton::class.java)
        val menu = find("export-menu", ExportMenuButton::class.java)
        val preview = find("export-preview-open", JComponent::class.java)
        var found = 0
        fun check(state: String) {
            frame.validate()
            val fits = menu.isVisible && start.width >= start.naturalWidth() && preview.width >= preview.preferredSize.width
            println(
                "$code $state: start ${start.width} of ${start.naturalWidth()}, preview ${preview.width} of ${preview.preferredSize.width}; " +
                    if (fits) "all fits" else "PROBLEM",
            )
            if (!fits) found++
        }
        check("start")
        val popup = menu.separateItem.parent as JPopupMenu
        val menuBounds = menu.menuBounds()
        popup.size = menuBounds.size
        popup.doLayout()
        menu.separateItem.doLayout()
        val column = generateSequence(start as Component) { it.parent }.first { it.parent?.parent === panel }
        val at = SwingUtilities.convertPoint(menu, menuBounds.location, column)
        for (hover in listOf(false, true)) {
            menu.separateItem.model.isArmed = hover
            val image = BufferedImage(column.width * SCALE, column.height * SCALE, BufferedImage.TYPE_INT_RGB)
            val g = image.createGraphics()
            g.scale(SCALE.toDouble(), SCALE.toDouble())
            column.printAll(g)
            g.translate(at.x, at.y)
            popup.printAll(g)
            g.dispose()
            ImageIO.write(image, "png", File(out, if (hover) "export-menu-$code-hover.png" else "export-menu-$code.png"))
        }
        if (at.x < 0) {
            println("$code: the menu is wider than the column")
            found++
        }
        start.text = org.litvin.i18n.tr("export.enqueue")
        start.parent.revalidate()
        check("enqueue")
        frame.dispose()
        panel.close()
        adjustments.close()
        scheduler.shutdownNow()
        return found
    }

    private fun all(root: Component): List<Component> =
        listOf(root) + ((root as? Container)?.components?.flatMap { all(it) } ?: emptyList())

    private fun project(work: File): String {
        val dir = File(work, "Match").apply { mkdirs() }
        val video = File(work, "match.mp4").apply { writeText("video") }
        val path = ManifestIO.manifestFilePath(dir.absolutePath)
        ManifestIO.write(
            path,
            ProjectManifestV1(
                id = "match", name = "Match", createdAt = "2026-12-26T00:00:00Z", lastOpenedAt = "2026-12-26T00:00:00Z",
                sourceVideo = video.absolutePath,
            ),
        )
        EdlIO.writeForProjectDir(dir.absolutePath, EdlV1(points = (0..11).map { PointV1(id = "p$it", startMs = it * 30_000, endMs = it * 30_000 + 9_000) }))
        return path
    }

    private class FakeRenderService : RenderService {
        override fun enqueue(job: RenderJob) = Unit
        override fun cancelCurrent() = Unit
        override fun cancelQueued(jobId: String) = false
        override fun observe(observer: (ActiveQueueSnapshot) -> Unit): AutoCloseable {
            observer(ActiveQueueSnapshot(current = null, queued = emptyList()))
            return AutoCloseable { }
        }
        override fun close() = Unit
    }

    private object NoCompletedRenders : CompletedRendersRepository {
        override fun loadAll(): List<CompletedRender> = emptyList()
        override fun append(job: RenderJob) = Unit
        override fun clear() = Unit
    }

    private object NoFilePicker : FilePicker {
        override fun chooseSourceVideo(parent: Component?, title: String, initialDirectory: File?, suggestedFile: File?): File? = null
        override fun chooseExportDestination(parent: Component?, title: String, initialDirectory: File?, suggestedFile: File?): File? = null
    }

    private object NoDialogs : UserDialogService {
        override fun showInfo(parent: Component?, message: String, title: String) = Unit
        override fun showError(parent: Component?, message: String, title: String) = Unit
        override fun confirm(parent: Component?, message: String, title: String): Boolean = false
    }
}
