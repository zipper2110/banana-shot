package org.litvin.autodetect.rough

import java.io.DataInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Reads little-endian float32 .npy files of the lab (1-D and 2-D, C order) for the A191 reference tests. */
internal object Npy {
    fun read2(file: File): Array<FloatArray> {
        val (shape, data) = read(file)
        require(shape.size == 2) { "$file is not 2-D" }
        return Array(shape[0]) { r -> data.copyOfRange(r * shape[1], (r + 1) * shape[1]) }
    }

    fun read1(file: File): FloatArray {
        val (shape, data) = read(file)
        require(shape.size == 1) { "$file is not 1-D" }
        return data
    }

    private fun read(file: File): Pair<List<Int>, FloatArray> {
        DataInputStream(file.inputStream().buffered()).use { input ->
            val magic = ByteArray(8).also { input.readFully(it) }
            val headerLen = if (magic[6].toInt() == 1) {
                input.readUnsignedByte() or (input.readUnsignedByte() shl 8)
            } else {
                ByteBuffer.wrap(ByteArray(4).also { input.readFully(it) }).order(ByteOrder.LITTLE_ENDIAN).int
            }
            val header = String(ByteArray(headerLen).also { input.readFully(it) })
            require("'<f4'" in header && "'fortran_order': False" in header) { "not a float32 C array: $header" }
            val shape = Regex("""\(([^)]*)\)""").find(header.substringAfter("shape"))!!.groupValues[1]
                .split(",").map { it.trim() }.filter { it.isNotEmpty() }.map { it.toInt() }
            val count = shape.fold(1) { a, b -> a * b }
            val bytes = ByteArray(count * 4).also { input.readFully(it) }
            val out = FloatArray(count)
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(out)
            return shape to out
        }
    }
}
