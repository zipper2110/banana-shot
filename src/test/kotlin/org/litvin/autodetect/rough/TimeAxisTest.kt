package org.litvin.autodetect.rough

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The time axis of the Rough pictures and sound ([RoughMedia.timeline], [RoughMedia.fps1Times], [RoughMedia.leadSamples]):
 * 0 is the start time of the file, as in the player. The cases are S4's synthetic cuts (gap program 2026-12-22,
 * ws/s4/a_off/cuts, rmgap_ref.json): the file start, the first and last frame, and the first output second and the
 * count of ffmpeg "fps=1:round=down". No video file is needed.
 */
class TimeAxisTest {
    /** Frames at 60 fps from [first] to [last] s (file time), and a keyframe each [keyStep] s from [first]. */
    private fun frames(first: Double, last: Double): DoubleArray {
        val n = Math.round((last - first) * 60).toInt()
        return DoubleArray(n + 1) { first + it / 60.0 }
    }

    private fun keys(first: Double, last: Double, step: Double): DoubleArray {
        val n = ((last - first) / step).toInt()
        return DoubleArray(n + 1) { first + it * step }
    }

    @Test
    fun `a file that starts at 0 keeps the times of before`() {
        val all = frames(0.0, 29.983333)
        val old = DoubleArray(all.last().toInt()) { RoughMedia.fps1Time(all, it) }
        val slow = RoughMedia.timeline(all, keys(0.0, 29.9, 2.5), 0.0)!!
        assertTrue(slow.fps1)
        assertContentEquals(old, slow.pictureTimes)
        assertContentEquals(all, slow.frameTimes)
        assertEquals(30, slow.seconds)
        val keyed = RoughMedia.timeline(all, keys(0.0, 29.9, 1.0), 0.0)!!
        assertTrue(!keyed.fps1)
        assertContentEquals(keys(0.0, 29.9, 1.0), keyed.pictureTimes)
    }

    @Test
    fun `a start time of 10 s gives the times of the player, so the pictures stay at the sound`() {
        // syn_g1_start10 (keyframe each 1 s) and syn_g25_start10 (each 2.5 s): format start_time 10, frames 10 to 39.98
        val all = frames(10.0, 39.983333)
        val keyed = RoughMedia.timeline(all, keys(10.0, 39.9, 1.0), 10.0)!!
        assertEquals(0.0, keyed.pictureTimes.first(), 1e-9)
        assertEquals(30, keyed.seconds, "the rows of 30 s, not 40")
        assertContentEquals(IntArray(30) { it }, keyed.pictureOfSecond(), "second s gets the picture at s s of the player")
        val slow = RoughMedia.timeline(all, keys(10.0, 39.9, 2.5), 10.0)!!
        assertEquals(29, slow.pictureTimes.size, "the pictures that ffmpeg gives (30 with the last), not 39")
        for (k in slow.pictureTimes.indices) assertEquals(k + 59 / 60.0, slow.pictureTimes[k], 1e-6)
    }

    @Test
    fun `a video that starts after the file start begins at a later second of fps=1`() {
        // syn_g25_copy_outseek: format start_time 0.013 (the sound), the video from 2.0 to 8.05 s; ffmpeg gives the
        // first picture at the output second 1 and 7 pictures
        val all = frames(2.0, 8.05)
        val p = RoughMedia.timeline(all, keys(2.0, 8.0, 2.5), 0.013)!!
        assertEquals(1, RoughMedia.fps1First(p.frameTimes))
        assertEquals(7, p.pictureTimes.size)
        assertEquals(1.987, p.pictureTimes[0], 1e-6, "picture 0 is the first frame (2.0 s in the file), not a frame at 0 s")
        for (k in 1 until p.pictureTimes.size) {
            val t = p.pictureTimes[k]
            assertTrue(t < k + 2 && t > k + 2 - 1 / 60.0 - 1e-6, "picture $k = the last frame before ${k + 2} s: $t")
        }
        // the second of each picture is near its time: the old times (from absolute 0) were up to 2 s off
        val old = DoubleArray(all.last().toInt()) { RoughMedia.fps1Time(all, it) }
        assertTrue(abs(old[0] - (2.0 - 0.013)) > 1.9)
        // mkv copy: the video from 0.042 s: the grid starts at 0, as before
        assertEquals(0, RoughMedia.fps1First(RoughMedia.timeline(frames(0.042, 8.592), keys(0.042, 8.5, 2.5), 0.0)!!.frameTimes))
    }

    @Test
    fun `the range read of the slow path seeks on the grid of the full read`() {
        val p = RoughMedia.timeline(frames(2.0, 30.0), keys(2.0, 30.0, 2.5), 0.013)!!
        val grid = RoughMedia.fps1First(p.frameTimes)
        val cmd = RoughMedia.fps1Command("ffmpeg", java.io.File("a.mp4"), grid + 5, 10, "s", null)
        assertEquals("6", cmd[cmd.indexOf("-ss") + 1], "picture 5 of the full read is the output second 6")
    }

    @Test
    fun `discarded packets give no picture`() {
        assertNull(RoughMedia.packet("-0.500000,KD_"))
        assertNull(RoughMedia.packet("0.483333,_D_"), "a discarded packet")
        assertEquals(0.0 to true, RoughMedia.packet("0.000000,K__"))
        assertEquals(0.016667 to false, RoughMedia.packet("0.016667,___"))
        assertEquals(1.5 to false, RoughMedia.packet("1.5"))
        assertNull(RoughMedia.packet("N/A,K__"))
        assertNull(RoughMedia.packet(""))
    }

    @Test
    fun `the sound gets the silence before its first sample`() {
        // the Pixel files: the sound stream starts 3 to 20 ms after the video (m1021: 17.604 ms)
        assertEquals(422, RoughMedia.leadSamples(0.017604, 0.0, 24_000))
        assertEquals(0, RoughMedia.leadSamples(0.0, 0.0, 24_000), "the iPhone files: no lead")
        assertEquals(408, RoughMedia.leadSamples(10.017, 10.0, 24_000), "syn_g1_start10: 17 ms after the file start")
        assertEquals(0, RoughMedia.leadSamples(null, 0.0, 24_000))
        assertEquals(0, RoughMedia.leadSamples(0.0, 0.034, 24_000), "a sound that starts first: no lead")
    }

    @Test
    fun `fewer pictures than times give a warning and the run goes on, no picture stops it`() {
        val video = java.io.File("match.mp4")
        assertEquals(180, RoughPipeline.checkPictures(video, 3600, 3420), "a 1 h file with a damaged last 5 percent goes on")
        assertEquals(0, RoughPipeline.checkPictures(video, 30, 30))
        assertEquals(0, RoughPipeline.checkPictures(video, 30, 31), "more pictures than times")
        assertEquals(29, RoughPipeline.checkPictures(video, 30, 1))
        val e = assertFailsWith<org.litvin.autodetect.DetectProblem> { RoughPipeline.checkPictures(video, 30, 0) }
        assertEquals(org.litvin.autodetect.DetectErrors.badVideo(video), e.message)
    }

    @Test
    fun `no picture gives null`() {
        assertNull(RoughMedia.timeline(DoubleArray(0), DoubleArray(0), 0.0))
        assertNull(RoughMedia.timeline(frames(0.0, 0.5), DoubleArray(0), 0.0), "a slow path video shorter than 1 s")
    }
}
