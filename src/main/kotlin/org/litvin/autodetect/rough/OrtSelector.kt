package org.litvin.autodetect.rough

import ai.onnxruntime.OrtEnvironment
import io.github.oshai.kotlinlogging.KotlinLogging
import org.litvin.AppInfo
import org.litvin.ApplicationLayout
import org.litvin.autodetect.DetectJson
import java.io.File
import java.io.FileOutputStream
import java.nio.FloatBuffer
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.concurrent.withLock

/**
 * Chooses the device of each ONNX model (B-84): the first GPU of [devices] that passes the self-test, else the CPU (the
 * last one of [devices]). With the CPU alone, nothing is tested or saved, and the model runs as before.
 *
 * - The self-test runs the known input of the model ([OrtModel.testInput]) on the CPU and on the GPU. All output values
 *   must agree with the CPU of this computer, and with the stored right output ([OrtReference]), inside [OrtModel.limit].
 *   A GPU can give a wrong output with no error (Intel UHD on Windows: the constant 0.5). The GPU must also need at
 *   most [SPEED] of the CPU time.
 * - The result is saved in [folder] for the device ([OrtDevice.version]), the model file, the app and ONNX Runtime
 *   ([key]). The test runs again only when one of them changes. The id of the device is not in the key: the number of a
 *   GPU can change at a restart of the computer.
 * - A mark file is there while a GPU loads or runs a model. A normal end, a stop, an error, and a normal end of the app
 *   remove it. A mark that is still there at the next start tells that the app stopped inside the driver: then this
 *   model stays on the CPU until the key changes. So "Continue the run" does not stop the app a second time.
 * - An error or a bad output during a run (no number, or all values equal) changes this model to the CPU: the same
 *   input runs again there, and the run continues. The GPU gets this model again only after a new start of the app.
 * - The compiled models are in [folder] too ([cacheFolder]), about 0.8 GB for the 3 models of the detection.
 *
 * [forced] (the property [PROPERTY]): "cpu" = no GPU; the id of a GPU = only this GPU or the CPU.
 */
