package org.litvin.ui.tabs.points.detect

import org.litvin.i18n.AppLanguage
import org.litvin.i18n.I18n
import org.litvin.i18n.Messages
import org.litvin.i18n.tr
import org.litvin.ui.UiStyles
import org.litvin.ui.commons.Palette
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Component
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.Area
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.BorderFactory
import javax.swing.BoxLayout
import javax.swing.Icon
import javax.swing.JComponent
import javax.swing.JFrame
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.SwingUtilities
import kotlin.math.ceil

/**
 * DRAFT (the manager, 2026-12-19): 3 options for the sidebar icon of the Detect tab, close to the laptop picture of
 * step 1. Each option is drawn on a 24-unit grid as the Material icons of the other sidebar buttons (filled parts and
 * 2-unit lines), at 20 px in lime. The program paints, for each option, a part of the sidebar with Detect not selected
 * and selected, and the step 1 picture next to them, into `<out>/detect-icon-options-<scale>.png`.
 * Start it once with -Dsun.java2d.uiScale=1.0 and once with 1.25. Usage: DetectIconSnapshotMain <out folder>.
 */
object DetectIconSnapshotMain {
    /**
     * The options: A a laptop with point marks, B a timeline with point marks and a spark, C a screen with play. The
     * court options (the author, 2026-12-19): D a court from above with the chip of step 1, E a court in perspective
     * with the chip, F a court from above with a spark, G a court from above in the corner marks of a camera view.
     */
    enum class Option { A, B, C, D, E, F, G }

    /** The icon of [option] at [size] px in [color]. */
    class DetectIcon(private val option: Option, private val size: Int = 20, private val color: Color = Palette.LIME) : Icon {
        override fun getIconWidth() = size
        override fun getIconHeight() = size

        override fun paintIcon(c: Component?, g: Graphics, x: Int, y: Int) {
            val g2 = g.create() as Graphics2D
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
                g2.translate(x, y)
                g2.scale(size / 24.0, size / 24.0)
                g2.color = color
                g2.stroke = BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                when (option) {
                    Option.A -> laptop(g2)
                    Option.B -> timeline(g2)
                    Option.C -> screen(g2)
                    Option.D -> badged(g2, flatCourt(), chip(19.0, 18.5))
                    Option.E -> badged(g2, perspectiveCourt(), chip(19.0, 18.5))
                    Option.F -> badged(g2, flatCourt(), spark(19.0, 18.5, 5.0))
                    Option.G -> framedCourt(g2)
                }
            } finally {
                g2.dispose()
            }
        }

        private fun line(stroke: Float, build: Path2D.Double.() -> Unit): Area =
            Area(BasicStroke(stroke, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND).createStrokedShape(Path2D.Double().apply(build)))

        /** A court from above, the long side across: the outline, the net, the service lines and the center line. */
        private fun flatCourt(): Area = Area().apply {
            add(Area(BasicStroke(1.8f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER).createStrokedShape(java.awt.geom.Rectangle2D.Double(2.0, 6.0, 20.0, 12.0))))
            add(line(2.2f) { moveTo(12.0, 4.0); lineTo(12.0, 20.0) })
            add(line(1.4f) { moveTo(6.8, 6.0); lineTo(6.8, 18.0); moveTo(17.2, 6.0); lineTo(17.2, 18.0); moveTo(6.8, 12.0); lineTo(17.2, 12.0) })
        }

        /** A court as the camera sees it: a trapezoid, the net, the near service line and the center line. */
        private fun perspectiveCourt(): Area = Area().apply {
            add(Area(BasicStroke(1.8f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND).createStrokedShape(Path2D.Double().apply {
                moveTo(7.0, 4.0); lineTo(17.0, 4.0); lineTo(22.0, 20.0); lineTo(2.0, 20.0); closePath()
            })))
            add(line(2.2f) { moveTo(3.5, 10.0); lineTo(20.5, 10.0) })
            add(line(1.4f) { moveTo(4.6, 14.5); lineTo(19.4, 14.5); moveTo(12.0, 10.0); lineTo(12.0, 14.5) })
        }

        /** The chip badge of step 1 at ([cx], [cy]): a disc with the square of a chip cut out. */
        private fun chip(cx: Double, cy: Double): Area = Area(java.awt.geom.Ellipse2D.Double(cx - 4.8, cy - 4.8, 9.6, 9.6)).apply {
            subtract(Area(BasicStroke(1.2f).createStrokedShape(java.awt.geom.Rectangle2D.Double(cx - 2.0, cy - 2.0, 4.0, 4.0))))
        }

