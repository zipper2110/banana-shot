package org.litvin.autodetect.rough

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtLoggingLevel
import ai.onnxruntime.OrtSession
import com.fasterxml.jackson.databind.ObjectMapper
import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.PointerByReference
import java.io.File
import java.io.RandomAccessFile
import java.lang.management.ManagementFactory
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Lab experiment (the user, 2026-12-27; it does not go into the app): is the option "enableGraphCapture" of the WebGPU
 * plugin faster for YOLOX and HRNet, with the same results? The plan: D:\bananashot-lab\ws\mgr\graphcap\plan.md; the
 * driver: tools/auto-analysis/graph_capture/graphcap.py.
 *
 * - prep <natives> <data> <video>=<t,t,...> ...: 3 keyframes at each time; the app code ([RoughPose.detect], [RoughServe.nearFar],
 *   [RoughPose.poseBox]) makes the model inputs, a recording device saves them with the app outputs (WebGPU) and the CPU
 *   outputs of [CPU_ROWS] inputs.
 * - run <natives> <data> <yolox|hrnet> <app|fixed> <capture 0|1> <validation or "-"> <batch> <seconds> <out JSON>: one variant.
 *
 * "app": [SessionNet], as the app. "fixed": the input and the output are 2 GPU buffers that all runs use. Graph capture
 * needs this: a replay repeats the recorded GPU commands on the recorded buffers, and ONNX Runtime does not read the
 * inputs or give the outputs of that run (InferenceSession::RunImpl, v1.32.0). The Java API has no GPU buffers, so
 * [Ort] calls the C API with JNA (the entry numbers of OrtApi in onnxruntime_c_api.cc, v1.32.0).
 */
object GraphCaptureLabMain {
    private const val CPU_ROWS = 6
    private val mapper = ObjectMapper()

    @JvmStatic
    fun main(args: Array<String>) {
        System.getProperty("lab.log")?.let { OrtEnvironment.getEnvironment(OrtLoggingLevel.valueOf("ORT_LOGGING_LEVEL_$it")) }
        val natives = File(args[1])
        val data = File(args[2])
        when (args[0]) {
            "prep" -> prep(natives, data, args.drop(3))
            "run" -> run(natives, data, args[3], args[4] == "fixed", args[5] == "1", args[6].takeIf { it != "-" }, args[7].toInt(),
                args[8].toDouble(), File(args[9]))
            else -> error("prep or run")
        }
        // the plugin and the JVM end in the normal way: a fault at the end shows in the exit code
    }

    private fun model(natives: File, name: String, batch: Int): OrtModel {
        val threads = OnnxRoughRunner.poseThreads(Runtime.getRuntime().availableProcessors())
        val m = if (name == "yolox") RoughPose.detectorModel(File(natives, "models/${RoughPose.DETECTOR_FILE}"), threads)
            else RoughPose.poseModel(File(natives, "models/${RoughPose.POSE_FILE}"), threads)
        return if (batch == m.batch) m else OrtModel(m.name, m.file, m.input, m.rowShape, batch, m.freeDimension, m.outputs, m.limit,
            m.threads, m.spin, m.interOp, m.testInput, m.reference)
    }

    // ---- the inputs ----

    /** Saves the inputs and the outputs of the runs of the app code. onGpu is false, so that no input is made ahead. */
    private class Recorder(private val net: OrtNet, private val cpu: OrtNet, private val data: File, private val m: OrtModel) : OrtNet {
        var rows = 0
        private var calls = 0
        private val input = RandomAccessFile(File(data, "${m.name}_in.f32"), "rw").apply { setLength(0) }
        private val output = RandomAccessFile(File(data, "${m.name}_app.f32"), "rw").apply { setLength(0) }
        private val cpuOut = RandomAccessFile(File(data, "${m.name}_cpu.f32"), "rw").apply { setLength(0) }
        /** True: this call is saved. */
        var take: (Int) -> Boolean = { true }

        override fun run(input: FloatBuffer, rows: Int): List<FloatBuffer> {
            val out = net.run(input.duplicate(), 1)
            if (take(calls++)) {
                write(this.input, input.duplicate())
                write(output, out[0].duplicate())
                if (this.rows < CPU_ROWS) write(cpuOut, cpu.run(input.duplicate(), 1)[0])
                this.rows++
            }
            return out
        }

        private fun write(f: RandomAccessFile, b: FloatBuffer) {
            val bytes = ByteBuffer.allocate(4 * b.remaining()).order(ByteOrder.nativeOrder())
            bytes.asFloatBuffer().put(b)
            f.write(bytes.array())
        }

