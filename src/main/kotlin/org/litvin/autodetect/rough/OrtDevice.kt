package org.litvin.autodetect.rough

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import org.litvin.autodetect.SystemFacts
import java.io.File
import java.nio.FloatBuffer
import java.security.MessageDigest
import java.util.HexFormat

/** One open model on one device. */
interface OrtNet : AutoCloseable {
    /**
     * Runs the model on [rows] rows of [input] (the values from its position on). The outputs are in the order of
     * [OrtModel.outputs], with the values of the real rows only.
     */
    fun run(input: FloatBuffer, rows: Int): List<FloatBuffer>

    /** True while the model runs on a GPU (a GPU net that changed to the CPU after a fault: false). */
    val onGpu: Boolean get() = false
}

/**
 * What a model needs. It is the same on each device.
 * - [input], [outputs]: the names in the ONNX file. [rowShape]: the input shape of one row (no batch dimension).
 * - [batch]: the largest count of rows of one run. A GPU always gets this count. [freeDimension]: the name of the batch
 *   dimension in the ONNX file, or null when the file has a fixed one.
 * - [limit]: the self-test permits this difference of an output value from the CPU ([OrtSelector]).
 * - [threads], [spin], [interOp]: the options of the CPU session.
 * - [testInput]: the known input of the self-test ([batch] rows). [reference]: the stored right output for it.
 */
class OrtModel(
    val name: String,
    val file: File,
    val input: String,
    val rowShape: LongArray,
    val batch: Int,
    val freeDimension: String?,
    val outputs: List<String>,
    val limit: Float,
    val threads: Int,
    val spin: Boolean = true,
    val interOp: Int? = null,
    val testInput: () -> FloatBuffer,
    val reference: () -> OrtReference? = { OrtReference.stored(name) },
) {
    /** The count of values of one input row. */
    val rowSize: Int = rowShape.fold(1L) { a, b -> a * b }.toInt()

    /** The SHA-256 of the model file (0.1 to 0.3 s for each 100 MB). */
    val sha: String by lazy { sha256(file) }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return HexFormat.of().formatHex(md.digest())
    }
}

/** A device that can run the models: the CPU, or one GPU with one ONNX Runtime provider. [OrtSelector] chooses. */
interface OrtDevice {
    /** A short name for the log, the property [OrtSelector.PROPERTY] and the folders, for example "cpu", "coreml" or "webgpu". */
    val id: String

    /**
     * The hardware and the driver or OS version. A saved self-test is valid only for the same text, so the text must stay
     * the same after a restart of the computer, and it must be different for different GPUs of one computer.
     */
    fun version(): String

    /** The reason why this computer cannot use the device now, or null. */
    fun unusable(): String? = null

    /** The name of the hardware for the UI, for example "NVIDIA GeForce RTX 3060", or null when it is not known. */
    fun name(): String? = null

    /** True when the device keeps compiled models in the folder that [open] gets. */
    val usesCache: Boolean get() = false

    /** True when the device can run only one session at a time. [OrtSelector] then lets the runs and the loads wait. */
    val oneAtATime: Boolean get() = false

    /** Opens [model]. [cache]: the folder for the compiled model, or null for none. An error throws. */
    fun open(model: OrtModel, cache: File?): OrtNet
}

/** The devices of a computer. */
object OrtDevices {
    /** The devices to try, in this order. The CPU is always the last one. */
    fun candidates(
        os: String = System.getProperty("os.name").orEmpty(),
        arch: String = System.getProperty("os.arch").orEmpty(),
    ): List<OrtDevice> = when {
        RoughImage.appleSilicon(os, arch) -> listOf(CoreMlDevice(), CpuDevice)
        // one WebGPU device only: the plugin opens one adapter in each process (B-85)
        WebGpuDevice.supported(os, arch) -> listOf(WebGpuDevice(), CpuDevice)
        else -> listOf(CpuDevice)
    }
}

