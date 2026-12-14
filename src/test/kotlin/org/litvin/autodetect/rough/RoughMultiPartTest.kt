package org.litvin.autodetect.rough

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import org.litvin.ApplicationLayout
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Item 29: Rough runs on real video (about 3 minutes of CPU). The test runs only with `-Dbananashot.roughHeavy=true`
 * and the lab files: the 120 s kit clip of m1020 and the result of the kit run on the dev PC before item 29 (A192).
 *
 * - One file gives exactly the features of before (the A191 equality holds). The kit run had the first rally model,
 *   so the probability must be the rally model of the app (basedelta-r2) on the kit features, and the rows must be the
 *   rows of that probability.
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
        assertEquals(want.toList(), r.prob.toList(), "prob")
        assertEquals(RoughRows.rows(want), r.rows)
        same("audio", Npy.read2(File(ref, "audio.npy")), r.audio)
        same("mel", Npy.read2(File(ref, "mel.npy")), r.mel)
        same("dino", Npy.read2(File(ref, "dino.npy")), r.dino)
        same("dinodelta", Npy.read2(File(ref, "dinodelta.npy")), r.dinodelta)

        // S5 range-only read: a range in the second half reads the pictures from 15 s (the range and 60 s before it);
        // the read pictures are exactly those of the full read (the seek finds the keyframes), the sound is all read
        val ranged = pipeline().run(clip, rangeOf = { 75.0..100.0 })
        val info = ranged.parts.single()
        assertEquals(15, info.from)
        assertEquals(ranged.parts.single().read, ranged.prob.size)
        val first = RoughPipeline.pictureSpan(info).first
        assertTrue(first > 0 && ranged.dino.size < r.dino.size, "pictures from $first: ${ranged.dino.size}")
        same("range dino", r.dino.copyOfRange(first, first + ranged.dino.size), ranged.dino)
        // the first read picture has no picture before it in the read (its dinodelta row is 0 and is not used)
        same("range dinodelta", r.dinodelta.copyOfRange(first + 1, first + ranged.dinodelta.size),
            ranged.dinodelta.copyOfRange(1, ranged.dinodelta.size))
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
        same("dino", ra.dino + rb.dino, r.dino)
        same("dinodelta", ra.dinodelta + rb.dinodelta, r.dinodelta)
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
