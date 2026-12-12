package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Test
import org.litvin.autodetect.ComputerCheck
import org.litvin.autodetect.GpuKind
import org.litvin.autodetect.LoadSample
import org.litvin.autodetect.MachineFacts
import org.litvin.autodetect.SpeedClass
import org.litvin.ui.commons.Palette
import java.awt.BorderLayout
import java.awt.Container
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.JComponent
import javax.swing.JFrame
import javax.swing.JPanel
import javax.swing.SwingUtilities
import javax.swing.border.EmptyBorder
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * A148: the computer check panel and the load strip. No window shows: the panels go into a frame that is never shown.
 * With -Ddetect.snapshot=<folder> the test writes a picture of each case.
 */
class ComputerCheckPanelTest {
    private val pc = MachineFacts("Windows", 23_900, 5_200, 412 * 1024L, "D:\\bananashot-lab\\work", "NVIDIA GeForce RTX 3060", GpuKind.NVIDIA)
    private val mac = MachineFacts("macOS", 8_192, 1_900, 96 * 1024L, "/Users/me/Library", "Apple M1 GPU", GpuKind.APPLE, cpu = "Apple M1")
    private val weak = MachineFacts("Windows", 6_100, 1_200, 3 * 1024L, "C:\\Users\\me\\AppData", "Intel(R) UHD Graphics 620", GpuKind.OTHER)
    private val unmeasured = pc.copy(gpu = "NVIDIA GeForce RTX 4070")

    private fun panel(facts: MachineFacts?, range: Double?): ComputerCheckPanel {
        lateinit var p: ComputerCheckPanel
        SwingUtilities.invokeAndWait {
            p = ComputerCheckPanel(null, range, probeNow = false)
            if (facts != null) p.show(facts)
        }
        return p
    }

    @Test
    fun `the panel shows the class, the scale and the three rows, and no time and no mode`() {
        val results = mutableListOf<ComputerCheck>()
        lateinit var p: ComputerCheckPanel
        SwingUtilities.invokeAndWait {
            p = ComputerCheckPanel(null, 5_400.0, probeNow = false)
            p.onResult = { results += it }
            p.show(pc)
        }
        val check = assertNotNull(p.check)
        assertEquals(SpeedClass.FAST, check.speedClass)
        assertEquals(1, results.size)
        val names = names(p.component)
        assertTrue(names.containsAll(listOf("detect-computer-check", "detect-check-class", "detect-check-ram", "detect-check-disk", "detect-check-gpu")), "$names")
        // The user (2026-12-11, "Step 0 computer block"): only the class word and the scale; no time and no mode.
        assertEquals(emptyList(), card(p).lines())
        assertEquals("Fast", ComputerCheckTexts.className(check.speedClass))

        SwingUtilities.invokeAndWait { p.setRangeSeconds(1_800.0) }
        assertEquals(2, results.size)
        assertEquals(1_800.0, results.last().rangeSeconds)
        snapshot(p.component, "computer-check-pc")
    }

    @Test
    fun `the release view takes the class from the Rough time, no GPU is no problem, and the RAM minimum stays (A195)`() {
        val cpu = pc.copy(gpu = "Intel(R) UHD Graphics", gpuKind = GpuKind.OTHER)
        assertEquals(SpeedClass.BASIC_ONLY, ComputerCheck.of(cpu, 5_400.0).speedClass)
        assertEquals(SpeedClass.FAST, ComputerCheck.of(cpu, 5_400.0, roughOnly = true).speedClass)
        assertTrue(ComputerCheck.of(weak, 5_400.0, roughOnly = true).belowMinimum)
        lateinit var release: ComputerCheckPanel
        SwingUtilities.invokeAndWait {
            release = ComputerCheckPanel(null, 5_400.0, probeNow = false, roughOnly = true)
            release.show(cpu)
        }
        assertEquals("Fast", ComputerCheckTexts.className(assertNotNull(release.check).speedClass))
        // no scale with the class names (one of them is "Basic only")
        assertTrue(card(release).preferredSize.height < card(panel(cpu, 5_400.0)).preferredSize.height)
        snapshot(release.component, "a195-computer-check-release")
    }

    @Test
    fun `below the minimum, the panel says why and that the computer is not supported`() {
        val p = panel(weak, 5_400.0)
        val check = assertNotNull(p.check)
        assertTrue(check.belowMinimum)
        val reasons = ComputerCheckTexts.reasons(check)
        // A166: no usable GPU is not a reason any more (Basic Rough runs on the CPU).
        assertEquals(2, reasons.size, "$reasons")
        assertTrue(reasons[0].startsWith("The RAM is 6.0\u00a0GB"))
        assertTrue(reasons[1].startsWith("The free disk space is 3.0\u00a0GB"))
        assertEquals(listOf(ComputerCheckTexts.NOT_SUPPORTED) + reasons, card(p).lines())          // no time, no mode
        snapshot(p.component, "computer-check-below")
    }