/** The CPU of ONNX Runtime, with the options of each model. It needs no self-test. */
object CpuDevice : OrtDevice {
    override val id = "cpu"
    override fun version() = ""
    override fun open(model: OrtModel, cache: File?): OrtNet = SessionNet(model, fixed = false) { }
}

/**
 * The GPU of a Mac (B-84), with the CoreML provider of ONNX Runtime. The settings are those of the S6 lab checks
 * (MacBook Air M1, 2026-12-22):
 * - "CPUAndGPU" and not "ALL": the speed is the same, but "ALL" takes 44 s to load DINOv2 (8 s with a cache), against
 *   27 s (0.1 s with a cache).
 * - A fixed batch size, so that CoreML gets fixed shapes.
 * - "ModelCacheDirectory": without it, each start of the app compiles the models again.
 */
class CoreMlDevice : OrtDevice {
    override val id = "coreml"
    override val usesCache = true
    // the chip too: a backup can move the app data to another Mac
    private val versionText by lazy { "macOS ${System.getProperty("os.version")}, ${SystemFacts.cpuName().orEmpty()}" }

    override fun version(): String = versionText

    override fun name(): String? = SystemFacts.cpuName()?.takeIf { it.isNotBlank() }

    override fun unusable(): String? {
        val temp = File(System.getProperty("java.io.tmpdir"))
        // without a cache, CoreML writes the compiled models to the temporary folder (0.9 GB for the 3 models) until they close
        return if (temp.usableSpace < MIN_TEMP_BYTES) "less than 2 GB of free disk space" else null
    }

    override fun open(model: OrtModel, cache: File?): OrtNet = SessionNet(model, fixed = true) { options ->
        val coreMl = mutableMapOf("ModelFormat" to "MLProgram", "MLComputeUnits" to "CPUAndGPU")
        cache?.let { coreMl["ModelCacheDirectory"] = it.absolutePath }
        options.addCoreML(coreMl)
    }

    private companion object {
        const val MIN_TEMP_BYTES = 2_000_000_000L
    }
}

/**
 * An ONNX Runtime session of [model]. [fixed] (a GPU): each run gets [OrtModel.batch] rows; the rows that are missing in
 * the last batch are zero, and their outputs go. Not fixed (the CPU): a run gets the rows as they are. [provider] adds
 * the provider of the device and its options (it comes after the common options, so it can replace them).
 */
internal class SessionNet(
    private val model: OrtModel,
    private val fixed: Boolean,
    provider: (OrtSession.SessionOptions) -> Unit,
) : OrtNet {
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(model.threads)
        model.interOp?.let { options.setInterOpNumThreads(it) }
        options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        // with a GPU, only a few nodes run on the CPU: its threads must not take the cores while they wait
        if (!model.spin || fixed) options.addConfigEntry("session.intra_op.allow_spinning", "0")
        if (fixed) model.freeDimension?.let { options.setSymbolicDimensionValue(it, model.batch.toLong()) }
        provider(options)
        env.createSession(model.file.absolutePath, options)
    }

    override fun run(input: FloatBuffer, rows: Int): List<FloatBuffer> {
        require(rows in 1..model.batch) { "$rows rows, the model ${model.name} takes 1 to ${model.batch}" }
        val n = if (fixed) model.batch else rows
        val data = if (n == rows) input else fill(input, rows, n)
        return OnnxTensor.createTensor(env, data, longArrayOf(n.toLong(), *model.rowShape)).use { tensor ->
            session.run(mapOf(model.input to tensor)).use { result ->
                model.outputs.map { name ->
                    val out = (result.get(name).get() as OnnxTensor).floatBuffer
                    out.limit(out.position() + out.remaining() / n * rows)
                }
            }
        }
    }

    private fun fill(input: FloatBuffer, rows: Int, n: Int): FloatBuffer {
        val full = FloatBuffer.allocate(n * model.rowSize)
        full.put(input.duplicate().apply { limit(position() + rows * model.rowSize) })
        return full.rewind()
    }

    override fun close() = session.close()
}
