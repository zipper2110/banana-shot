package org.litvin.ui.expiry

import java.awt.Dimension
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import javax.swing.JEditorPane
import javax.swing.SwingUtilities
import kotlin.io.path.deleteIfExists
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SharpImageViewTest {
    private val file: Path = Files.createTempFile("sharp-image", ".png")

    @AfterTest
    fun cleanUp() {
        file.deleteIfExists()
    }

    /** Black and white pixels in turn: a scale with no smoothing gives only black or only white. */
    private fun checkerboard(width: Int, height: Int) = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB).apply {
        for (y in 0 until height) for (x in 0 until width) setRGB(x, y, if ((x + y) % 2 == 0) 0xFFFFFF else 0x000000)
    }

    private fun gray(rgb: Int) = rgb and 0xFF

    @Test
    fun `a smaller copy averages the pixels, so fine detail becomes an even gray`() {
        val copy = SharpImageView.scaled(checkerboard(200, 100), 100, 50)
        assertEquals(100, copy.width)
        assertEquals(50, copy.height)
        for (y in 5 until 45 step 7) for (x in 5 until 95 step 7) {
            assertTrue(abs(gray(copy.getRGB(x, y)) - 128) < 20, "($x, $y): ${gray(copy.getRGB(x, y))}")
        }
    }

    @Test
    fun `a larger copy of a 1x image is smooth, with no doubled rows`() {
        val source = BufferedImage(4, 1, BufferedImage.TYPE_INT_RGB).apply {
            setRGB(0, 0, 0x000000); setRGB(1, 0, 0xFFFFFF); setRGB(2, 0, 0x000000); setRGB(3, 0, 0xFFFFFF)
        }
        val copy = SharpImageView.scaled(source, 5, 1)
        val values = (0 until 5).map { gray(copy.getRGB(it, 0)) }
        assertTrue(values.any { it in 30..225 }, "no blend between black and white: $values")
    }

    /** The page with one 2x image (200 x 100 px) at 100 x 50 logical px, painted at the screen [scale]. */
    private fun paint(scale: Double): BufferedImage {
        ImageIO.write(checkerboard(200, 100), "png", file.toFile())
        var out: BufferedImage? = null
        SwingUtilities.invokeAndWait {
            val pane = JEditorPane().apply {
                editorKit = WhatsNewDialog.pageKit()
                text = "<html><body><img src=\"${file.toUri()}\" width=\"100\" height=\"50\"></body></html>"
                size = Dimension(200, 200)
                size = Dimension(200, preferredSize.height)
            }
            val image = BufferedImage((pane.width * scale).toInt(), (pane.height * scale).toInt(), BufferedImage.TYPE_INT_RGB)
            val g = image.createGraphics()
            g.scale(scale, scale)
            pane.paint(g)
            g.dispose()
            out = image
        }
        return out!!
    }

    @Test
    fun `at 100 percent a 2x image shows smooth, not as every second pixel`() {
        val image = paint(1.0)
        for (y in 10 until 40 step 5) for (x in 10 until 90 step 5) {
            assertTrue(abs(gray(image.getRGB(x, y)) - 128) < 30, "($x, $y): ${gray(image.getRGB(x, y))}")
        }
    }

    @Test
    fun `at 200 percent a 2x image shows 1 to 1 in screen pixels`() {
        val image = paint(2.0)
        // Each screen pixel is a pixel of the image: pure black or white, and each neighbor is the other one.
        for (y in 20 until 80) for (x in 20 until 180) {
            val value = gray(image.getRGB(x, y))
            assertTrue(value == 0 || value == 0xFF, "($x, $y): $value")
            assertEquals(0xFF - value, gray(image.getRGB(x + 1, y)), "($x, $y)")
        }
    }
}