    @Test
    fun `a PC with no usable GPU is Basic only, with a warning and no Proceed anyway`() {
        // A166 (the user, 2026-12-10, "Basic on any machine").
        val cpu = pc.copy(gpu = "Intel(R) UHD Graphics", gpuKind = GpuKind.OTHER)
        val p = panel(cpu, 5_400.0)
        val check = assertNotNull(p.check)
        assertEquals(SpeedClass.BASIC_ONLY, check.speedClass)
        assertFalse(p.belowMinimum)
        assertEquals("Basic only", ComputerCheckTexts.className(check.speedClass))
        assertEquals(ComputerCheckPanel.Level.WARN, ComputerCheckPanel.gpuLevel(cpu))
        assertEquals(ComputerCheckPanel.Level.OK, ComputerCheckPanel.gpuLevel(pc))
        assertEquals(emptyList(), card(p).lines())                          // the GPU row gives the warning
        snapshot(p.component, "computer-check-cpu")
    }

    @Test
    fun `the Mac and a type with no measurement`() {
        val m = panel(mac, 3_600.0)
        assertEquals(SpeedClass.SLOW, m.check!!.speedClass)
        snapshot(m.component, "computer-check-mac")
        val u = panel(unmeasured, 3_600.0)
        assertFalse(u.check!!.estimate.measured)
        assertEquals(emptyList(), card(u).lines())
        snapshot(u.component, "computer-check-unmeasured")
    }

    @Test
    fun `the scale labels are the class names, with no hours`() {
        assertEquals(listOf("Basic only", "Slow", "Medium", "Fast"),
            listOf(SpeedClass.BASIC_ONLY, SpeedClass.SLOW, SpeedClass.MEDIUM, SpeedClass.FAST).map(ComputerCheckTexts::className))
    }

    private fun card(p: ComputerCheckPanel): ComputerCheckPanel.ClassCard =
        p.component.components.first { it.name == "detect-check-class" } as ComputerCheckPanel.ClassCard

    @Test
    fun `before the probe ends the panel shows that it checks`() {
        val p = panel(null, 3_600.0)
        assertEquals(null, p.check)
        snapshot(p.component, "computer-check-checking")
    }

    @Test
    fun `the load strip shows the samples, and no GPU part without a GPU value`() {
        lateinit var strip: LoadStrip
        SwingUtilities.invokeAndWait {
            strip = LoadStrip { null }
            for (i in 0 until 40) {
                strip.add(LoadSample(0.3 + 0.4 * (i % 7) / 7.0, 14_000L + i * 50, 23_900, 0.85 + 0.1 * (i % 3) / 3.0))
            }
        }
        assertEquals("CPU 52\u00a0%, RAM 15.6 of 23.3\u00a0GB, GPU 85\u00a0%", strip.getAccessibleContext().accessibleName)
        snapshot(strip, "load-strip")
        SwingUtilities.invokeAndWait { strip.add(LoadSample(0.5, 6_000, 8_192, null)) }
        assertEquals("CPU 50\u00a0%, RAM 5.9 of 8.0\u00a0GB", strip.getAccessibleContext().accessibleName)
    }

    private fun names(c: Container): List<String> =
        listOfNotNull(c.name) + c.components.flatMap { if (it is Container) names(it) else listOfNotNull(it.name) }

    /** The panel in a frame that is never shown; with -Ddetect.snapshot a PNG of it (see DetectWizardTest.snapshot). */
    private fun snapshot(component: JComponent, name: String) {
        val folder = System.getProperty("detect.snapshot") ?: System.getenv("DETECT_SNAPSHOT") ?: return
        SwingUtilities.invokeAndWait {
            val frame = JFrame()
            val root = JPanel(BorderLayout()).apply {
                background = Palette.BG
                border = EmptyBorder(16, 16, 16, 16)
                add(component, BorderLayout.NORTH)
            }
            frame.contentPane = root
            frame.setSize(ComputerCheckPanel.WIDTH_PX + 32, component.preferredSize.height + 32 + 40)
            frame.addNotify()
            frame.validate()
            val scale = root.graphicsConfiguration?.defaultTransform ?: java.awt.geom.AffineTransform()
            val image = BufferedImage(
                kotlin.math.ceil(root.width * scale.scaleX).toInt().coerceAtLeast(1),
                kotlin.math.ceil(root.height * scale.scaleY).toInt().coerceAtLeast(1),
                BufferedImage.TYPE_INT_RGB,
            )
            val g = image.createGraphics()
            g.transform(java.awt.geom.AffineTransform.getScaleInstance(scale.scaleX, scale.scaleY))
            root.printAll(g)
            g.dispose()
            ImageIO.write(image, "png", File(folder, "$name.png"))
            frame.dispose()
        }
    }
}