        override fun close() { net.close(); cpu.close(); input.close(); output.close(); cpuOut.close() }
    }

    private fun prep(natives: File, data: File, videos: List<String>) {
        val recorders = HashMap<String, Recorder>()
        val gpu = WebGpuDevice(File(natives, "onnxruntime-webgpu"), File(data, "ort"))
        gpu.unusable()?.let { error(it) }
        val device = object : OrtDevice {
            override val id = "recorder"
            override fun version() = ""
            override fun open(model: OrtModel, cache: File?): OrtNet =
                Recorder(gpu.open(model, null), CpuDevice.open(model, null), data, model).also { recorders[model.name] = it }
        }
        val threads = OnnxRoughRunner.poseThreads(Runtime.getRuntime().availableProcessors())
        // one device: OrtSelector takes the last device with no self-test
        val pose = RoughPose(File(natives, "models/${RoughPose.DETECTOR_FILE}"), File(natives, "models/${RoughPose.POSE_FILE}"), threads,
            OrtSelector(listOf(device), File(data, "ort"), forced = null))
        val det = recorders.getValue("yolox")
        // the parts of a picture run in the order full, left, right: picture k gives its part k mod 3
        det.take = { call -> call % 3 == (call / 3) % 3 }
        val ffmpeg = File(natives, "ffmpeg/bin/ffmpeg.exe").absolutePath
        val crops = ArrayList<List<Double>>()
        var pictures = 0
        val w = 1920
        val h = 1080
        for (v in videos) {
            val (path, times) = v.substringBeforeLast("=") to v.substringAfterLast("=").split(",")
            for (t in times) {
                for (bgr in frames(ffmpeg, path, t, 3, w, h)) {
                    pictures++
                    val boxes = pose.detect(bgr, w, h)
                    RoughServe.nearFar(boxes, w, h) { i, _ -> pose.poseBox(bgr, w, h, boxes[i]).also { crops.add(crop(boxes[i])) } }
                }
            }
            println("${File(path).name}: $pictures pictures, ${det.rows} detector parts, ${crops.size} poses")
        }
        check(crops.size == recorders.getValue("hrnet").rows) { "the crops and the poses do not agree" }
        pose.close()
        mapper.writeValue(File(data, "inputs.json"), mapOf("videos" to videos, "pictures" to pictures, "yolox" to det.rows, "hrnet" to crops.size, "crops" to crops))
        println("prep done: $pictures pictures, ${det.rows} detector parts, ${crops.size} poses")
    }

    /** cx, cy, sw, sh of RoughPose.cropOf (private there): the padding 1.25 and the 3:4 shape. */
    private fun crop(b: FloatArray): List<Double> {
        var sw = (b[2] - b[0]) * 1.25
        var sh = (b[3] - b[1]) * 1.25
        val aspect = 192.0 / 256
        if (sw > sh * aspect) sh = sw / aspect else sw = sh * aspect
        return listOf((b[0] + b[2]) * 0.5, (b[1] + b[3]) * 0.5, sw, sh)
    }

    /** [n] keyframes from [t] as BGR 1920 px pictures (the filters of RoughMedia.framesAt). */
    private fun frames(ffmpeg: String, video: String, t: String, n: Int, w: Int, h: Int): List<ByteArray> {
        val p = ProcessBuilder(ffmpeg, "-v", "error", "-skip_frame", "nokey", "-ss", t, "-i", video, "-an", "-vf", "format=nv12,scale=$w:$h",
            "-fps_mode", "passthrough", "-frames:v", "$n", "-f", "rawvideo", "-pix_fmt", "bgr24", "pipe:1")
            .redirectInput(ProcessBuilder.Redirect.from(File("NUL"))).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        val out = ArrayList<ByteArray>()
        p.inputStream.use { s -> while (out.size < n) { val b = s.readNBytes(w * h * 3); if (b.size < w * h * 3) break; out.add(b) } }
        check(p.waitFor() == 0 && out.size == n) { "ffmpeg gave ${out.size} of $n pictures at $t s" }
        return out
    }

    // ---- one variant ----

    private interface Net : AutoCloseable {
        /** One run of the batch from row [first] of the inputs; the output is in CPU memory. */
        fun run(first: Int): FloatBuffer
        fun stages(): Map<String, DoubleArray> = emptyMap()
    }

