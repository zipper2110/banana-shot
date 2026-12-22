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
 * The saved parts of a deep search ([RoughDeepSearch]), so that "Continue the run" does not read them again (as
 * [RoughResume] for the image stage). The files are in [folder]:
 * - `trig-<k>.bin`: the trigger pass of the gap k (the trigger times, the counts);
 * - `dense-<k>.bin`: the dense read of the trigger group k (the toss or none, the counts).
 * Each file starts with [key] (the run, the input and the method). A file with another key, or a file that cannot be
 * read, is not used, and it is deleted. Each file is written to a temporary file first and then moved.
 */
internal class RoughDeepStore(val folder: File, private val key: String) {
    /** The trigger pass of one gap: the trigger times (timeline s), the pictures with a person, the detector calls. */
    class Triggers(val times: DoubleArray, val pictures: Int, val detectorCalls: Int)

    /** The dense read of one group: the toss (null: none), the pictures with a person, the detector calls. */
    class Dense(val toss: Toss?, val pictures: Int, val detectorCalls: Int)

    /** A toss: the time (timeline s), the server end, the side (null: not known). */
    data class Toss(val t: Double, val near: Boolean, val side: String?)

    fun saveTriggers(k: Int, v: Triggers) = write(File(folder, "trig-$k.bin")) { out ->
        out.writeInt(v.times.size)
        v.times.forEach { out.writeDouble(it) }
        out.writeInt(v.pictures)
        out.writeInt(v.detectorCalls)
    }

    fun triggers(k: Int): Triggers? = read(File(folder, "trig-$k.bin")) { input ->
        val times = DoubleArray(input.readInt()) { input.readDouble() }
        Triggers(times, input.readInt(), input.readInt())
    }

    fun saveDense(k: Int, v: Dense) = write(File(folder, "dense-$k.bin")) { out ->
        out.writeBoolean(v.toss != null)
        v.toss?.let {
            out.writeDouble(it.t)
            out.writeBoolean(it.near)
            out.writeUTF(it.side ?: "")
        }
        out.writeInt(v.pictures)
        out.writeInt(v.detectorCalls)
    }

    fun dense(k: Int): Dense? = read(File(folder, "dense-$k.bin")) { input ->
        val toss = if (input.readBoolean()) Toss(input.readDouble(), input.readBoolean(), input.readUTF().ifEmpty { null }) else null
        Dense(toss, input.readInt(), input.readInt())
    }

    private fun write(file: File, body: (DataOutputStream) -> Unit) {
        folder.mkdirs()
        val tmp = File(folder, file.name + ".tmp")
        DataOutputStream(BufferedOutputStream(FileOutputStream(tmp))).use { out ->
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

    private fun <T> read(file: File, body: (DataInputStream) -> T): T? {
        if (!file.isFile) return null
        val value = runCatching {
            DataInputStream(BufferedInputStream(FileInputStream(file))).use { input ->
                if (input.readInt() != MAGIC || input.readInt() != VERSION || input.readUTF() != key) return@use null
                body(input).takeIf { input.readInt() == MAGIC }
            }
        }.getOrNull()
        if (value == null) file.delete()
        return value
    }

    companion object {
        private const val MAGIC = 0x42534453 // "BSDS"
        private const val VERSION = 1
    }
}
