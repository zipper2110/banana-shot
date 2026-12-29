package org.litvin.autodetect.rough

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import org.litvin.ApplicationLayout
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Item 29: Rough runs on real video (about 3 minutes of CPU). The test runs only with `-Dbananashot.roughHeavy=true`
 * and the lab files: the 120 s kit clip of m1020 and the result of the kit run on the dev PC before item 29 (A192).
 *
 * - One file gives the features of before (the A191 equality holds): the sound and mel values exactly; the DINO values
 *   within [DINO_TOLERANCE] or two float16 steps, and dinodelta within 1e-6, because the kit run had 16 ONNX Runtime
 *   threads and the app now has 4 to 6 ([RoughImage.ortThreads]; E491: another float order, DINO max 1.95e-3 on this
 *   clip; the bar is 2 x that). With 4 to 6 threads the DINO values also depend a little on the pictures of the same
 *   batch, so a range read and separate files get the same bars. The rows stay exact. The kit run had the first rally model, so the probability must be the rally model of the app ([RoughPipeline.RALLY_FILE])
 *   on the run features exactly, within 1e-4 of the model on the kit features, and the rows must be exactly the rows
 *   of the kit features.
 * - With two files, each file gets exactly the features of a run on that file alone; the rows are on the timeline and
 *   none spans the two files; a file with no sound gets NaN sound rows and a warning; a match range reads only the files
 *   that it touches.
 */
class RoughMultiPartTest {
    private val clip = File(System.getProperty("bananashot.roughClip", "D:/bananashot-lab/mac-test/kit/BananaShotKit/clip/m1020_1800_120.mp4"))
    private val ref = File(System.getProperty("bananashot.roughKitRef", "D:/bananashot-lab/mac-test/kit-results/NEWNOMAD-20261213-130228"))
    private val layout = ApplicationLayout.current()

    private fun heavy() {
        assumeTrue(System.getProperty("bananashot.roughHeavy") == "true", "heavy Rough test: -Dbananashot.roughHeavy=true")
        assumeTrue(clip.isFile && File(ref, "rows.json").isFile, "no kit clip or kit reference")
        OnnxRoughRunner.nativePath()
    }

    private fun pipeline() =
        RoughPipeline(layout.ffmpegExecutable, layout.ffprobeExecutable, OnnxRoughRunner.defaultModelDir(), 16)

    @Test
    fun `one file gives exactly the result of before item 29`() {
        heavy()
        val r = pipeline().run(clip)
        val net = RallyNet.load(File(OnnxRoughRunner.defaultModelDir(), RoughPipeline.RALLY_FILE))
        val want = net.prob(net.feats.map { Npy.read2(File(ref, "$it.npy")) })
        val own = net.prob(net.feats.map { mapOf("audio" to r.audio, "mel" to r.mel, "dino" to r.dino, "dinodelta" to r.dinodelta).getValue(it) })
        assertEquals(own.toList(), r.prob.toList(), "prob of the run features")
        for (i in want.indices) assertTrue(abs(want[i] - r.prob[i]) <= 1e-4, "prob $i: ${r.prob[i]} kit ${want[i]}")
        assertEquals(RoughRows.rows(want).map { it.start to it.end }, r.rows.map { it.start to it.end }, "rows")
        same("audio", Npy.read2(File(ref, "audio.npy")), r.audio)
        same("mel", Npy.read2(File(ref, "mel.npy")), r.mel)
        near("dino", Npy.read2(File(ref, "dino.npy")), r.dino, dinoBar)
        near("dinodelta", Npy.read2(File(ref, "dinodelta.npy")), r.dinodelta, deltaBar)

        // S5 range-only read: a range in the second half reads the pictures from 15 s (the range and 60 s before it);
        // the read pictures are exactly those of the full read (the seek finds the keyframes), the sound is all read
        val ranged = pipeline().run(clip, rangeOf = { 75.0..100.0 })
        val info = ranged.parts.single()
        assertEquals(15, info.from)
        assertEquals(ranged.parts.single().read, ranged.prob.size)
        val first = RoughPipeline.pictureSpan(info).first
        assertTrue(first > 0 && ranged.dino.size < r.dino.size, "pictures from $first: ${ranged.dino.size}")
        near("range dino", r.dino.copyOfRange(first, first + ranged.dino.size), ranged.dino, dinoBar)
        // the first read picture has no picture before it in the read (its dinodelta row is 0 and is not used)
        near("range dinodelta", r.dinodelta.copyOfRange(first + 1, first + ranged.dinodelta.size),
            ranged.dinodelta.copyOfRange(1, ranged.dinodelta.size), deltaBar)
        same("range audio", r.audio, ranged.audio)
        assertTrue(ranged.rows.all { it.start >= 75.0 && it.end <= 100.0 })
    }

