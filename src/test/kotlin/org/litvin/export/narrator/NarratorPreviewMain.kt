package org.litvin.export.narrator

import org.litvin.AssOverlayWriter
import org.litvin.OverlaySpan
import org.litvin.ScoreboardComponent
import org.litvin.ScoreboardDisplay
import org.litvin.narration.NarrationCue
import org.litvin.narration.NarrationLine
import org.litvin.narration.NarrationPlace
import org.litvin.scoring.NarratorLevel
import org.litvin.scoring.NarratorPopupStyle
import org.litvin.scoring.NarratorTagStyle
import org.litvin.scoring.ScoreboardPosition
import org.litvin.scoring.ScoreboardSettingsV1
import org.litvin.scoring.ScoreboardStyleId
import org.litvin.ui.tabs.points.ui.ScoreboardSettingsDialog
import java.awt.Component
import java.awt.Container
import java.awt.Window
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.AbstractButton
import javax.swing.SwingUtilities

/**
 * Makes pictures of the narrator (B-71) without the app:
 * - `tags-*.ass`: ASS files of 1920 × 1080 with a tag and a pop-up, in all styles and corners. Burn them with
 *   FFmpeg to see what the export shows, also in the animations.
 * - `dialog-*.png`: the "Scoreboard settings" window with the "Narrator" tab.
 *
 * Run it from the repository root. The argument is the output folder:
 * ```
 * mvn -q test-compile exec:java -Dexec.classpathScope=test -Dapp.mainClass=org.litvin.export.narrator.NarratorPreviewMainKt "-Dexec.args=target/narrator-preview"
 * ```
 */
fun main(args: Array<String>) {
    val out = File(args.firstOrNull() ?: "target/narrator-preview").apply { mkdirs() }
    writeAss(out)
    val pictures = runCatching { SwingUtilities.invokeAndWait {
        com.formdev.flatlaf.FlatDarkLaf.setup()
        dialogPicture(File(out, "dialog-scoreboard.png"), ScoreboardSettingsV1(), narrator = false)
        dialogPicture(File(out, "dialog-off.png"), ScoreboardSettingsV1(), narrator = true)
        dialogPicture(File(out, "dialog-narrator.png"), ScoreboardSettingsV1(narratorLevel = NarratorLevel.NARRATOR), narrator = true)
    } }
    pictures.exceptionOrNull()?.printStackTrace()
    println("Narrator pictures: ${out.absolutePath}")
    System.exit(if (pictures.isSuccess) 0 else 1)
}

private const val STEP_MS = 5_000L

private fun sample(index: Int) = OverlaySpan(
    startMs = index * STEP_MS, endMs = (index + 1) * STEP_MS, text = "",
    p1Name = "Anna", p2Name = "Maria", p1ColorHex = "#4DA3FF", p2ColorHex = "#FF6B6B",
    p1Pts = 2, p2Pts = 3, gamesP1 = 3, gamesP2 = 4, completedSets = listOf(6 to 4), server = 1,
)

private fun writeAss(out: File) {
    val popup = NarrationLine("5 points in a row", "5", "Maria", 2)
    var index = 0
    val styles = listOf(ScoreboardStyleId.BROADCAST, ScoreboardStyleId.STADIUM)
    for (style in styles) for (tag in NarratorTagStyle.entries) for (position in ScoreboardPosition.entries) {
        val popupStyle = NarratorPopupStyle.entries[index % 2]
        val settings = ScoreboardSettingsV1(style = style, narratorTag = tag, narratorPopup = popupStyle, position = position)
        val line = if (position == ScoreboardPosition.TOP_RIGHT) NarrationLine("BREAK", player = 2, good = true) else NarrationLine("BREAK POINT", "2", player = 2)
        val span = sample(0).copy(
            serveMark = if (position == ScoreboardPosition.BOTTOM_LEFT) "2ND SERVE" else null,
            narration = listOf(
                NarrationCue(NarrationPlace.TAG, line, 0, 4_500), NarrationCue(NarrationPlace.POPUP, popup, 300, 4_300),
            ),
        )
        AssOverlayWriter.write(File(out, "tags-%02d.ass".format(index++)), listOf(span), 1920, 1080, settings)
    }
}

private fun dialogPicture(file: File, settings: ScoreboardSettingsV1, narrator: Boolean) {
    val display: ScoreboardDisplay = ScoreboardComponent.display(sample(0))
    val dialog = ScoreboardSettingsDialog.create(null, settings, display)
    dialog.setLocation(-4000, 0)
    dialog.modalityType = java.awt.Dialog.ModalityType.MODELESS
    dialog.isVisible = true
    if (narrator) (find(dialog, "scoreboard-page-1") as AbstractButton).doClick(0)
    // The second sample moment of the preview has a tag and a pop-up.
    if (narrator) Thread.sleep(6_600)
    dialog.validate()
    layoutAll(dialog)
    val image = BufferedImage(dialog.width, dialog.height, BufferedImage.TYPE_INT_RGB)
    val g = image.createGraphics()
    dialog.contentPane.printAll(g)
    g.dispose()
    ImageIO.write(image, "png", file)
    (dialog as Window).dispose()
}

private fun layoutAll(component: Component) {
    component.doLayout()
    (component as? Container)?.components?.forEach(::layoutAll)
}

private fun find(root: Container, name: String): Component? = root.components.firstNotNullOfOrNull {
    if (it.name == name) it else (it as? Container)?.let { child -> find(child, name) }
}
