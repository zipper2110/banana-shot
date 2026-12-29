package org.litvin.autodetect.rough

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.litvin.ApplicationLayout
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The Rough ports against the lab Python (A191). The reference files are in the lab folder (REF): a 700 s clip of
 * the m1015 sound (audio.flac of the lab, 24-bit) with feat_audio.npy and feat_mel.npy of the lab scripts, and the
 * rows of lab.segment with the Rough limits of basedelta-r2 (rows_r2.json: the curves of the old rows.json and the
 * full r2 curves of the 8 serve videos; make_rows_r2.py). The test is skipped on a computer with no lab folder.
 *
 * Bars: the hit counts (columns 0 to 4 of the sound features) are equal; the other sound values and the mel values
 * differ by 1e-3 or less; the rows are equal and their prob differs by 1e-6 or less.
 */
class RoughLabReferenceTest {
    private val ref = File(System.getProperty("bananashot.roughRef", "D:/bananashot-lab/ws/s5/a191/ref"))

    @Test
    fun `the sound and mel features are the lab features`() {
        val clip = File(ref, "clip")
        assumeTrue(File(clip, "audio.flac").isFile, "no lab reference folder")
        val seconds = 700
        val audio = RoughAudio()
        val mel = RoughMel(seconds)
        decode(File(clip, "audio.flac")) { buf, frames ->
            audio.add(buf, frames)
            mel.add(buf, frames)
        }
        val a = audio.features(seconds)
        val labA = npy(File(clip, "feat_audio.npy"))
        compare("audio", a, labA, exactColumns = 0..4, bar = 1e-3)
        compare("mel", mel.features(), npy(File(clip, "feat_mel.npy")), exactColumns = IntRange.EMPTY, bar = 1e-3)
    }

    @Test
    fun `the rows are the lab rows`() {
        val file = File(ref, "rows_r2.json")
        assumeTrue(file.isFile, "no lab reference folder")
        val cases = ObjectMapper().readTree(file)
        for (case in cases) {
            val p = case["prob"].map { it.asDouble().toFloat() }.toFloatArray()
            val t1 = case["t1"].takeUnless { it.isNull }?.asDouble()
            val rows = RoughRows.rows(p, case["t0"].asDouble(), t1)
            val want = case["rows"].map { Triple(it[0].asDouble(), it[1].asDouble(), it[2].asDouble()) }
            val name = case["name"].asText()
            assertEquals(want.map { it.first to it.second }, rows.map { it.start to it.end }, name)
            for ((w, r) in want.zip(rows)) assertTrue(abs(w.third - r.prob) <= 1e-6, "$name prob ${r.prob} lab ${w.third}")
        }
    }

    private fun compare(name: String, got: Array<FloatArray>, lab: Array<FloatArray>, exactColumns: IntRange, bar: Double) {
        assertEquals(lab.size, got.size, "$name rows")
        var worst = 0.0
        var where = ""
        for (s in lab.indices) for (c in lab[s].indices) {
            val d = abs(lab[s][c].toDouble() - got[s][c].toDouble())
            if (c in exactColumns) assertEquals(lab[s][c], got[s][c], "$name second $s column $c")
            if (d > worst) { worst = d; where = "second $s column $c: ${got[s][c]} lab ${lab[s][c]}" }
        }
        println("$name: largest difference $worst ($where)")
        assertTrue(worst <= bar, "$name: largest difference $worst at $where")
    }

    /** ffmpeg as a separate process, as the runner: 24 kHz stereo, s32le shifted right by 8 (the 24-bit samples). */
    private fun decode(file: File, sink: (IntArray, Int) -> Unit) {
        val ffmpeg = ApplicationLayout.current().ffmpegExecutable
        val p = ProcessBuilder(ffmpeg, "-v", "error", "-i", file.absolutePath, "-map", "0:a:0", "-ac", "2", "-ar", "24000",
            "-c:a", "pcm_s32le", "-f", "s32le", "pipe:1").redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val bytes = ByteArray(8 * 24_000)
        val ints = IntArray(2 * 24_000)
        var carry = 0
        p.inputStream.use { input ->
            while (true) {
                val n = input.read(bytes, carry, bytes.size - carry)
                if (n < 0) break
                val total = carry + n
                val frames = total / 8
                val bb = ByteBuffer.wrap(bytes, 0, frames * 8).order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until 2 * frames) ints[i] = bb.getInt() shr 8
                sink(ints, frames)
                carry = total - frames * 8
                System.arraycopy(bytes, frames * 8, bytes, 0, carry)
            }
        }
        assertEquals(0, p.waitFor(), "ffmpeg")
    }

    private fun npy(file: File): Array<FloatArray> = Npy.read2(file)
}
