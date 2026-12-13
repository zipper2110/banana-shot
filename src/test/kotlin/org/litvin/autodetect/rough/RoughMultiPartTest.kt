package org.litvin.autodetect.rough

import com.fasterxml.jackson.databind.ObjectMapper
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
 * - One file gives exactly the result of before (the A191 equality holds): the same rows and the same probability and
 *   feature values.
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
        val want = ObjectMapper().readTree(File(ref, "rows.json"))["rows"].map { Triple(it[0].asDouble(), it[1].asDouble(), it[2].asDouble()) }
        assertEquals(want, r.rows.map { Triple(it.start, it.end, it.prob) })
        assertEquals(Npy.read1(File(ref, "prob.npy")).toList(), r.prob.toList(), "prob")
        same("audio", Npy.read2(File(ref, "audio.npy")), r.audio)
        same("mel", Npy.read2(File(ref, "mel.npy")), r.mel)
        same("dino", Npy.read2(File(ref, "dino.npy")), r.dino)
        same("dinodelta", Npy.read2(File(ref, "dinodelta.npy")), r.dinodelta)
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

    @Test
    fun `the rally over the first cut of S2's three files keeps its piece before the cut`() {
        heavy()
        val dir = File(System.getProperty("bananashot.roughCutDir", "D:/bananashot-lab/ws/s2/a197/cut"))
        val files = (0..2).map { File(dir, "three_$it.mp4") }
        assumeTrue(files.all { it.isFile }, "no cut files of S2")
        val r = pipeline().run(files.map { RoughPipeline.Part(it) })
        val cut = r.parts[1].startS
        val first = r.parts[0].seconds
        println("cut at $cut s; prob around the cut: " +
            (first - 8 until first + 14).joinToString(" ") { "%d:%.2f".format(java.util.Locale.ROOT, it, r.prob[it]) })
        println("rows: " + r.rows.joinToString(" ") { "%.3f-%.3f".format(java.util.Locale.ROOT, it.start, it.end) })
        // the one-file run has the row 197 to 213 s
        assertTrue(r.rows.any { it.start in 196.0..198.0 && kotlin.math.abs(it.end - cut) < 1e-6 }, "the piece before the cut")
        assertTrue(r.rows.any { kotlin.math.abs(it.start - cut) < 1e-6 && it.end in 212.0..214.0 }, "the piece after the cut")
        for (row in r.rows) for (p in r.parts.drop(1)) {
            assertTrue(row.end <= p.startS + 1e-9 || row.start >= p.startS - 1e-9, "row $row spans the cut at ${p.startS}")
        }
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