    private fun run(natives: File, data: File, name: String, fixed: Boolean, capture: Boolean, validation: String?, batch: Int, seconds: Double, out: File) {
        val m = model(natives, name, batch)
        val inputs = read(File(data, "${name}_in.f32"))
        val rows = inputs.remaining() / m.rowSize / batch * batch
        check(rows >= batch) { "no inputs" }
        val gpu = WebGpuDevice(File(natives, "onnxruntime-webgpu"), File(data, "ort"))
        gpu.unusable()?.let { error(it) }
        println("device ${gpu.version()}")
        val options = linkedMapOf("adapterIndex" to "0")
        if (capture) options["enableGraphCapture"] = "1"
        validation?.let { options["validationMode"] = it }
        val began = System.nanoTime()
        // -Dlab.off=<names>: optimizer steps of ONNX Runtime that this session does not use
        val off = System.getProperty("lab.off")
        val session = if (!fixed && !capture && validation == null && off == null) gpu.open(m, null) else SessionNet(m, fixed = true) { o ->
            System.getProperty("lab.log")?.let { o.setSessionLogLevel(OrtLoggingLevel.valueOf("ORT_LOGGING_LEVEL_$it")) }
            off?.let { o.addConfigEntry("optimization.disable_specified_optimizers", it) }
            val all = OrtEnvironment.getEnvironment().epDevices.filter { it.epName == "WebGpuExecutionProvider" }
            val index = WebGpuDevice.choose(all.map { WebGpuDevice.Adapter(it.device.type, it.device.metadata) })!!
            o.addExecutionProvider(listOf(all[index]), options)
        }
        fun slice(first: Int) = inputs.duplicate().position(first * m.rowSize).limit((first + batch) * m.rowSize).slice()
        val net = if (fixed) FixedNet(session as SessionNet, m, batch, ::slice) else object : Net {
            override fun run(first: Int) = session.run(slice(first), batch)[0]
            override fun close() = session.close()
        }
        val loadMs = (System.nanoTime() - began) / 1e6
        val t0 = System.nanoTime()
        net.run(0)
        val firstMs = (System.nanoTime() - t0) / 1e6
        // the warm-up: at least 20 runs and 1.5 s
        var n = 0
        while (n < 20 || System.nanoTime() - t0 < 1.5e9) net.run((n++ * batch) % rows)
        val skip = net.stages().values.firstOrNull()?.size ?: 0

        val os = ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean
        val times = ArrayList<Double>()
        val start = System.currentTimeMillis()
        val cpu0 = os.processCpuTime
        val s0 = System.nanoTime()
        var k = 0
        while (System.nanoTime() - s0 < seconds * 1e9) {
            val a = System.nanoTime()
            val o = net.run((k * batch) % rows)
            times.add((System.nanoTime() - a) / 1e6)
            check(o.get(o.position() + (k * 7919) % o.remaining()).isFinite()) { "a value is not finite" }
            k++
        }
        val cpuMs = (os.processCpuTime - cpu0) / 1e6
        val end = System.currentTimeMillis()

        // the results: each input one time, in the same session after the timed runs
        val app = read(File(data, "${name}_app.f32"))
        val cpu = read(File(data, "${name}_cpu.f32"))
        val size = app.remaining() / (inputs.remaining() / m.rowSize)
        val crops = if (name == "hrnet") mapper.readTree(File(data, "inputs.json"))["crops"].map { c -> c.map { it.asDouble() } } else emptyList()
        val diff = Diff()
        val diffCpu = Diff()
        var first = 0
        while (first < rows) {
            val o = net.run(first)
            check(o.remaining() == batch * size) { "${o.remaining()} output values" }
            for (b in 0 until batch) {
                val row = FloatArray(size).also { o.get(it) }
                diff.add(row, app, (first + b) * size, crops.getOrNull(first + b))
                if (first + b < cpu.remaining() / size) diffCpu.add(row, cpu, (first + b) * size, crops.getOrNull(first + b))
            }
            first += batch
        }
        val perRow = times.map { it / batch }.sorted()
        fun q(l: List<Double>, p: Double) = l[((l.size - 1) * p).toInt()]
        val result = linkedMapOf<String, Any?>("model" to name, "path" to (if (fixed) "fixed" else "app"), "capture" to capture, "validation" to validation, "off" to off,
            "batch" to batch, "runs" to times.size, "ms" to q(perRow, 0.5), "p10" to q(perRow, 0.1), "p90" to q(perRow, 0.9),
            "cpuMsPerPicture" to cpuMs / times.size / batch, "loadMs" to loadMs, "firstRunMs" to firstMs, "start" to start, "end" to end,
            "stagesMs" to net.stages().mapValues { (_, v) -> v.drop(skip).take(times.size).sorted().let { q(it, 0.5) } },
            "limit" to m.limit, "vsApp" to diff.map(), "vsCpu" to diffCpu.map(), "device" to gpu.version())
        net.close()
        result["ok"] = diff.max <= m.limit && diffCpu.max <= m.limit
        mapper.writeValue(out, result)
        println("RESULT " + mapper.writeValueAsString(result))
    }

