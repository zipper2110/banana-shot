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
import kotlin.test.assertNull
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
    fun `the release view has no CPU and no GPU row, no speed rating, the free memory and the disk need of the in-app run (A197)`() {
        // The user's check (2026-12-13): the GPU row said "The detection uses CUDA", and the card said "Fast" from the GPU.
        val laptop = pc.copy(gpu = "NVIDIA GeForce RTX 3060 Laptop GPU", cpu = "11th Gen Intel(R) Core(TM) i7-11800H @ 2.30GHz", threads = 16)
        lateinit var release: ComputerCheckPanel
        SwingUtilities.invokeAndWait {
            release = ComputerCheckPanel(null, 5_400.0, probeNow = false, roughOnly = true)
            release.show(laptop)
        }
        val check = assertNotNull(release.check)
        val names = names(release.component)
        // Option B of the mockups: only RAM and disk (the CPU has no requirement); the CPU texts stay for the lab view
        assertTrue("detect-check-cpu" !in names && "detect-check-gpu" !in names && "detect-check-ram" in names && "detect-check-disk" in names, "$names")
        assertEquals("11th Gen Intel(R) Core(TM) i7-11800H @ 2.30GHz", ComputerCheckTexts.cpuValue(check.facts))
        assertEquals("16 threads", ComputerCheckTexts.cpuNote(check.facts))
        // No rating: the card says only that the computer meets the minimum, and the time step names no class.
        assertEquals("Meets the minimum", card(release).accessibleContext.accessibleName)
        assertNull(ComputerCheckAdapter(release).className)
        assertNull(check.roughSeconds)                 // the lab GPU time is not an estimate of the in-app runner
        // RAM (the user, 2026-12-13): the available memory now and the need of about 1 GB; no recommended RAM size
        assertEquals("5.1\u00a0GB available now", ComputerCheckTexts.ramFreeValue(check.facts))
        assertEquals("The run needs about 1\u00a0GB of free memory", ComputerCheckTexts.ramNeedNote(check))
        assertFalse(check.ramLow)
        // A 4 GB computer is not below the minimum any more; little free memory is a warning to close apps, not a block
        val small = ComputerCheck.of(pc.copy(totalRamMb = 4_000, freeRamMb = 1_400), 5_400.0, roughOnly = true)
        assertFalse(small.belowMinimum)
        assertTrue(small.ramLow)
        assertEquals("Close other apps: the run needs about 1\u00a0GB of free memory", ComputerCheckTexts.ramNeedNote(small))
        assertFalse(ComputerCheck.of(pc.copy(freeRamMb = 1_600), 5_400.0, roughOnly = true).ramLow)
        assertTrue(ComputerCheck.of(pc.copy(totalRamMb = 4_000), 5_400.0).belowMinimum)     // the lab view keeps the 8 GB
        // Disk: the fixed need of the in-app run, for each length
        assertEquals(ComputerCheck.RELEASE_DISK_MB, check.diskNeedMb)
        assertEquals(ComputerCheck.RELEASE_DISK_MB, ComputerCheck.of(pc, null, roughOnly = true).diskNeedMb)
        assertEquals("The run needs 0.1\u00a0GB", ComputerCheckTexts.diskNote(check))
        // Below the minimum stays for the disk
        assertTrue(ComputerCheck.of(weak.copy(freeDiskMb = 50), 5_400.0, roughOnly = true).belowMinimum)
        assertTrue(card(release).preferredSize.height < card(panel(laptop, 5_400.0)).preferredSize.height)   // no scale
        snapshot(release.component, "a197-computer-check-release")
    }

    @Test
    fun `the lab view keeps the GPU row, the class and the 16 GB (A197)`() {
        val lab = panel(pc.copy(cpu = "Intel", threads = 16), 5_400.0)
        val names = names(lab.component)
        assertTrue("detect-check-gpu" in names && "detect-check-cpu" !in names, "$names")
        assertEquals("Fast", ComputerCheckAdapter(lab).className)
        assertEquals("Recommended 16\u00a0GB", ComputerCheckTexts.ramNote(assertNotNull(lab.check)))
        assertFalse(assertNotNull(lab.check).ramLow)
        assertEquals("The detection uses CUDA", ComputerCheckTexts.gpuNote(lab.check!!.facts))
    }

    @Test
    fun `the filming tips are the 5 slides that the user chose (A197 item 10)`() {
        assertEquals(
            listOf(FilmingTip.BEHIND, FilmingTip.LANDSCAPE, FilmingTip.COURT, FilmingTip.SOUND, FilmingTip.STILL),
            FilmingTip.entries,
        )
        assertEquals("Where to put the camera", FilmingTip.BEHIND.title)
        assertEquals("Keep the camera still", FilmingTip.STILL.title)
        lateinit var tips: FilmingTips
        SwingUtilities.invokeAndWait { tips = FilmingTips() }
        val count = generateSequence(listOf<java.awt.Component>(tips)) { level ->
            level.flatMap { (it as? Container)?.components?.toList().orEmpty() }.takeIf { it.isNotEmpty() }
        }.flatten().first { it.name == "detect-tips-count" } as javax.swing.JLabel
        assertEquals("1 of 5", count.text)
        snapshotTips()
    }

    @Test
    fun `the tips card has the same size and the same places for all tips (the user, 2026-12-17)`() {
        SwingUtilities.invokeAndWait {
            val tips = FilmingTips()
            val nav = generateSequence(listOf<java.awt.Component>(tips)) { level ->
                level.flatMap { (it as? Container)?.components?.toList().orEmpty() }.takeIf { it.isNotEmpty() }
            }.flatten().first { it.name == "detect-tips-count" }.parent.parent
            for (density in Density.entries) {
                tips.density = density
                for (width in listOf(260, 330, 420)) {
                    val sizes = FilmingTip.entries.indices.map { i ->
                        tips.index = i
                        val h = tips.heightForWidth(width)
                        tips.setSize(width, h)
                        tips.doLayout()
                        h to nav.y
                    }
                    assertEquals(1, sizes.distinct().size, "$density at $width px: $sizes")
                }
            }
        }
    }

    /** A197: the picture of each tip, side by side, for the manager. */
    private fun snapshotTips() {
        val folder = System.getProperty("detect.snapshot") ?: System.getenv("DETECT_SNAPSHOT") ?: return
        SwingUtilities.invokeAndWait {
            val w = FilmingTipPicture.W
            val h = FilmingTipPicture.H
            val image = java.awt.image.BufferedImage((w + 10) * FilmingTip.entries.size, h, java.awt.image.BufferedImage.TYPE_INT_RGB)
            val g = image.createGraphics()
            FilmingTip.entries.forEachIndexed { i, tip ->
                val picture = FilmingTipPicture(tip).apply { setSize(w, h) }
                val gi = g.create((w + 10) * i, 0, w, h)
                picture.paint(gi)
                gi.dispose()
            }
            g.dispose()
            javax.imageio.ImageIO.write(image, "png", java.io.File(folder, "a197-filming-tips.png"))
        }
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
