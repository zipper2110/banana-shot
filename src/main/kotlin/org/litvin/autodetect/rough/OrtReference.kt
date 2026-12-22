package org.litvin.autodetect.rough

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.abs

/**
 * The stored right output of a model for its known test input ([OrtTestInput]): a sample of the CPU output, each
 * [Part.step]-th value of each output. [modelSha]: the SHA-256 of the model file that made it; a new model file needs a
 * new reference (the test tool OrtReferenceMain writes it), and has no GPU until then.
 */
class OrtReference(val modelSha: String, val parts: List<Part>) {
    class Part(val size: Int, val step: Int, val values: FloatArray)

    /** The largest difference of [outputs] from the stored values. Infinite: another count of values, or no number. */
    fun difference(outputs: List<FloatBuffer>): Float {
        if (outputs.size != parts.size) return Float.POSITIVE_INFINITY
        var max = 0f
        for ((out, part) in outputs.zip(parts)) {
            if (out.remaining() != part.size) return Float.POSITIVE_INFINITY
            for ((i, want) in part.values.withIndex()) max = worse(max, out.get(out.position() + i * part.step), want)
        }
        return max
    }

    fun write(file: File) = DataOutputStream(file.outputStream().buffered()).use { out ->
        out.writeInt(MAGIC)
        out.writeUTF(modelSha)
        out.writeInt(parts.size)
        for (p in parts) {
            out.writeInt(p.size)
            out.writeInt(p.step)
            out.writeInt(p.values.size)
            p.values.forEach { out.writeFloat(it) }
        }
    }

    companion object {
        private const val MAGIC = 0x4F525446 // "ORTF"

        /** The most values of one output in a reference file. */
        private const val SAMPLE = 4000

        /** The reference file of the model [name] in the app, or null. */
        fun stored(name: String): OrtReference? = runCatching {
            OrtReference::class.java.getResourceAsStream("/autodetect/ort/$name.bin")?.use { read(DataInputStream(it.buffered())) }
        }.getOrNull()

        internal fun read(input: DataInputStream): OrtReference {
            require(input.readInt() == MAGIC) { "not a reference file" }
            return OrtReference(input.readUTF(), List(input.readInt()) {
                val size = input.readInt()
                val step = input.readInt()
                Part(size, step, FloatArray(input.readInt()) { input.readFloat() })
            })
        }

        /** The reference of [outputs]. The step is odd, so that it does not stay on one column of a table. */
        fun of(modelSha: String, outputs: List<FloatBuffer>): OrtReference = OrtReference(modelSha, outputs.map { out ->
            val size = out.remaining()
            val step = (size / SAMPLE) or 1
            Part(size, step, FloatArray((size + step - 1) / step) { out.get(out.position() + it * step) })
        })

        /** The largest difference of all values of [a] and [b]. Infinite: another count of values, or no number. */
        fun difference(a: List<FloatBuffer>, b: List<FloatBuffer>): Float {
            if (a.size != b.size || a.indices.any { a[it].remaining() != b[it].remaining() }) return Float.POSITIVE_INFINITY
            var max = 0f
            for ((x, y) in a.zip(b)) for (i in 0 until x.remaining()) max = worse(max, x.get(x.position() + i), y.get(y.position() + i))
            return max
        }

        private fun worse(max: Float, a: Float, b: Float): Float {
            val d = abs(a - b)
            return if (d.isNaN()) Float.POSITIVE_INFINITY else maxOf(max, d)
        }
    }
}
