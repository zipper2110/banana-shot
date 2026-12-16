package org.litvin.autodetect.rough

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.sqrt

/**
 * The image stage of the Rough level (A191): a port of `feat_dino.py` (the lab stays the reference). DINOv2 ViT-S/14
 * at 252 x 448 runs in ONNX Runtime on the CPU (the ONNX file of ws/s5/a191/export_dino.py: input "rgb" float
 * [B, 252, 448, 3] of 0 to 255, outputs "clsmean" [B, 768] and "grid" [B, 2304]).
 *
 * Output for each picture: the feat_dino row (the CLS token and the mean of the patch tokens, rounded to float16 as
 * the lab file) and the feat_dinodelta row (the cosine distance to the picture before, for each of the 6 grid cells
 * and for the patch mean; computed from the float32 values, as the lab).
 */
class RoughImage(model: File, threads: Int = ortThreads(), private val batch: Int = BATCH) :
    AutoCloseable {
    // the guard before the first ONNX Runtime load: an old C++ runtime stops the JVM there ([CppRuntime])
    init {
        CppRuntime.check()
    }

    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession = env.createSession(model.absolutePath, OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(threads)
        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        // E491: the threads do not spin while they wait, so the picture reader keeps its cores
        addConfigEntry("session.intra_op.allow_spinning", "0")
    })
    private val pending = ArrayList<ByteArray>()
    private val dino = ArrayList<FloatArray>()
    private val delta = ArrayList<FloatArray>()
    private var prevGrid: FloatArray? = null
    private var prevFull: FloatArray? = null

    /** Adds one picture: RGB bytes of [RoughMedia.WIDTH] x [RoughMedia.HEIGHT]. */
    fun add(rgb: ByteArray) {
        pending.add(rgb)
        if (pending.size == batch) flush()
    }

    /** The feat_dino rows (n x 768) and the feat_dinodelta rows (n x 7) of all pictures. */
    fun features(): Pair<Array<FloatArray>, Array<FloatArray>> {
        flush()
        return dino.toTypedArray() to delta.toTypedArray()
    }

    /**
     * Item 29: the rows of the file so far (as [features]), then a new start for the next file: no rows, and no picture
     * before (so the first dinodelta row of each file is 0, as in a run on that file alone). The ONNX session stays.
     */
    fun endPart(): Pair<Array<FloatArray>, Array<FloatArray>> {
        val r = features()
        dino.clear()
        delta.clear()
        prevGrid = null
        prevFull = null
        return r
    }

    val count: Int get() = dino.size + pending.size

    /** The count of pictures of this file with rows (the pictures of a batch get their rows when the batch is full). */
    val rows: Int get() = dino.size

    /**
     * The rows of the pictures [from] to [rows] of this file, and the values of the last picture (for [restore]).
     * Only right after a full batch: then no picture waits for its rows.
     */
    fun snapshot(from: Int): RoughResume.Rows {
        check(pending.isEmpty()) { "a picture waits for its rows" }
        return RoughResume.Rows(dino.subList(from, dino.size).toTypedArray(), delta.subList(from, delta.size).toTypedArray(),
            prevGrid, prevFull)
    }

    /** A continued file: the saved rows of its first pictures and the values of the last of them (the picture before). */
    fun restore(saved: RoughResume.Rows) {
        check(pending.isEmpty() && dino.isEmpty()) { "restore only at the start of a file" }
        dino.addAll(saved.dino)
        delta.addAll(saved.delta)
        prevGrid = saved.prevGrid
        prevFull = saved.prevFull
    }

    private fun flush() {
        if (pending.isEmpty()) return
        val b = pending.size
        val px = RoughMedia.WIDTH * RoughMedia.HEIGHT * 3
        val input = FloatBuffer.allocate(b * px)
        for (rgb in pending) for (i in 0 until px) input.put((rgb[i].toInt() and 0xFF).toFloat())
        input.rewind()
        OnnxTensor.createTensor(env, input, longArrayOf(b.toLong(), RoughMedia.HEIGHT.toLong(), RoughMedia.WIDTH.toLong(), 3)).use { t ->
            session.run(mapOf("rgb" to t)).use { out ->
                @Suppress("UNCHECKED_CAST")
                val cm = out.get("clsmean").get().value as Array<FloatArray>
                @Suppress("UNCHECKED_CAST")
                val gr = out.get("grid").get().value as Array<FloatArray>
                for (k in 0 until b) add(cm[k], gr[k])
            }
        }
        pending.clear()
    }

    private fun add(clsmean: FloatArray, grid: FloatArray) {
        dino.add(FloatArray(clsmean.size) { Half.round(clsmean[it]) })
        val full = clsmean.copyOfRange(DIM, 2 * DIM)
        val row = FloatArray(7)
        val pg = prevGrid
        val pf = prevFull
        if (pg != null && pf != null) {
            // grid is 384 x 6 (feat_dino.py: g.flatten(1) of [384, 2, 3]): cell c of channel j is at j * 6 + c
            for (c in 0 until 6) row[c] = cosDistance(grid, pg, stride = 6, offset = c)
            row[6] = cosDistance(full, pf, stride = 1, offset = 0)
        }
        delta.add(row)
        prevGrid = grid
        prevFull = full
    }

    override fun close() {
        session.close()
    }

    companion object {
        const val DIM = 384
        const val BATCH = 8

        /**
         * E491: the ONNX Runtime threads of DINOv2 for [logical] processors: half of them minus 2, from 4 to 6. On the
         * dev PC (16 logical processors) DINOv2 alone took the same time with 4 and 16 threads; more threads only took
         * the cores from the picture reader. The rule assumes 2 logical processors on each core (SMT).
         *
         * Apple silicon ([os] Mac, [arch] aarch64) has no SMT: all logical processors. S6 on a MacBook Air M1 (8 cores,
         * m1113t 0 to 600 s): 8 threads 91 s, 6 threads 97 s, the E491 rule (4) 113 s; the rows and all features were
         * byte-equal. Windows and Intel Macs keep the E491 rule.
         *
         * The system property `bananashot.roughOrtThreads` sets another count (tests); it wins over both rules.
         */
        fun ortThreads(
            logical: Int = Runtime.getRuntime().availableProcessors(),
            os: String = System.getProperty("os.name").orEmpty(),
            arch: String = System.getProperty("os.arch").orEmpty(),
        ): Int {
            System.getProperty("bananashot.roughOrtThreads")?.toIntOrNull()?.takeIf { it > 0 }?.let { return it }
            val c = cores(logical, os, arch)
            return if (appleSilicon(os, arch)) c else (c - 2).coerceIn(4, 6)
        }

        /** Apple silicon: macOS ([os] "Mac ...") on [arch] aarch64. It has no SMT: one logical processor on each core. */
        fun appleSilicon(os: String = System.getProperty("os.name").orEmpty(), arch: String = System.getProperty("os.arch").orEmpty()): Boolean =
            os.startsWith("Mac", ignoreCase = true) && arch.equals("aarch64", ignoreCase = true)

        /**
         * The cores for [logical] processors: all of them on Apple silicon ([appleSilicon]), else half of them (the E491
         * rule: 2 logical processors on each core, SMT). The one rule of [ortThreads], [OnnxRoughRunner.poseThreads] and
         * the serve estimate ([OnnxRoughRunner.serveSecondsFor]).
         */
        fun cores(
            logical: Int = Runtime.getRuntime().availableProcessors(),
            os: String = System.getProperty("os.name").orEmpty(),
            arch: String = System.getProperty("os.arch").orEmpty(),
        ): Int = if (appleSilicon(os, arch)) logical.coerceAtLeast(1) else (logical / 2).coerceAtLeast(1)

        /** 1 - a.b / (|a| |b| + 1e-6) over the [DIM] values at offset + j * stride. */
        internal fun cosDistance(a: FloatArray, b: FloatArray, stride: Int, offset: Int): Float {
            var ab = 0.0
            var aa = 0.0
            var bb = 0.0
            for (j in 0 until DIM) {
                val x = a[offset + j * stride].toDouble()
                val y = b[offset + j * stride].toDouble()
                ab += x * y; aa += x * x; bb += y * y
            }
            return (1 - ab / (sqrt(aa) * sqrt(bb) + 1e-6)).toFloat()
        }
    }

    /** Rounding of a float to the nearest float16 value (ties to even), as numpy astype(float16). */
    internal object Half {
        fun round(f: Float): Float = toFloat(fromFloat(f))

        fun fromFloat(f: Float): Int {
            val bits = java.lang.Float.floatToRawIntBits(f)
            val sign = (bits ushr 16) and 0x8000
            val exp = (bits ushr 23) and 0xFF
            var mant = bits and 0x7FFFFF
            if (exp == 0xFF) return sign or 0x7C00 or (if (mant != 0) 0x200 else 0)
            val e = exp - 127 + 15
            if (e >= 0x1F) return sign or 0x7C00
            if (e <= 0) {
                if (e < -10) return sign
                mant = mant or 0x800000
                val shift = 14 - e
                var h = mant ushr shift
                val rest = mant and ((1 shl shift) - 1)
                val halfway = 1 shl (shift - 1)
                if (rest > halfway || (rest == halfway && (h and 1) == 1)) h++
                return sign or h
            }
            var h = (e shl 10) or (mant ushr 13)
            val rest = mant and 0x1FFF
            if (rest > 0x1000 || (rest == 0x1000 && (h and 1) == 1)) h++
            return sign or h
        }

        fun toFloat(h: Int): Float {
            val sign = (h and 0x8000) shl 16
            val exp = (h ushr 10) and 0x1F
            val mant = h and 0x3FF
            val bits = when {
                exp == 0 && mant == 0 -> sign
                exp == 0 -> {
                    var e = -14
                    var m = mant
                    while (m and 0x400 == 0) { m = m shl 1; e-- }
                    sign or ((e + 127) shl 23) or ((m and 0x3FF) shl 13)
                }
                exp == 0x1F -> sign or 0x7F800000 or (mant shl 13)
                else -> sign or ((exp - 15 + 127) shl 23) or (mant shl 13)
            }
            return java.lang.Float.intBitsToFloat(bits)
        }
    }
}