    @Test
    fun `two files get the features of each file alone and rows on the timeline`(@TempDir dir: File) {
        heavy()
        val a = cut(dir, "a.mp4", 0, 60, sound = true)
        val b = cut(dir, "b.mp4", 60, 60, sound = true)
        val bSilent = cut(dir, "b_silent.mp4", 60, 60, sound = false)
        val p = pipeline()
        val ra = p.run(a)
        val rb = p.run(b)
        val parts = mutableListOf<Pair<Int, Int>>()
        val r = p.run(listOf(RoughPipeline.Part(a), RoughPipeline.Part(bSilent)), part = { i, n -> parts += i to n })

        val (pa, pb) = r.parts
        assertEquals(0.0, pa.startS)
        assertEquals(RoughMedia(layout.ffmpegExecutable, layout.ffprobeExecutable).duration(a)!!, pb.startS, 1e-9)
        assertTrue(pa.hasAudio && !pb.hasAudio)
        assertEquals(listOf(pb), r.silentParts)
        assertEquals(setOf(0 to 2, 1 to 2), parts.toSet())
        // the features of each file are those of a run on that file alone (the silent file: NaN sound rows)
        same("audio a", ra.audio, r.audio.copyOfRange(0, ra.seconds))
        same("mel a", ra.mel, r.mel.copyOfRange(0, ra.seconds))
        near("dino", ra.dino + rb.dino, r.dino, dinoBar)
        near("dinodelta", ra.dinodelta + rb.dinodelta, r.dinodelta, deltaBar)
        assertTrue(r.audio.drop(ra.seconds).all { row -> row.all { it.isNaN() } }, "NaN sound rows for the silent file")
        assertEquals(ra.seconds + rb.seconds, r.prob.size)
        // no row spans the two files
        for (row in r.rows) assertTrue(row.end <= pb.startS || row.start >= pb.startS, "row $row spans the files")
        assertTrue(r.rows.any { it.start >= pb.startS }, "rows in the second file: ${r.rows}")

        // a range inside the first file reads only the first file
        val inA = p.run(listOf(RoughPipeline.Part(a), RoughPipeline.Part(b)), rangeOf = { 5.0..50.0 })
        assertEquals(listOf(true, false), inA.parts.map { it.used })
        assertEquals(ra.seconds, inA.prob.size)
        assertTrue(inA.rows.all { it.start >= 5.0 && it.end <= 50.0 })

        // no sound in any file: a clear error before the long stages
        val e = assertFailsWith<IllegalStateException> { p.run(listOf(RoughPipeline.Part(bSilent))) }
        assertTrue("no sound" in e.message!!, e.message)
    }

    private fun same(name: String, want: Array<FloatArray>, got: Array<FloatArray>) {
        assertEquals(want.size, got.size, "$name rows")
        for (i in want.indices) {
            assertEquals(want[i].size, got[i].size, "$name row $i width")
            for (c in want[i].indices) {
                assertFalse(want[i][c].toRawBits() != got[i][c].toRawBits(), "$name row $i col $c: ${want[i][c]} != ${got[i][c]}")
            }
        }
    }

    /** The step of float16 at [v] (the DINO values are float16 values, as the lab file). */
    private fun halfStep(v: Float): Float {
        val a = abs(v)
        return if (a < 6.1035156e-5f) 5.9604645e-8f else Math.scalb(1f, Math.getExponent(a) - 10)
    }

    /** The bar of a DINO value: [DINO_TOLERANCE] or two float16 steps of the value. */
    private val dinoBar: (Float) -> Float = { maxOf(DINO_TOLERANCE, 2 * halfStep(it)) }

    /** The bar of a dinodelta value (E491: 1.1e-8 at most). */
    private val deltaBar: (Float) -> Float = { 1e-6f }

    private companion object {
        /** E491: the largest DINO difference of another ONNX Runtime thread count on the kit clip was 1.95e-3; 2 x that. */
        const val DINO_TOLERANCE = 4e-3f
    }

    /** As [same], with the largest difference [bar] of each wanted value. */
    private fun near(name: String, want: Array<FloatArray>, got: Array<FloatArray>, bar: (Float) -> Float) {
        assertEquals(want.size, got.size, "$name rows")
        for (i in want.indices) {
            assertEquals(want[i].size, got[i].size, "$name row $i width")
            for (c in want[i].indices) {
                assertTrue(abs(want[i][c] - got[i][c]) <= bar(want[i][c]), "$name row $i col $c: ${want[i][c]} != ${got[i][c]}")
            }
        }
    }

    /** A part of the clip with no new encoding ([sound] false: no sound stream). */
    private fun cut(dir: File, name: String, from: Int, seconds: Int, sound: Boolean): File {
        val out = File(dir, name)
        val cmd = mutableListOf(layout.ffmpegExecutable, "-v", "error", "-y", "-ss", "$from", "-t", "$seconds", "-i", clip.absolutePath,
            "-map", "0:v:0")
        if (sound) cmd += listOf("-map", "0:a:0")
        cmd += listOf("-c", "copy", out.absolutePath)
        val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
        val text = p.inputStream.bufferedReader().readText()
        check(p.waitFor() == 0) { "ffmpeg cut failed: $text" }
        return out
    }
}
