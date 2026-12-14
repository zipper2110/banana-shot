package org.litvin.autodetect.rough

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * The saved stage results of a Rough run, so that "Continue the run" and "Try again" do not run the done stages again
 * (the user bug of 2026-12-14: a run stopped in step 3 started over from step 1). The files are in [folder] (the
 * folder [FOLDER] in the work folder of the run, so "Erase and start over" deletes them with the work folder):
 *
 * - `media.bin`: the probe and media data of all video files (the media stage).
 * - `audio-<j>.bin`: the sound and mel rows of the read file j (the audio stage, saved when the file is done).
 * - `image-<j>-<c>.bin`: the DINO and dinodelta rows of the chunk c ([chunk] pictures) of the read file j, and the
 *   values of the last picture of the chunk (the dinodelta of the next picture needs them). Saved while the stage runs.
 * - `image-<j>.bin`: all rows of the read file j and its sample pictures (option B), when the file is done. Then its
 *   chunk files go.
 *
 * Each file starts with a key: the identity of the video files ([org.litvin.autodetect.VideoIdentity]), the pictures
 * that the match range reads, the SHA-256 of the DINO model and [PIXEL_PATH]. A file with another key, or a file that
 * cannot be read, is not used, and it is deleted: that stage (or that file) runs again. The count of threads is not in
 * the key (E492: the rows are equal). The rally rows are not saved: they come again from the saved features in about
 * 1 s, so a new rally model gives new rows. Each file is written to a temporary file first and then moved, so a stop
 * or a crash never leaves a part of a file.
 */
class RoughResume(val folder: File, val chunk: Int = CHUNK) {
    init {
        require(chunk > 0 && chunk % RoughImage.BATCH == 0) { "the chunk must be a multiple of the batch" }
    }

    /**
     * The rows of the first pictures of a read file: [dino], [delta], and the values of the last of these pictures
     * ([prevGrid], [prevFull]; the dinodelta of the next picture needs them).
     */
    class Rows(
        val dino: Array<FloatArray>,
        val delta: Array<FloatArray>,
        val prevGrid: FloatArray?,
        val prevFull: FloatArray?,
    )

    /** All rows of a done read file ([window]) and its sample pictures (option B: [sampled], [samples]). */
    class ImageDone(val window: Pair<Array<FloatArray>, Array<FloatArray>>, val sampled: IntArray, val samples: Pair<Array<FloatArray>, Array<FloatArray>>?)

    internal fun saveMedia(key: String, probed: List<RoughPipeline.Probed>) = write(File(folder, "media.bin"), key) { out ->
        out.writeInt(probed.size)
        for (p in probed) {
            writeDoubles(out, p.probe.pictureTimes)
            out.writeBoolean(p.probe.fps1)
            out.writeInt(p.probe.seconds)
            writeDoubles(out, p.probe.frameTimes)
            out.writeInt(p.probe.width ?: -1)
            out.writeInt(p.probe.height ?: -1)
            out.writeBoolean(p.sound)
            out.writeDouble(p.start)
            out.writeDouble(p.length)
        }
    }

    internal fun media(key: String): List<RoughPipeline.Probed>? = read(File(folder, "media.bin"), key) { input ->
        List(input.readInt()) {
            val probe = RoughMedia.Probe(
                pictureTimes = readDoubles(input),
                fps1 = input.readBoolean(),
                seconds = input.readInt(),
                frameTimes = readDoubles(input),
                width = input.readInt().takeIf { it >= 0 },
                height = input.readInt().takeIf { it >= 0 },
            )
            RoughPipeline.Probed(probe, input.readBoolean(), input.readDouble(), input.readDouble())
        }
    }

    fun saveAudio(j: Int, key: String, audio: Array<FloatArray>, mel: Array<FloatArray>) = write(File(folder, "audio-$j.bin"), key) { out ->
        writeRows(out, audio)
        writeRows(out, mel)
    }

    fun audio(j: Int, key: String): Pair<Array<FloatArray>, Array<FloatArray>>? =
        read(File(folder, "audio-$j.bin"), key) { input -> readRows(input) to readRows(input) }

    /** Saves the chunk [c] of the read file [j]: the rows [Rows.dino] and [Rows.delta] of the pictures c x [chunk] on. */
    fun saveChunk(j: Int, c: Int, key: String, rows: Rows) = write(chunkFile(j, c), key) { out ->
        writeRows(out, rows.dino)
        writeRows(out, rows.delta)
        writeFloats(out, rows.prevGrid ?: FloatArray(0))
        writeFloats(out, rows.prevFull ?: FloatArray(0))
    }

