package org.litvin.autodetect.rough

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * A191: PilResize against Pillow (ws/s5/a191/pil_ref.py): 3 frames of m1015 at 1920 x 1080 and one random picture
 * of 1001 x 701. Bar: the bytes are equal. Skipped with no lab folder.
 */
class PilResizeLabTest {
    private val dir = File("D:/bananashot-lab/ws/s5/a191/ref/pil")

    @Test
    fun `reduce and bilinear give the bytes of Pillow`() {
        assumeTrue(File(dir, "sizes.txt").isFile, "no lab reference folder")
        for (line in File(dir, "sizes.txt").readLines().filter { it.isNotBlank() }) {
            val (k, w, h) = line.trim().split(" ").map { it.toInt() }
            val src = File(dir, "in_$k.bin").readBytes()
            val red = PilResize.reduce2(src, w, h)
            assertDiff("reduce $k", File(dir, "reduce_$k.bin").readBytes(), red)
            val out = PilResize.bilinear(red, (w + 1) / 2, (h + 1) / 2, RoughMedia.WIDTH, RoughMedia.HEIGHT)
            assertDiff("bilinear $k", File(dir, "out_$k.bin").readBytes(), out)
        }
    }

    private fun assertDiff(what: String, want: ByteArray, got: ByteArray) {
        assertEquals(want.size, got.size, "$what: size")
        var diff = 0
        var worst = 0
        for (i in want.indices) {
            val d = kotlin.math.abs((want[i].toInt() and 0xFF) - (got[i].toInt() and 0xFF))
            if (d != 0) diff++
            worst = maxOf(worst, d)
        }
        println("$what: $diff of ${want.size} bytes differ, largest difference $worst")
        assertEquals(0, diff, "$what: bytes that differ")
    }
}
