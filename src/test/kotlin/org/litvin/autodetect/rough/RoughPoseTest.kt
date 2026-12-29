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
    fun `the raw YOLOX output gives the person boxes after the score limit and the NMS`() {
        val raw = Array(8400) { FloatArray(85) }
        // stride 8, grid x 10, y 5 (row 5 x 80 + 10): center (84, 44), size 32 x 64, person score 0.9 x 0.8
        raw[410] = FloatArray(85).also { it[0] = 0.5f; it[1] = 0.5f; it[2] = kotlin.math.ln(4f); it[3] = kotlin.math.ln(8f); it[4] = 0.9f; it[5] = 0.8f }
        // the same box from the next cell with a lower score: the NMS removes it
        raw[411] = raw[410].copyOf().also { it[0] = -0.5f; it[5] = 0.6f }
        // a high score of another class only: not a person
        raw[500] = FloatArray(85).also { it[4] = 0.9f; it[5] = 0.1f; it[6] = 0.9f }
        // stride 32 (rows from 6400 + 1600), grid x 3, y 2: a second person, score 0.4
        raw[8000 + 2 * 20 + 3] = FloatArray(85).also { it[4] = 0.5f; it[5] = 0.8f }
        val boxes = RoughPose.decodeYolox(raw, ratio = 0.5)
        assertEquals(2, boxes.size)
        listOf(136f, 24f, 200f, 152f).zip(boxes[0].take(4)).forEach { (want, got) -> assertEquals(want, got, 1e-3f) }
        assertEquals(0.72f, boxes[0][4], 1e-6f)
        // center (3 x 32, 2 x 32) = (96, 64), size 32: (80, 48, 112, 80) / 0.5
        listOf(160f, 96f, 224f, 160f).zip(boxes[1].take(4)).forEach { (want, got) -> assertEquals(want, got, 1e-3f) }
    }

    @Test
    fun `NMS keeps the higher box of an overlap and the boxes apart`() {
        val a = floatArrayOf(0f, 0f, 99f, 99f, 0.9f)
        val b = floatArrayOf(10f, 0f, 109f, 99f, 0.95f)       // overlap with a: 90 x 100 / (2 x 10000 - 9000) = 0.82
        val c = floatArrayOf(300f, 0f, 399f, 99f, 0.5f)
        assertEquals(listOf(b, c), RoughPose.nms(listOf(a, b, c), 0.45))
    }

    @Test
    fun `heatmap decode with the quarter shift to the higher neighbour`() {
        val hm = Array(17) { Array(4) { FloatArray(4) } }
        hm[0][2][1] = 0.9f; hm[0][2][2] = 0.5f; hm[0][2][0] = 0.2f; hm[0][3][1] = 0.1f
        hm[1][1][0] = 0.7f                                      // at the left edge: no shift in x
        val kp = RoughPose.heatmapKeypoints(hm, cx = 100.0, cy = 200.0, sw = 48.0, sh = 64.0)
        // x: 1.25 heatmap pixels x 12 px + 100 - 24; y: 2.25 x 16 px + 200 - 32
        assertEquals(listOf(91f, 204f, 0.9f), kp.take(3))
        assertEquals(listOf(76f, 1 * 16f + 168f, 0.7f), kp.slice(3..5))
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