        /** A star with 4 points at ([cx], [cy]) with the radius [r]. */
        private fun spark(cx: Double, cy: Double, r: Double): Area = Area(Path2D.Double().apply {
            val k = r * 0.16
            moveTo(cx, cy - r); quadTo(cx + k, cy - k, cx + r, cy); quadTo(cx + k, cy + k, cx, cy + r)
            quadTo(cx - k, cy + k, cx - r, cy); quadTo(cx - k, cy - k, cx, cy - r); closePath()
        })

        /** The [court] with a gap around the [badge], then the badge. */
        private fun badged(g: Graphics2D, court: Area, badge: Area) {
            val gap = Area(BasicStroke(3.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(badge)).apply { add(badge) }
            court.subtract(gap)
            g.fill(court)
            g.fill(badge)
        }

        /** G: a small court from above in the 4 corner marks of a camera view (the app looks at the court). */
        private fun framedCourt(g: Graphics2D) {
            val marks = line(2.0f) {
                moveTo(2.0, 7.0); lineTo(2.0, 3.0); lineTo(6.0, 3.0)
                moveTo(18.0, 3.0); lineTo(22.0, 3.0); lineTo(22.0, 7.0)
                moveTo(22.0, 17.0); lineTo(22.0, 21.0); lineTo(18.0, 21.0)
                moveTo(6.0, 21.0); lineTo(2.0, 21.0); lineTo(2.0, 17.0)
            }
            val court = Area(BasicStroke(1.6f).createStrokedShape(java.awt.geom.Rectangle2D.Double(6.0, 8.0, 12.0, 8.0))).apply {
                add(line(2.0f) { moveTo(12.0, 6.5); lineTo(12.0, 17.5) })
            }
            g.fill(marks)
            g.fill(court)
        }

        private fun Graphics2D.bar(x: Double, y: Double, w: Double, h: Double) = fill(RoundRectangle2D.Double(x, y, w, h, 1.2, 1.2))

        /** A: the laptop of step 1: the screen with 3 point marks under the video, and the base. */
        private fun laptop(g: Graphics2D) = with(g) {
            draw(RoundRectangle2D.Double(4.0, 5.0, 16.0, 11.0, 2.0, 2.0))
            // The 3 points of the video, as the lit marks of the picture
            bar(6.5, 11.5, 3.0, 2.2)
            bar(10.5, 11.5, 2.0, 2.2)
            bar(13.5, 11.5, 4.0, 2.2)
            // The scan line of the picture
            fill(RoundRectangle2D.Double(11.2, 7.2, 1.2, 3.0, 0.8, 0.8))
            fill(Path2D.Double().apply { moveTo(1.5, 18.0); lineTo(22.5, 18.0); lineTo(21.0, 20.5); lineTo(3.0, 20.5); closePath() })
        }

        /** B: a timeline with 3 point marks, and a small spark: the app finds them. */
        private fun timeline(g: Graphics2D) = with(g) {
            draw(RoundRectangle2D.Double(2.5, 12.0, 19.0, 8.0, 2.5, 2.5))
            bar(5.0, 14.5, 3.5, 3.0)
            bar(10.0, 14.5, 2.5, 3.0)
            bar(14.0, 14.5, 5.0, 3.0)
            // The spark: a star with 4 points
            fill(Path2D.Double().apply {
                val cx = 16.0
                val cy = 5.5
                moveTo(cx, cy - 4.5); quadTo(cx + 0.6, cy - 0.6, cx + 4.5, cy); quadTo(cx + 0.6, cy + 0.6, cx, cy + 4.5)
                quadTo(cx - 0.6, cy + 0.6, cx - 4.5, cy); quadTo(cx - 0.6, cy - 0.6, cx, cy - 4.5); closePath()
            })
            fill(java.awt.geom.Ellipse2D.Double(6.0, 4.5, 2.6, 2.6))
        }

        /** C: a screen with a play mark, and 3 point marks under it. */
        private fun screen(g: Graphics2D) = with(g) {
            draw(RoundRectangle2D.Double(2.5, 3.5, 19.0, 12.5, 2.5, 2.5))
            fill(Path2D.Double().apply { moveTo(10.0, 6.8); lineTo(15.2, 9.75); lineTo(10.0, 12.7); closePath() })
            bar(2.5, 18.5, 5.0, 2.5)
            bar(9.5, 18.5, 3.5, 2.5)
            bar(15.0, 18.5, 6.5, 2.5)
        }
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val out = File(args[0]).apply { mkdirs() }
        I18n.install(Messages.of(AppLanguage.ENGLISH))
        SwingUtilities.invokeAndWait {
            org.litvin.ui.commons.AppLook.start(org.litvin.ui.commons.AppTheme.DEFAULT)
            org.litvin.ui.commons.AppLook.installBaseFont()
        }
        SwingUtilities.invokeAndWait {
            // -Dicons=Now,A,D,E,F,G picks the columns; -Dicons.big=4 draws each icon 4 times larger, with no sidebar
            val picked = (System.getProperty("icons") ?: "Now,A,B,C").split(",").map(String::trim)
            val big = System.getProperty("icons.big")?.toInt()
            fun iconOf(id: String): Icon = if (id == "Now") UiStyles.detectIcon(big?.let { 20 * it } ?: 20)
                else DetectIcon(Option.valueOf(id), big?.let { 20 * it } ?: 20)
            val row = JPanel(FlowLayout(FlowLayout.LEFT, 24, 16)).apply { background = Palette.BG }
            picked.forEach { id ->
                val title = if (id == "Now") "Now" else "Option $id"
                row.add(if (big != null) JPanel(java.awt.BorderLayout()).apply {
                    isOpaque = false
                    add(caption(title), java.awt.BorderLayout.NORTH)
                    add(JLabel(iconOf(id)).apply {
                        isOpaque = true
                        background = Palette.PANEL
                        border = BorderFactory.createEmptyBorder(12, 12, 12, 12)
                    }, java.awt.BorderLayout.CENTER)
                } else column(title, iconOf(id)))
            }
            if (big == null) row.add(JPanel(java.awt.BorderLayout()).apply {
                isOpaque = false
                add(caption("Step 1 picture"), java.awt.BorderLayout.NORTH)
                add(LaptopArt().apply {
                    frozenMs = 1200
                    preferredSize = Dimension(220, 150)
                }, java.awt.BorderLayout.CENTER)
            })
            val frame = JFrame().apply {
                contentPane = row
                pack()
            }
            frame.addNotify()
            frame.validate()
            fun lay(c: Component) {
                c.doLayout()
                if (c is java.awt.Container) c.components.forEach(::lay)
            }
            lay(row)
            val scale = frame.graphicsConfiguration.defaultTransform.scaleX
            val image = BufferedImage(ceil(row.width * scale).toInt(), ceil(row.height * scale).toInt(), BufferedImage.TYPE_INT_RGB)
            val g = image.createGraphics()
            g.scale(scale, scale)
            row.printAll(g)
            g.dispose()
            val file = File(out, "detect-icon-${System.getProperty("icons.name") ?: "options"}-${(scale * 100).toInt()}.png")
            ImageIO.write(image, "png", file)
            println("${file.name}: ${image.width}x${image.height}")
            frame.dispose()
        }
        System.exit(0)
    }

