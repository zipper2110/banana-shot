package org.litvin.autodetect.rough

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class RoughPoseTest {

    @Test
    fun `tiles as pose_extract`() {
        val t = RoughPose.tiles(1920, 1080)
        assertEquals(listOf(listOf(0, 0, 1920, 1080), listOf(0, 54, 1056, 702), listOf(864, 54, 1920, 702)), t.map { it.toList() })
    }

    @Test
    fun `merge keeps the larger box of a duplicate`() {
        val big = floatArrayOf(100f, 100f, 200f, 300f)
        val inside = floatArrayOf(110f, 120f, 190f, 290f)
        val other = floatArrayOf(400f, 100f, 450f, 200f)
        val kept = RoughPose.merge(listOf(inside, other, big))
        assertEquals(listOf(big.toList(), other.toList()), kept.map { it.toList() })
    }

    @Test
    fun `crop copies the rows of a region`() {
        val w = 4
        val img = ByteArray(w * 3 * 3) { it.toByte() }
        val c = RoughPose.crop(img, w, 1, 1, 3, 3)
        val want = byteArrayOf(15, 16, 17, 18, 19, 20, 27, 28, 29, 30, 31, 32)
        assertContentEquals(want, c)
    }

    @Test
    fun `bilinear resize as cv2 INTER_LINEAR`() {
        // 4 x 1 gray ramp 0, 100, 200, 250 to 2 x 1: the centers 0.5 and 2.5 -> 50 and 225
        val src = byteArrayOf(0, 0, 0, 100, 100, 100, 200.toByte(), 200.toByte(), 200.toByte(), 250.toByte(), 250.toByte(), 250.toByte())
        val out = RoughPose.resizeBilinear(src, 4, 1, 2, 1)
        assertEquals(listOf(50, 225), listOf(out[0].toInt() and 0xFF, out[3].toInt() and 0xFF))
        // the same size gives the same picture
        assertContentEquals(src, RoughPose.resizeBilinear(src, 4, 1, 4, 1))
    }
}