    /**
     * The saved chunks of the read file [j], from chunk 0 up to the first chunk that is not there or not valid (the
     * chunks after it are deleted). Null when there is no valid chunk 0.
     */
    fun chunks(j: Int, key: String): Rows? {
        val dino = ArrayList<FloatArray>()
        val delta = ArrayList<FloatArray>()
        var grid: FloatArray? = null
        var full: FloatArray? = null
        var c = 0
        while (true) {
            val part = read(chunkFile(j, c), key) { input ->
                // the first picture of a file has no picture before it: no values (empty in the file)
                Rows(readRows(input), readRows(input), readFloats(input).takeIf { it.isNotEmpty() }, readFloats(input).takeIf { it.isNotEmpty() })
            } ?: break
            if (part.dino.size != chunk || part.delta.size != chunk) {
                chunkFile(j, c).delete()
                break
            }
            dino.addAll(part.dino)
            delta.addAll(part.delta)
            grid = part.prevGrid
            full = part.prevFull
            c++
        }
        // a later chunk with no chunk before it is of no use
        folder.listFiles { f -> f.name.startsWith("image-$j-") }?.forEach { f ->
            val n = f.name.removePrefix("image-$j-").removeSuffix(".bin").toIntOrNull()
            if (n != null && n > c) f.delete()
        }
        if (c == 0) return null
        return Rows(dino.toTypedArray(), delta.toTypedArray(), grid, full)
    }

    /** Saves all rows of the read file [j] and its sample pictures, then deletes its chunks. */
    fun saveImage(j: Int, key: String, done: ImageDone) {
        write(File(folder, "image-$j.bin"), key) { out ->
            writeRows(out, done.window.first)
            writeRows(out, done.window.second)
            out.writeInt(done.sampled.size)
            done.sampled.forEach { out.writeInt(it) }
            out.writeBoolean(done.samples != null)
            done.samples?.let { writeRows(out, it.first); writeRows(out, it.second) }
        }
        folder.listFiles { f -> f.name.startsWith("image-$j-") }?.forEach { it.delete() }
    }

    fun image(j: Int, key: String): ImageDone? = read(File(folder, "image-$j.bin"), key) { input ->
        val window = readRows(input) to readRows(input)
        val sampled = IntArray(input.readInt()) { input.readInt() }
        val samples = if (input.readBoolean()) readRows(input) to readRows(input) else null
        ImageDone(window, sampled, samples)
    }

    /** The bytes of all saved files (for the report of the disk use). */
    fun bytes(): Long = folder.listFiles()?.sumOf { it.length() } ?: 0L

    private fun chunkFile(j: Int, c: Int) = File(folder, "image-$j-$c.bin")

    private fun write(file: File, key: String, body: (DataOutputStream) -> Unit) {
        folder.mkdirs()
        val tmp = File(folder, file.name + ".tmp")
        DataOutputStream(BufferedOutputStream(FileOutputStream(tmp), 1 shl 16)).use { out ->
            out.writeInt(MAGIC)
            out.writeInt(VERSION)
            out.writeUTF(key)
            body(out)
            out.writeInt(MAGIC)
        }
        try {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: AtomicMoveNotSupportedException) {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    /** The data of [file] when its key is [key] and it is complete; else null, and the file is deleted. */
    private fun <T> read(file: File, key: String, body: (DataInputStream) -> T): T? {
        if (!file.isFile) return null
        val value = runCatching {
            DataInputStream(BufferedInputStream(FileInputStream(file), 1 shl 16)).use { input ->
                if (input.readInt() != MAGIC || input.readInt() != VERSION || input.readUTF() != key) return@use null
                body(input).takeIf { input.readInt() == MAGIC }
            }
        }.getOrNull()
        if (value == null) file.delete()
        return value
    }

    companion object {
        /** The folder of the saved stage results in the work folder of a run. */
        const val FOLDER = "rough-resume"

        /** The pictures of one chunk of the image stage: about 1 min of video (one picture each second). */
        const val CHUNK = 64

        /**
         * The version of the way from the video to the DINO input (decode, scale, PilResize) and of the features; a
         * change of that way must change this text, so that no saved DINO row of the old way is used.
         */
        // 1920 px nv12, PIL reduce(2) + BILINEAR to 448 x 252; DINO rounded to float16, and dinodelta
        const val PIXEL_PATH = "nv12-1920_pil-reduce2-bilinear-448x252_dino-f16-delta_v1"

        private const val MAGIC = 0x42535252 // "BSRR"
        private const val VERSION = 1

        private fun writeDoubles(out: DataOutputStream, values: DoubleArray) {
            out.writeInt(values.size)
            values.forEach { out.writeDouble(it) }
        }

        private fun readDoubles(input: DataInputStream) = DoubleArray(input.readInt()) { input.readDouble() }

        private fun writeFloats(out: DataOutputStream, values: FloatArray) {
            out.writeInt(values.size)
            values.forEach { out.writeFloat(it) }
        }

        private fun readFloats(input: DataInputStream) = FloatArray(input.readInt()) { input.readFloat() }

        private fun writeRows(out: DataOutputStream, rows: Array<FloatArray>) {
            out.writeInt(rows.size)
            out.writeInt(rows.firstOrNull()?.size ?: 0)
            for (r in rows) r.forEach { out.writeFloat(it) }
        }

        private fun readRows(input: DataInputStream): Array<FloatArray> {
            val n = input.readInt()
            val w = input.readInt()
            return Array(n) { FloatArray(w) { input.readFloat() } }
        }
    }
}
