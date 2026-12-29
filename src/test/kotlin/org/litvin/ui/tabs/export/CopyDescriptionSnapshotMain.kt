package org.litvin.ui.tabs.export

import org.litvin.ActiveQueueSnapshot
import org.litvin.CompletedRender
import org.litvin.RenderJob
import org.litvin.export.CompletedRendersRepository
import org.litvin.export.RenderService
import org.litvin.export.description.VideoDescriptionTexts
import org.litvin.i18n.AppLanguage
import org.litvin.i18n.I18n
import org.litvin.i18n.Messages
import org.litvin.ui.commons.AppLook
import org.litvin.ui.commons.AppTheme
import org.litvin.ui.commons.UserDialogService
import java.awt.Component
import java.awt.Container
import java.awt.Dimension
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.JFrame
import javax.swing.SwingUtilities

/**
 * One PNG of the exports table with the menu of the copy button, for each language of -Dexport.languages (default: all).
 * args[0] is the folder of the PNGs.
 */
object CopyDescriptionSnapshotMain {
    private const val SCALE = 2

    @JvmStatic
    fun main(args: Array<String>) {
        val out = File(args[0]).apply { mkdirs() }
        val languages = System.getProperty("export.languages")?.split(",")?.map(String::trim) ?: AppLanguage.entries.map { it.code }
        SwingUtilities.invokeAndWait { AppLook.start(AppTheme.DEFAULT) }
        for (code in languages) {
            I18n.install(Messages.of(AppLanguage.entries.first { it.code == code }))
            SwingUtilities.invokeAndWait { picture(File(out, "copy-description-$code.png")) }
        }
        System.exit(0)
    }

    private fun picture(file: File) {
        val table = ExportsTable(NoRenders, Completed, NoDialogs, copyToClipboard = {}, onCancelActive = {})
        table.refreshCompletedFromStore()
        val frame = JFrame().apply {
            contentPane.add(table)
            contentPane.preferredSize = Dimension(900, 440)
            pack()
        }
        val copy = all(table).filterIsInstance<CopyDescriptionButton>().first()
        val popup = copy.popup!!
        popup.size = popup.preferredSize
        popup.doLayout()
        popup.components.forEach { it.doLayout() }
        val at = SwingUtilities.convertPoint(copy, copy.width - popup.width, copy.height + 4, table)
        val image = BufferedImage(table.width * SCALE, table.height * SCALE, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.scale(SCALE.toDouble(), SCALE.toDouble())
        table.printAll(g)
        g.translate(at.x, at.y)
        popup.printAll(g)
        g.dispose()
        ImageIO.write(image, "png", file)
        frame.dispose()
    }

    private fun all(root: Component): List<Component> =
        listOf(root) + ((root as? Container)?.components?.flatMap { all(it) } ?: emptyList())

    private object Completed : CompletedRendersRepository {
        private fun render(id: String, name: String, texts: VideoDescriptionTexts?) = CompletedRender(
            id = id, projectName = "Ann - Ben", outputPath = "/videos/$name", fileName = name, encoderLabel = "H.264", outWidth = 1920,
            outHeight = 1080, bytesWritten = 1_200_000_000, idleTrim = true, includeScoreboard = true, pointCount = 92,
            createdAtEpochMs = 1_790_000_000_000, description = texts,
        )
        override fun loadAll() = listOf(
            render("1", "ann-ben.mp4", VideoDescriptionTexts("with", "without")),
            render("2", "older-version.mp4", null),
        )
        override fun append(job: RenderJob) = Unit
        override fun clear() = Unit
    }

    private object NoRenders : RenderService {
        override fun enqueue(job: RenderJob) = Unit
        override fun cancelCurrent() = Unit
        override fun cancelQueued(jobId: String) = false
        override fun observe(observer: (ActiveQueueSnapshot) -> Unit) = AutoCloseable { }
        override fun close() = Unit
    }

    private object NoDialogs : UserDialogService {
        override fun showInfo(parent: Component?, message: String, title: String) = Unit
        override fun showError(parent: Component?, message: String, title: String) = Unit
        override fun confirm(parent: Component?, message: String, title: String) = false
    }
}
