package org.litvin.autodetect.rough

import com.fasterxml.jackson.databind.ObjectMapper
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The output files of a Rough run for the lab comparison (ws/s5/a191/compare.py, compare_runs.py): rows.json, prob.npy,
 * audio.npy, mel.npy, dino.npy (by picture), dinodelta.npy and picture_times.npy. [RoughRunMain] and [KitRunMain] write
 * them. Only java.base and Jackson: the kit runs this on the release runtime (A192).
 */
object RoughOutput {
    fun write(out: File, r: RoughPipeline.Result, info: Map<String, Any?>) {
        npy(File(out, "prob.npy"), arrayOf(r.prob))
        npy(File(out, "audio.npy"), r.audio)
        npy(File(out, "mel.npy"), r.mel)
        npy(File(out, "dino.npy"), r.dino)
        npy(File(out, "dinodelta.npy"), r.dinodelta)
        npy(File(out, "picture_times.npy"), arrayOf(FloatArray(r.probe.pictureTimes.size) { r.probe.pictureTimes[it].toFloat() }))
        ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(File(out, "rows.json"), info + mapOf(
            "seconds" to r.seconds, "fps1" to r.probe.fps1, "pictures" to r.dino.size, "stageSeconds" to r.stageSeconds,
            "pixelPath" to "1920 nv12, PIL reduce(2) + BILINEAR",
            "rows" to r.rows.map { listOf(it.start, it.end, it.prob) },
        ))
    }

    /** A float32 .npy file; one row becomes a 1-D array. */
    fun npy(file: File, rows: Array<FloatArray>) {
        val cols = rows.firstOrNull()?.size ?: 0
        val shape = if (rows.size == 1) "($cols,)" else "(${rows.size}, $cols)"
        var header = "{'descr': '<f4', 'fortran_order': False, 'shape': $shape, }"
        val pad = 64 - (10 + header.length + 1) % 64
        header += " ".repeat(pad % 64) + "\n"
        DataOutputStream(file.outputStream().buffered()).use { o ->
            o.write(byteArrayOf(0x93.toByte()) + "NUMPY".toByteArray() + byteArrayOf(1, 0))
            o.write(header.length and 0xFF); o.write(header.length shr 8)
            o.write(header.toByteArray())
            val bb = ByteBuffer.allocate(cols * 4).order(ByteOrder.LITTLE_ENDIAN)
            for (row in rows) { bb.clear(); for (v in row) bb.putFloat(v); o.write(bb.array()) }
        }
    }
}
