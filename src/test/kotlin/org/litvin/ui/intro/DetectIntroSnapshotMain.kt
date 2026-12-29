package org.litvin.ui.intro

import org.litvin.i18n.AppLanguage
import org.litvin.i18n.I18n
import org.litvin.i18n.Messages
import java.awt.Component
import java.awt.Container
import java.awt.Graphics
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.JFrame
import javax.swing.JPanel
import javax.swing.SwingUtilities
import kotlin.math.ceil
import kotlin.system.exitProcess

/**
 * The intro window: first the poster with the play button, then the video (the poster frame in the place of the mpv
 * picture, with the first subtitle on it). It writes `<out>/detect-intro-<poster|playing>-<lang>-<scale>.png`.
 * Usage: DetectIntroSnapshotMain <out>; -Dwizard.languages=en.
 */
object DetectIntroSnapshotMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val out = File(args[0]).apply { mkdirs() }
        val code = System.getProperty("wizard.languages") ?: "en"
        I18n.install(Messages.of(AppLanguage.entries.first { it.code == code }))
        SwingUtilities.invokeAndWait {
            org.litvin.ui.commons.AppLook.start(org.litvin.ui.commons.AppTheme.DEFAULT)
            org.litvin.ui.commons.AppLook.installBaseFont()
            val still = DetectIntroMedia.still()
            // The picture of mpv: the first frame with the first subtitle, as mpv shows it
            val picture = object : JPanel() {
                override fun paintComponent(g: Graphics) {
                    val g2 = g.create() as java.awt.Graphics2D
                    g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
                    g2.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
                    g2.drawImage(still, 0, 0, width, height, null)
                    val text = org.litvin.i18n.tr("intro.cue.1").replace("*", "")
                    g2.font = org.litvin.ui.commons.UiKit.font(19f, org.litvin.ui.commons.UiKit.Weight.SEMIBOLD)
                    val w = g2.fontMetrics.stringWidth(text)
                    val x = (width - w) / 2
                    val y = height - 26
                    g2.color = java.awt.Color.BLACK
                    for (dx in -2..2) for (dy in -2..2) g2.drawString(text, x + dx, y + dy)
                    g2.color = java.awt.Color.WHITE
                    g2.drawString(text, x, y)
                    g2.dispose()
                }
            }
            val owner = JFrame()
            val player = IntroFakePlayer(picture)
            val dialog = DetectIntroDialog(owner, player, File("detect-intro.mp4"), null, still)
            dialog.addNotify()
            fun shot(state: String) {
                dialog.validate()
                fun lay(c: Component) {
                    c.doLayout()
                    if (c is Container) c.components.forEach(::lay)
                }
                repeat(2) { lay(dialog) }
                val root = dialog.rootPane
                val scale = dialog.graphicsConfiguration.defaultTransform.scaleX
                val image = BufferedImage(ceil(root.width * scale).toInt(), ceil(root.height * scale).toInt(), BufferedImage.TYPE_INT_RGB)
                val g = image.createGraphics()
                g.scale(scale, scale)
                root.printAll(g)
                g.dispose()
                val file = File(out, "detect-intro-$state-$code-${(scale * 100).toInt()}.png")
                ImageIO.write(image, "png", file)
                println("${file.name}: window ${dialog.width}x${dialog.height}")
            }
            shot("poster")
            dialog.play()
            shot("playing")
            dialog.close()
            owner.dispose()
        }
        exitProcess(0)
    }
}