    /** The largest difference of an output value, and for a pose of a keypoint in picture pixels and of its score. */
    private class Diff {
        var max = 0f
        var rows = 0
        private var px = 0.0
        private var pxSure = 0.0
        private var score = 0.0

        fun add(row: FloatArray, ref: FloatBuffer, at: Int, crop: List<Double>?) {
            rows++
            for (i in row.indices) {
                val d = abs(row[i] - ref.get(at + i))
                if (!(d <= max)) max = if (d.isNaN()) Float.POSITIVE_INFINITY else d
            }
            if (crop == null) return
            fun kp(v: (Int) -> Float) = RoughPose.heatmapKeypoints(Array(RoughPose.KEYPOINTS) { k -> Array(64) { y -> FloatArray(48) { x -> v((k * 64 + y) * 48 + x) } } },
                crop[0], crop[1], crop[2], crop[3])
            val a = kp { row[it] }
            val b = kp { ref.get(at + it) }
            for (k in 0 until RoughPose.KEYPOINTS) {
                val d = hypot((a[3 * k] - b[3 * k]).toDouble(), (a[3 * k + 1] - b[3 * k + 1]).toDouble())
                px = maxOf(px, d)
                // 0.3: the least score of a keypoint that the serve rules read
                if (b[3 * k + 2] > 0.3f) pxSure = maxOf(pxSure, d)
                score = maxOf(score, abs(a[3 * k + 2] - b[3 * k + 2]).toDouble())
            }
        }

        fun map() = mapOf("rows" to rows, "max" to "%.7f".format(Locale.ROOT, max), "keypointPx" to px, "keypointPxScore03" to pxSure, "keypointScore" to score)
    }

    private fun read(f: File): FloatBuffer {
        val b = ByteBuffer.allocateDirect(f.length().toInt()).order(ByteOrder.nativeOrder())
        f.inputStream().channel.use { while (b.hasRemaining()) if (it.read(b) < 0) break }
        return b.rewind().asFloatBuffer()
    }

    /** Runs with one input buffer and one output buffer on the GPU: copy the input, run, copy the output. */
    private class FixedNet(private val net: SessionNet, m: OrtModel, batch: Int, private val slice: (Int) -> FloatBuffer) : Net {
        private val shape = longArrayOf(batch.toLong(), *m.rowShape)
        private val outShape = if (m.name == "yolox") longArrayOf(batch.toLong(), 8400, 85) else longArrayOf(batch.toLong(), 17, 64, 48)
        private val session = SessionNet::class.java.getDeclaredField("session").apply { isAccessible = true }.get(net) as OrtSession
        private val handle = Pointer(OrtSession::class.java.getDeclaredField("nativeHandle").apply { isAccessible = true }.getLong(session))
        // the session is open: the shared allocator takes its GPU context (context 0, with the options of the session)
        private val allocator = Ort.gpuAllocator()
        private val gpuIn = Ort.tensor(allocator, shape)
        private val gpuOut = Ort.tensor(allocator, outShape)
        private val result: FloatBuffer = ByteBuffer.allocateDirect(4 * outShape.fold(1L) { a, b -> a * b }.toInt()).order(ByteOrder.nativeOrder()).asFloatBuffer()
        private val cpuOut = Ort.cpuTensor(result, outShape)
        private val upload = ArrayList<Double>()
        private val runs = ArrayList<Double>()
        private val download = ArrayList<Double>()
        private val inName = m.input
        private val outName = m.outputs[0]

        override fun run(first: Int): FloatBuffer {
            val buf = slice(first)
            val a = System.nanoTime()
            val cpuIn = Ort.cpuTensor(buf, shape)
            Ort.copy(cpuIn, gpuIn)
            val b = System.nanoTime()
            Ort.run(handle, inName, gpuIn, outName, gpuOut)
            val c = System.nanoTime()
            Ort.copy(gpuOut, cpuOut)
            // the app path also gives a copy on the heap (OnnxTensor.getFloatBuffer)
            val heap = FloatBuffer.allocate(result.capacity()).put(result.duplicate().rewind()).rewind()
            val d = System.nanoTime()
            Ort.release(cpuIn)
            upload.add((b - a) / 1e6); runs.add((c - b) / 1e6); download.add((d - c) / 1e6)
            return heap
        }

        override fun stages() = mapOf("upload" to upload.toDoubleArray(), "run" to runs.toDoubleArray(), "download" to download.toDoubleArray())