class OrtSelector(
    private val devices: List<OrtDevice>,
    private val folder: File,
    private val forced: String? = System.getProperty(PROPERTY)?.trim()?.lowercase()?.takeIf { it.isNotEmpty() },
    private val appVersion: String = AppInfo.version,
    private val ortVersion: () -> String = { OrtEnvironment.getEnvironment().version },
    private val freeBytes: (File) -> Long = { it.usableSpace },
    private val loadLimitMs: Long = LOAD_LIMIT_MS,
    private val nanos: () -> Long = System::nanoTime,
) {
    /** The device and model pairs, and the devices, with a fault in this process: they stay on the CPU. */
    private val broken = ConcurrentHashMap<String, String>()
    private val locks = ConcurrentHashMap<String, ReentrantLock>()

    /** An open GPU model, or the [reason] why there is none. */
    private class Choice(val net: OrtNet?, val reason: String)

    /**
     * Opens [model] on the best device. The first load on a GPU can take about 30 s (the compile and the self-test);
     * [cancel] = true ends the wait (InterruptedException), and the load ends in the background.
     */
    fun open(model: OrtModel, cancel: () -> Boolean = { false }): OrtNet {
        val cpu = devices.last()
        val reasons = devices.dropLast(1).map { gpu ->
            val choice = if (forced != null && forced != gpu.id) Choice(null, "the property $PROPERTY is \"$forced\"") else tryGpu(gpu, model, cpu, cancel)
            if (choice.net != null) {
                logger.info { "ONNX model ${model.name}: ${gpu.id} (${choice.reason})" }
                return choice.net
            }
            "${gpu.id}: ${choice.reason}"
        }
        logger.info { "ONNX model ${model.name}: ${cpu.id} (${reasons.joinToString("; ").ifEmpty { "the app has no GPU device for this operating system" }})" }
        return cpu.open(model, null)
    }

    private fun tryGpu(gpu: OrtDevice, model: OrtModel, cpu: OrtDevice, cancel: () -> Boolean): Choice {
        val pair = "${gpu.version()}|${model.name}"
        (broken[gpu.id] ?: broken[pair])?.let { return Choice(null, it) }
        // a fault of the choice (no access to the folder, for example) must never stop a run
        return try {
            gpu.unusable()?.let { return Choice(null, it) }
            val key = key(gpu, model)
            val mark = Mark(File(folder, "running/${model.name}-${Integer.toHexString(gpu.version().hashCode())}"), key)
            if (mark.left()) {
                save(pair, key, false, "the app stopped while this GPU loaded or ran the model")
                mark.clear()
            }
            val saved = saved(pair, key)
            if (saved != null && !saved.first) return Choice(null, "saved self-test: ${saved.second}")
            load(gpu, model, cpu, cancel, pair, key, mark, tested = saved?.second)
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            logger.warn(e) { "ONNX model ${model.name}: no choice of ${gpu.id}" }
            broken[pair] = "error: ${e.message}"
            Choice(null, "error: ${e.message}")
        }
    }

    /** The device, the model file, the app and ONNX Runtime: a saved self-test is valid for these only. */
    private fun key(gpu: OrtDevice, model: OrtModel): String =
        listOf(gpu.version(), model.name, model.sha, appVersion, ortVersion()).joinToString("|")

    /**
     * Loads the model on its own thread, with the self-test when [tested] is null. So a stop does not wait for the
     * driver, and a driver that never answers does not hold the run: after [loadLimitMs] the CPU is used.
     * Two loads of the same model wait for each other (a stop and "Continue the run"): they use the same cache folder.
     */
    private fun load(
        gpu: OrtDevice, model: OrtModel, cpu: OrtDevice, cancel: () -> Boolean, pair: String, key: String, mark: Mark, tested: String?,
    ): Choice {
        val done = CompletableFuture<Choice>()
        // true: nobody waits for the result any more (the lock is [done])
        var left = false
        var late = false
        thread(name = "ort-${gpu.id}-${model.name}", isDaemon = true) { locks.computeIfAbsent(pair) { ReentrantLock() }.withLock {
            val choice = try {
                if (tested == null) test(gpu, model, cpu, mark) { ok, why -> synchronized(done) { if (!late) save(pair, key, ok, why) } }
                else Choice(safe(gpu, model, cpu, openGpu(gpu, model, mark), mark, pair), "saved self-test: $tested")
            } catch (e: Throwable) {
                mark.clear()
                logger.warn(e) { "ONNX model ${model.name}: ${gpu.id} does not load" }
                broken[pair] = "error: ${e.message}"
                if (tested == null) synchronized(done) { if (!late) save(pair, key, false, "error: ${e.message}") }
                Choice(null, "error: ${e.message}")
            }
            synchronized(done) { if (left) choice.net?.close() else done.complete(choice) }
        } }
        val end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(loadLimitMs)
        try {
            while (true) {
                if (cancel()) throw InterruptedException("stopped")
                try {
                    return done.get(POLL_MS, TimeUnit.MILLISECONDS)
                } catch (_: TimeoutException) {
                    if (System.nanoTime() < end) continue
                }
                synchronized(done) {
                    if (done.isDone) return done.get()
                    left = true
                    late = true
                    val why = "no answer in ${loadLimitMs / 1000} s"
                    save(pair, key, false, why)
                    // the driver can still hold the lock of this device, so no model uses it in this process
                    broken[gpu.id] = why
                    mark.clear()
                    return Choice(null, why)
                }
            }
        } catch (e: InterruptedException) {
            synchronized(done) {
                left = true
                if (done.isDone) done.get().net?.close()
            }
            throw e
        }
    }

    private fun test(gpu: OrtDevice, model: OrtModel, cpu: OrtDevice, mark: Mark, save: (Boolean, String) -> Unit): Choice {
        val reference = model.reference() ?: return Choice(null, "no stored output for the self-test")
        if (reference.modelSha != model.sha) return Choice(null, "the stored output of the self-test is for another model file")
        val input = model.testInput()
        val (want, cpuMs) = cpu.open(model, null).use { timed(it, input, model.batch, CPU_RUNS) }
        val net = openGpu(gpu, model, mark)
        var keep = false
        try {
            val (got, gpuMs) = locked(gpu) { timed(net, input, model.batch, GPU_RUNS) }
            val difference = maxOf(OrtReference.difference(got, want), reference.difference(got))
            val numbers = "difference $difference, limit ${model.limit}; %.0f ms, CPU %.0f ms".format(java.util.Locale.ROOT, gpuMs, cpuMs)
            val fault = bad(got) ?: when {
                difference > model.limit -> "wrong output"
                gpuMs > SPEED * cpuMs -> "too slow"
                else -> null
            }
            save(fault == null, listOfNotNull(fault, numbers).joinToString(": "))
            if (fault != null) return Choice(null, "$fault: $numbers")
            keep = true
            return Choice(safe(gpu, model, cpu, net, mark, "${gpu.version()}|${model.name}"), "self-test: $numbers")
        } finally {
            if (!keep) {
                runCatching { net.close() }
                mark.clear()
            }
        }
    }

    /** The outputs of the last of [runs] runs and the shortest time in ms, after one run that does not count. */
    private fun timed(net: OrtNet, input: FloatBuffer, rows: Int, runs: Int): Pair<List<FloatBuffer>, Double> {
        var out = net.run(input.duplicate(), rows)
        var best = Double.MAX_VALUE
        repeat(runs) {
            val t = nanos()
            out = net.run(input.duplicate(), rows)
            best = minOf(best, (nanos() - t) / 1e6)
        }
        return out to best
    }

    /** Opens [model] on [gpu]. An error with a cache can come from the cache: it is made again one time. */
    private fun openGpu(gpu: OrtDevice, model: OrtModel, mark: Mark): OrtNet {
        mark.set()
        val cache = cacheFolder(gpu, model) ?: return locked(gpu) { gpu.open(model, null) }
        fun open() = locked(gpu) { gpu.open(model, File(cache, "model").apply { mkdirs() }) }.also { File(cache, READY).writeText("") }
        return try {
            open()
        } catch (e: Exception) {
            logger.warn(e) { "ONNX model ${model.name}: the compiled model does not load, make it again" }
            cache.deleteRecursively()
            open()
        }
    }

    /**
     * The folder of the compiled model of [gpu], or null for none: `<device>/<versions>/<model>-<SHA>`. The folders of
     * other versions and of other files of this model go. A folder with no [READY] file is not complete (the app
     * stopped): it goes too. With less than [MIN_CACHE_FREE] free, there is no new cache.
     */
    internal fun cacheFolder(gpu: OrtDevice, model: OrtModel): File? {
        if (!gpu.usesCache) return null
        val device = File(folder, gpu.id)
        val versions = File(device, "${gpu.version()} ort ${ortVersion()}".replace(Regex("[^A-Za-z0-9.]+"), "-"))
        val cache = File(versions, "${model.name}-${model.sha.take(16)}")
        device.listFiles { f -> f.isDirectory && f != versions }?.forEach { it.deleteRecursively() }
        versions.listFiles { f -> f.isDirectory && f != cache && f.name.startsWith("${model.name}-") }?.forEach { it.deleteRecursively() }
        if (File(cache, READY).isFile) return cache
        cache.deleteRecursively()
        folder.mkdirs()
        if (freeBytes(folder) < MIN_CACHE_FREE) {
            logger.info { "ONNX model ${model.name}: no folder for the compiled model (less than ${MIN_CACHE_FREE / 1_000_000_000} GB free)" }
            return null
        }
        return cache.takeIf { it.mkdirs() }
    }

    private fun <T> locked(gpu: OrtDevice, body: () -> T): T =
        if (gpu.oneAtATime) locks.computeIfAbsent(gpu.id) { ReentrantLock() }.withLock(body) else body()

    private fun safe(gpu: OrtDevice, model: OrtModel, cpu: OrtDevice, net: OrtNet, mark: Mark, pair: String): OrtNet = SafeNet(gpu, model, cpu, net, mark, pair)

    /** A model on a GPU that changes to the CPU after a fault (see the class comment). */
    private inner class SafeNet(
        private val gpu: OrtDevice, private val model: OrtModel, private val cpu: OrtDevice, private var net: OrtNet, private val mark: Mark,
        private val pair: String,
    ) : OrtNet {
        private var onGpu = true

        override fun run(input: FloatBuffer, rows: Int): List<FloatBuffer> {
            if (onGpu) {
                val fault = try {
                    val out = locked(gpu) { net.run(input.duplicate(), rows) }
                    bad(out) ?: return out
                } catch (e: Exception) {
                    "error: ${e.message}"
                }
                logger.warn { "ONNX model ${model.name}: ${gpu.id} failed during the run ($fault). The run continues on the ${cpu.id}." }
                broken[pair] = "failed earlier: $fault"
                onGpu = false
                closeGpu()
                net = cpu.open(model, null)
            }
            return net.run(input, rows)
        }

        override fun close() {
            if (onGpu) closeGpu() else net.close()
        }

        private fun closeGpu() {
            runCatching { locked(gpu) { net.close() } }
            mark.clear()
        }
    }

    // ---- the saved self-tests: device|model -> key, app, ok, reason ----

    private val testsFile get() = File(folder, "self-tests.json")

    private fun tests(): MutableMap<String, Any?> = runCatching {
        @Suppress("UNCHECKED_CAST")
        DetectJson.mapper.readValue(testsFile, MutableMap::class.java) as MutableMap<String, Any?>
    }.getOrDefault(linkedMapOf())

    private fun saved(pair: String, key: String): Pair<Boolean, String>? = synchronized(FILES) {
        val t = tests()[pair] as? Map<*, *> ?: return null
        if (t["key"] != key) return null
        (t["ok"] as? Boolean ?: return null) to t["reason"].toString()
    }

    private fun save(pair: String, key: String, ok: Boolean, reason: String) = synchronized(FILES) {
        runCatching {
            folder.mkdirs()
            val all = tests()
            // the tests of other app versions are not valid any more
            all.values.removeIf { (it as? Map<*, *>)?.get("app") != appVersion }
            all[pair] = linkedMapOf("key" to key, "app" to appVersion, "ok" to ok, "reason" to reason)
            DetectJson.mapper.writerWithDefaultPrettyPrinter().writeValue(testsFile, all)
        }.onFailure { logger.warn(it) { "The self-test is not saved" } }
        Unit
    }

    /** The mark that a GPU loads or runs a model (see the class comment). [file] has the [key]. */
    private class Mark(private val file: File, private val key: String) {
        private var held = false

        /** True when an earlier process ended with this mark. A mark with another key counts for nothing. */
        fun left(): Boolean = file.isFile && !own.containsKey(file) && runCatching { file.readText() }.getOrNull() == key

        /** Writes the mark to the disk. When that is not possible, an exception stops the use of the GPU. */
        fun set() = synchronized(own) {
            check(!closing) { "the app closes" }
            hook
            if (!held) own.merge(file, 1, Int::plus)
            held = true
            file.parentFile.mkdirs()
            FileOutputStream(file).use { it.write(key.toByteArray()); it.fd.sync() }
        }

        /** Removes the mark. The file stays while another open model of this process has the same mark. */
        fun clear() = synchronized(own) {
            if (held) own.computeIfPresent(file) { _, n -> (n - 1).takeIf { it > 0 } }
            held = false
            if (!own.containsKey(file)) file.delete()
        }

        companion object {
            /** The marks of this process, with the count of the open models of each. */
            private val own = ConcurrentHashMap<File, Int>()

            @Volatile
            private var closing = false

            /** A normal end of the app removes the marks of this process. A crash in a driver does not come here. */
            private val hook by lazy {
                Runtime.getRuntime().addShutdownHook(Thread({ closing = true; own.keys.forEach { it.delete() } }, "ort-marks"))
            }
        }
    }

    companion object {
        private val logger = KotlinLogging.logger {}

        /** The system property for tests and support: "cpu", or the id of the one GPU to use. */
        const val PROPERTY = "bananashot.ortDevice"

        /** A GPU must need at most this part of the CPU time. */
        const val SPEED = 0.8

        /** The free disk space that a new cache needs (the cache itself needs about 0.8 GB). */
        const val MIN_CACHE_FREE = 5_000_000_000L

        /** The longest load with the self-test. The first load of DINOv2 took 27 s on an M1. */
        const val LOAD_LIMIT_MS = 180_000L
        private const val POLL_MS = 100L
        private const val CPU_RUNS = 2
        private const val GPU_RUNS = 3
        private const val READY = "ready"
        private val FILES = Any()

        /** The fault of an output that no model gives: a value that is not a number, or all values equal. Else null. */
        internal fun bad(outputs: List<FloatBuffer>): String? {
            for (out in outputs) {
                val first = out.get(out.position())
                var equal = true
                for (i in out.position() until out.limit()) {
                    val v = out.get(i)
                    if (!v.isFinite()) return "an output value is not a number"
                    if (v != first) equal = false
                }
                if (equal && out.remaining() > 1) return "all output values are $first"
            }
            return null
        }

        private val app by lazy { OrtSelector(OrtDevices.candidates(), File(ApplicationLayout.current().appDataDirectory, "ort")) }

        /** The selector of the app: the devices of this computer, with the folder "ort" in the app data folder. */
        fun app(): OrtSelector = app
    }
}