    private fun caption(text: String) = JLabel(text).apply {
        foreground = Palette.FG_2
        border = BorderFactory.createEmptyBorder(0, 0, 8, 0)
    }

    /** A part of the sidebar: Projects, Detect with [icon], Points and Stats; once with Detect not selected, once selected. */
    private fun column(title: String, icon: Icon): JComponent = JPanel(java.awt.BorderLayout()).apply {
        isOpaque = false
        add(caption(title), java.awt.BorderLayout.NORTH)
        add(JPanel(FlowLayout(FlowLayout.LEFT, 10, 0)).apply {
            isOpaque = false
            listOf(false, true).forEach { selected ->
                add(JPanel().apply {
                    UiStyles.styleSidebarContainer(this)
                    layout = BoxLayout(this, BoxLayout.Y_AXIS)
                    preferredSize = Dimension(UiStyles.sidebarWidth(listOf(tr("nav.projects"))), 4 * 74)
                    add(UiStyles.sidebarButton(tr("nav.projects"), UiStyles.folderIcon()) {}.apply { active = !selected })
                    add(UiStyles.sidebarButton(tr("nav.detect"), icon) {}.apply { active = selected })
                    add(UiStyles.sidebarButton(tr("nav.points"), UiStyles.pointsIcon()) {})
                    add(UiStyles.sidebarButton(tr("nav.stats"), UiStyles.statsIcon()) {})
                })
            }
        }, java.awt.BorderLayout.CENTER)
    }
}