        override fun close() {
            Ort.release(cpuOut); Ort.release(gpuIn); Ort.release(gpuOut)
            net.close()
        }
    }

    /** The few functions of the C API that the Java API does not have. The numbers: the place in the struct OrtApi, v1.32.0. */
    private object Ort {
        private const val GET_ERROR_MESSAGE = 2
        private const val RUN = 9
        private const val CREATE_TENSOR = 48
        private const val CREATE_TENSOR_WITH_DATA = 49
        private const val CREATE_CPU_MEMORY_INFO = 69
        private const val RELEASE_STATUS = 93
        private const val RELEASE_VALUE = 96
        private const val EP_DEVICE_MEMORY_INFO = 374
        private const val CREATE_SHARED_ALLOCATOR = 375
        private const val GET_SHARED_ALLOCATOR = 376
        private const val COPY_TENSORS = 386
        private const val FLOAT = 1

        private val env = OrtEnvironment.getEnvironment().also { check(it.version == "1.32.0") { "the entry numbers are those of 1.32.0, not ${it.version}" } }
        private val envHandle = Pointer(OrtEnvironment::class.java.getDeclaredMethod("getNativeHandle").apply { isAccessible = true }.invoke(env) as Long)
        private val api = Pointer(Class.forName("ai.onnxruntime.OnnxRuntime").getDeclaredField("ortApiHandle").apply { isAccessible = true }.getLong(null))
        private val functions = HashMap<Int, Function>()
        private fun f(i: Int) = functions.getOrPut(i) { Function.getFunction(api.getPointer(i.toLong() * Native.POINTER_SIZE)) }

        private fun call(i: Int, vararg args: Any?) {
            val status = f(i).invokePointer(args) ?: return
            val text = f(GET_ERROR_MESSAGE).invokePointer(arrayOf(status)).getString(0)
            f(RELEASE_STATUS).invokeVoid(arrayOf(status))
            error("ONNX Runtime entry $i: $text")
        }

        private val cpuInfo: Pointer by lazy { PointerByReference().also { call(CREATE_CPU_MEMORY_INFO, 0, 0, it) }.value }

        fun gpuAllocator(): Pointer {
            val all = env.epDevices.filter { it.epName == "WebGpuExecutionProvider" }
            val device = all[WebGpuDevice.choose(all.map { WebGpuDevice.Adapter(it.device.type, it.device.metadata) })!!]
            val h = Pointer(device.javaClass.getDeclaredMethod("getNativeHandle").apply { isAccessible = true }.invoke(device) as Long)
            val info = f(EP_DEVICE_MEMORY_INFO).invokePointer(arrayOf(h, 0)) ?: error("the plugin gives no GPU memory")
            val out = PointerByReference()
            call(GET_SHARED_ALLOCATOR, envHandle, info, out)
            if (out.value == null) call(CREATE_SHARED_ALLOCATOR, envHandle, h, 0, 0, null, out)
            return out.value ?: error("no GPU allocator")
        }

        private fun longs(v: LongArray) = Memory(8L * v.size).apply { write(0, v, 0, v.size) }

        fun tensor(allocator: Pointer, shape: LongArray): Pointer =
            PointerByReference().also { call(CREATE_TENSOR, allocator, longs(shape), shape.size.toLong(), FLOAT, it) }.value

        /** A tensor on the memory of the direct buffer [b] (no copy; [b] must live as long as the tensor). */
        fun cpuTensor(b: FloatBuffer, shape: LongArray): Pointer = PointerByReference().also {
            call(CREATE_TENSOR_WITH_DATA, cpuInfo, Native.getDirectBufferPointer(b), 4L * b.remaining(), longs(shape), shape.size.toLong(), FLOAT, it)
        }.value

        private fun pointers(p: Pointer) = Memory(8).apply { setPointer(0, p) }
        private val names = HashMap<String, Memory>()
        private fun name(s: String) = names.getOrPut(s) { Memory(s.length + 1L).apply { setString(0, s) } }

        fun copy(from: Pointer, to: Pointer) = call(COPY_TENSORS, envHandle, pointers(from), pointers(to), null, 1L)

        fun run(session: Pointer, input: String, value: Pointer, output: String, result: Pointer) {
            val out = pointers(result)
            call(RUN, session, null, pointers(name(input)), pointers(value), 1L, pointers(name(output)), 1L, out)
            check(out.getPointer(0) == result) { "the output is not in the fixed buffer" }
        }

        fun release(value: Pointer) = f(RELEASE_VALUE).invokeVoid(arrayOf(value))
    }
}
