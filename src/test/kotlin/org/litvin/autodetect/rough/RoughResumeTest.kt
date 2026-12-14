package org.litvin.autodetect.rough

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import org.litvin.ApplicationLayout
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The saved stage results of a Rough run ([RoughResume]; the user bug "Continue the run starts over from step 1").
 *
 * - The light tests: the files give back what was saved; a file with another key, or a part of a file, is not used and
 *   is deleted; the chunks stop at the first chunk that is not there.
 * - The heavy tests (`-Dbananashot.roughHeavy=true`, the 120 s kit clip): a run stopped at 50 % of the image stage
 *   continues after the last saved chunk, and a run stopped in the audio stage keeps the media stage. The continued run
 *   gives the rows of a full run exactly; the DINO values within the bars of [RoughMultiPartTest] (E492).
 */
class RoughResumeTest {
    private fun rows(n: Int, w: Int, seed: Float) = Array(n) { i -> FloatArray(w) { j -> seed + i * 0.5f + j * 0.25f } }

    private fun assertRows(want: Array<FloatArray>, got: Array<FloatArray>) {
        assertEquals(want.size, got.size)
        want.indices.forEach { assertContentEquals(want[it], got[it]) }
    }

    @Test
    fun `the saved results come back with the same key`(@TempDir dir: File) {
        val r = RoughResume(dir, chunk = 8)
        val probe = RoughMedia.Probe(doubleArrayOf(0.0, 1.0), true, 2, doubleArrayOf(0.0, 0.5, 1.0), 1920, null)
        r.saveMedia("m", listOf(RoughPipeline.Probed(probe, true, 3.5, 2.25)))
        val media = assertNotNull(r.media("m")).single()
        assertContentEquals(probe.pictureTimes, media.probe.pictureTimes)
        assertContentEquals(probe.frameTimes, media.probe.frameTimes)
        assertEquals(listOf<Any?>(true, 2, 1920, null, true, 3.5, 2.25),
            listOf(media.probe.fps1, media.probe.seconds, media.probe.width, media.probe.height, media.sound, media.start, media.length))
        r.saveAudio(0, "a", rows(3, 4, 1f), rows(3, 2, Float.NaN))
        val audio = assertNotNull(r.audio(0, "a"))
        assertRows(rows(3, 4, 1f), audio.first)
        assertTrue(audio.second.all { row -> row.all { it.isNaN() } })
        r.saveChunk(0, 0, "i", RoughResume.Rows(rows(8, 5, 0f), rows(8, 7, 1f), FloatArray(4) { it.toFloat() }, FloatArray(2)))
        r.saveChunk(0, 1, "i", RoughResume.Rows(rows(8, 5, 9f), rows(8, 7, 2f), FloatArray(4) { 7f }, FloatArray(2) { 3f }))
        val chunks = assertNotNull(r.chunks(0, "i"))
        assertRows(rows(8, 5, 0f) + rows(8, 5, 9f), chunks.dino)
        assertRows(rows(8, 7, 1f) + rows(8, 7, 2f), chunks.delta)
        assertContentEquals(FloatArray(4) { 7f }, chunks.prevGrid)
        assertContentEquals(FloatArray(2) { 3f }, chunks.prevFull)
        r.saveImage(0, "i", RoughResume.ImageDone(rows(16, 5, 0f) to rows(16, 7, 1f), intArrayOf(40, 41), rows(2, 5, 4f) to rows(2, 7, 5f)))
        assertFalse(File(dir, "image-0-0.bin").exists(), "a done file has no chunks")
        val done = assertNotNull(r.image(0, "i"))
        assertRows(rows(16, 5, 0f), done.window.first)
        assertContentEquals(intArrayOf(40, 41), done.sampled)
        assertRows(rows(2, 7, 5f), assertNotNull(done.samples).second)
        assertTrue(dir.listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    @Test
    fun `another key or a part of a file is not used, and the file goes`(@TempDir dir: File) {
        val r = RoughResume(dir, chunk = 8)
        r.saveAudio(0, "video A|seconds 10", rows(2, 3, 0f), rows(2, 3, 0f))
        assertNull(r.audio(0, "video B|seconds 10"))
        assertFalse(File(dir, "audio-0.bin").exists())
        // a stop or a crash in the middle of a write: the end mark is not there
        r.saveAudio(1, "k", rows(2, 3, 0f), rows(2, 3, 0f))
        val file = File(dir, "audio-1.bin")
        file.writeBytes(file.readBytes().copyOf(file.length().toInt() - 6))
        assertNull(r.audio(1, "k"))
        assertFalse(file.exists())
        // a chunk of another DINO model: no chunk is used
        r.saveChunk(2, 0, "dino A", RoughResume.Rows(rows(8, 5, 0f), rows(8, 7, 0f), null, null))
        assertNull(r.chunks(2, "dino B"))
    }

    @Test
    fun `the chunks stop at the first chunk that is not there`(@TempDir dir: File) {
        val r = RoughResume(dir, chunk = 8)
        for (c in listOf(0, 1, 3)) r.saveChunk(0, c, "k", RoughResume.Rows(rows(8, 5, c.toFloat()), rows(8, 7, 0f), null, null))
        assertEquals(16, assertNotNull(r.chunks(0, "k")).dino.size)
        assertFalse(File(dir, "image-0-3.bin").exists(), "a chunk after a gap is of no use")
        assertFailsWith<IllegalArgumentException> { RoughResume(dir, chunk = 12) }
    }

    // ---- heavy: real video ----

    private val clip = File(System.getProperty("bananashot.roughClip", "D:/bananashot-lab/mac-test/kit/BananaShotKit/clip/m1020_1800_120.mp4"))
    private val layout = ApplicationLayout.current()

    private fun heavy() {
        assumeTrue(System.getProperty("bananashot.roughHeavy") == "true", "heavy Rough test: -Dbananashot.roughHeavy=true")
        assumeTrue(clip.isFile, "no kit clip")
        OnnxRoughRunner.nativePath()
    }

    private fun pipeline() = RoughPipeline(layout.ffmpegExecutable, layout.ffprobeExecutable, OnnxRoughRunner.defaultModelDir(), 16)

    /** The rows exactly, the DINO values within the E492 bars, the sound exactly. */
    private fun assertSame(full: RoughPipeline.Result, got: RoughPipeline.Result) {
        assertEquals(full.rows.map { it.start to it.end }, got.rows.map { it.start to it.end }, "rows")
        for (i in full.prob.indices) assertTrue(abs(full.prob[i] - got.prob[i]) <= 1e-4, "prob $i: ${got.prob[i]} full ${full.prob[i]}")
        assertEquals(full.dino.size, got.dino.size)
        for (i in full.dino.indices) for (j in full.dino[i].indices) {
            val a = full.dino[i][j]
            assertTrue(abs(a - got.dino[i][j]) <= maxOf(4e-3f, 2 * Math.ulp(a) * 8192), "dino $i $j: ${got.dino[i][j]} full $a")
        }
        for (i in full.dinodelta.indices) for (j in full.dinodelta[i].indices) {
            assertTrue(abs(full.dinodelta[i][j] - got.dinodelta[i][j]) <= 1e-6f, "dinodelta $i $j")
        }
        assertEquals(full.audio.map { it.toList() }, got.audio.map { it.toList() })
        assertEquals(full.mel.map { it.toList() }, got.mel.map { it.toList() })
    }

    private class Events {
        val skipped = ArrayList<String>()
        val resumed = ArrayList<Pair<String, Double>>()
        val parts = HashMap<String, Double>()
    }

    private fun run(resume: RoughResume, events: Events, stopWhen: (Events) -> Boolean = { false }): RoughPipeline.Result =
        pipeline().run(
            listOf(RoughPipeline.Part(clip, 0.0)),
            progress = { stage, part -> events.parts[stage] = part },
            cancel = { stopWhen(events) },
            resume = resume,
            skipped = { events.skipped += it },
            resumed = { stage, part -> events.resumed += stage to part },
        )

    @Test
    fun `a run stopped at 50 % of the image stage continues after the last saved chunk`(@TempDir dir: File) {
        heavy()
        var t = System.nanoTime()
        val full = pipeline().run(clip)
        val fullSeconds = (System.nanoTime() - t) / 1e9
        val resume = RoughResume(dir)
        t = System.nanoTime()
        assertFailsWith<InterruptedException> { run(resume, Events()) { (it.parts[RoughPipeline.IMAGE] ?: 0.0) >= 0.5 } }
        val stopSeconds = (System.nanoTime() - t) / 1e9
        assertTrue(File(dir, "media.bin").isFile && File(dir, "audio-0.bin").isFile && File(dir, "image-0-0.bin").isFile)
        assertFalse(File(dir, "image-0.bin").exists())
        val events = Events()
        t = System.nanoTime()
        val again = run(resume, events)
        val againSeconds = (System.nanoTime() - t) / 1e9
        assertEquals(listOf(RoughPipeline.MEDIA, RoughPipeline.AUDIO), events.skipped)
        val pictures = full.dino.size
        assertEquals(listOf(RoughPipeline.IMAGE to RoughResume.CHUNK.toDouble() / pictures), events.resumed)
        assertSame(full, again)
        println("RESUME full ${"%.1f".format(fullSeconds)} s, stopped after ${"%.1f".format(stopSeconds)} s, " +
            "continued ${"%.1f".format(againSeconds)} s (stages ${again.stageSeconds}), pictures $pictures, " +
            "saved ${resume.bytes()} bytes for ${full.seconds} s of video")
        // a third run: all stages are done; only the rally stage runs
        val third = Events()
        assertSame(full, run(resume, third))
        assertEquals(listOf(RoughPipeline.MEDIA, RoughPipeline.AUDIO, RoughPipeline.IMAGE), third.skipped)
    }

    @Test
    fun `a run stopped in the audio stage keeps the media stage`(@TempDir dir: File) {
        heavy()
        val resume = RoughResume(dir)
        assertFailsWith<InterruptedException> { run(resume, Events()) { RoughPipeline.AUDIO in it.parts } }
        assertTrue(File(dir, "media.bin").isFile)
        assertFalse(File(dir, "audio-0.bin").exists())
        val events = Events()
        val again = run(resume, events)
        assertEquals(listOf(RoughPipeline.MEDIA), events.skipped)
        assertEquals(emptyList(), events.resumed)
        assertSame(pipeline().run(clip), again)
    }
}
