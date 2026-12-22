package org.litvin.autodetect.rough

import java.nio.FloatBuffer

/**
 * The known input of the GPU self-test ([OrtSelector]): a drawn picture of a player with a raised arm on a court. It is
 * drawn with whole numbers only, so it is the same on each computer. A change of it needs new reference files
 * (OrtReferenceMain).
 */
internal object OrtTestInput {
    /** A picture of [w] x [h] pixels (3 bytes each, R G B); the player is [size] pixels tall with the feet at ([x], [y]). */
    fun picture(w: Int, h: Int, x: Int, y: Int, size: Int): ByteArray {
        val out = ByteArray(w * h * 3)
        fun set(px: Int, py: Int, r: Int, g: Int, b: Int) {
            if (px !in 0 until w || py !in 0 until h) return
            val o = (py * w + px) * 3
            out[o] = r.toByte(); out[o + 1] = g.toByte(); out[o + 2] = b.toByte()
        }
        for (py in 0 until h) for (px in 0 until w) {
            val grain = (px * 7 + py * 13 + px * py % 11) % 9
            when {
                py < h / 4 -> set(px, py, 40 + grain, 70 + grain + px * 20 / w, 45 + grain)
                (py - h / 4) % (h / 4) < 3 || (px + py / 3) % (w / 3) < 3 -> set(px, py, 235, 235, 230)
                else -> set(px, py, 45 + grain, 85 + grain, 140 + grain + py * 20 / h)
            }
        }
        fun shade(px: Int, py: Int, d: Int, r: Int, g: Int, b: Int) = set(px, py, maxOf(0, r - d), maxOf(0, g - d), maxOf(0, b - d))
        // the parts of the body in 1/100 of the height, from the feet: a line from (x0, y0) to (x1, y1) with a radius
        fun part(x0: Int, y0: Int, x1: Int, y1: Int, radius: Int, r: Int, g: Int, b: Int) {
            val steps = size
            for (s in 0..steps) {
                val cx = x + (x0 * (steps - s) + x1 * s) * size / (100 * steps)
                val cy = y - (y0 * (steps - s) + y1 * s) * size / (100 * steps)
                val rad = maxOf(1, radius * size / 100)
                for (dy in -rad..rad) for (dx in -rad..rad) {
                    if (dx * dx + dy * dy <= rad * rad) shade(cx + dx, cy + dy, 25 * (dx + rad) / rad, r, g, b)
                }
            }
        }
        part(-10, 2, -6, 25, 4, 205, 160, 130); part(-6, 25, -5, 45, 5, 205, 160, 130)
        part(11, 2, 7, 25, 4, 205, 160, 130); part(7, 25, 5, 45, 5, 205, 160, 130)
        part(-13, 1, -8, 2, 3, 245, 245, 245); part(8, 2, 14, 1, 3, 245, 245, 245)
        part(-4, 42, 4, 42, 8, 50, 50, 70); part(-3, 52, -3, 74, 8, 225, 70, 60); part(3, 52, 3, 74, 8, 225, 70, 60)
        part(-10, 75, -16, 60, 3, 205, 160, 130); part(-16, 60, -10, 50, 3, 205, 160, 130)
        part(10, 76, 15, 90, 3, 205, 160, 130); part(15, 90, 13, 106, 3, 205, 160, 130)
        part(0, 80, 0, 84, 3, 205, 160, 130); part(0, 90, 0, 93, 6, 215, 170, 140); part(0, 96, 0, 98, 5, 70, 45, 30)
        return out
    }
}
