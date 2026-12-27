package org.litvin.autodetect.rough

import ai.onnxruntime.OrtEnvironment
import com.fasterxml.jackson.core.JsonProcessingException
import com.fasterxml.jackson.databind.SerializationFeature
import io.github.oshai.kotlinlogging.KotlinLogging
import org.litvin.AppInfo
import org.litvin.ApplicationLayout
import org.litvin.JsonFileIO
import org.litvin.autodetect.DetectJson
import java.io.File
import java.io.FileOutputStream
import java.nio.FloatBuffer
import java.nio.file.NoSuchFileException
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
 *   most [SPEED] of the CPU time. The GPU time: the shortest run, measured until the runs get no faster
 *   ([timed]).
 * - The result is saved in [folder] for the device ([OrtDevice.version]), the model file, the app and ONNX Runtime
 *   ([key]). The test runs again only when one of them changes. The id of the device is not in the key: the number of a
 *   GPU can change at a restart of the computer.
 * - "Too slow" is not final at once: other work on the GPU or a slow start of the GPU can make one test slow (an RTX
 *   3060: hrnet 48 ms against 20 to 30 ms in 30 tests). The model then stays on the CPU in this process, and the next
 *   start of the app
 *   tests again; after [SLOW_FINAL] "too slow" results in a row it is final until the key changes. A wrong output and an
 *   error are final at once.
 * - A mark file is there while a GPU loads or runs a model. A normal end, a stop, an error, and a normal end of the app
 *   remove it. A mark of a process that ended tells that the app stopped during GPU work. The cause can be a crash of
 *   the driver, but also the Task Manager or a loss of power. So the GPU gets one more try. After [STOPS_FINAL] stops in
 *   a row, the models with a mark stay on the CPU until the key changes ([countStop]). One count is for all models of a
 *   GPU, so a driver that stops the app costs one more stop at most.
 * - Only a complete run with GPU work clears the count ([runEnded]). One closed model is not sufficient: a driver that
 *   always stops the app in the last stage of a run would get a new try in each run.
 * - An error or a bad output during a run (no number, or all values equal) changes this model to the CPU: the same
 *   input runs again there, and the run continues. The GPU gets this model again only after a new start of the app.
 * - The compiled models are in [folder] too ([cacheFolder]), about 0.8 GB for the 3 models of the detection.
 *
 * [forced] (the property [PROPERTY]): "cpu" = no GPU; the id of a GPU = only this GPU or the CPU. Without the property,
 * [gpuAllowed] (the setting of the app, [allowGpu]) = false gives the CPU. Both are read at each [open], so a changed
 * setting works at the next run; the models of a run that is open stay on their device.
 * [preview] tells the UI the GPU that a run will try, from the saved self-tests (it does not run a self-test).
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
    private val gpuAllowed: () -> Boolean = { allowGpu() },
) {
    /** The device and model pairs, and the devices, with a fault in this process: they stay on the CPU. */
    private val broken = ConcurrentHashMap<String, String>()
    private val locks = ConcurrentHashMap<String, ReentrantLock>()

    /** The device and model pairs with a "too slow" self-test in this process: no second test before a new start. */
    private val slowHere: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** The GPUs ([OrtDevice.version]) that ran a model to a normal close since the last [runEnded]. */
    private val worked: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** The marks that this process counted ([countStop]): a mark that cannot be deleted does not count a second time. */
    private val counted: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** An open GPU model, or the [reason] why there is none. */
    private class Choice(val net: OrtNet?, val reason: String)

    /**
     * Opens [model] on the best device. The first load on a GPU can take about 30 s (the compile and the self-test);
     * [cancel] = true ends the wait (InterruptedException), and the load ends in the background.
     */
    fun open(model: OrtModel, cancel: () -> Boolean = { false }): OrtNet {
        val cpu = devices.last()
        val off = off()
        val reasons = devices.dropLast(1).map { gpu ->
            val choice = off(gpu, off)?.let { Choice(null, it.second) } ?: tryGpu(gpu, model, cpu, cancel)
            if (choice.net != null) {
                logger.info { "ONNX model ${model.name}: ${gpu.id} (${choice.reason})" }
                return choice.net
            }
            "${gpu.id}: ${choice.reason}"
        }
        logger.info { "ONNX model ${model.name}: ${cpu.id} (${reasons.joinToString("; ").ifEmpty { "the app has no GPU device for this operating system" }})" }
        return cpu.open(model, null)
    }

    /**
     * A complete run ended. The GPUs that worked in it with no stop of the app get the count of stops 0 ([countStop]).
     * It never throws.
     */
    fun runEnded() {
        for (version in worked.toList()) {
            worked.remove(version)
            runCatching {
                synchronized(FILES) {
                    if (stops(version) > 0) {
                        saveStops(version, 0)
                        logger.info { "A complete run with GPU work ended: the count of stops during GPU work is 0 again ($version)" }
                    }
                }
            }.onFailure { logger.warn(it) { "The count of stops during GPU work is not cleared" } }
        }
    }

    /** The property, else the setting: the forced id ("cpu" or the id of a GPU) and the reason, or null. */
    private fun off(): Pair<String, Off>? = when {
        forced != null -> forced to Off.PROPERTY
        // a fault of the setting must never stop a run: then the GPU is allowed, as by default
        !runCatching { gpuAllowed() }.getOrDefault(true) -> CpuDevice.id to Off.SETTING
        else -> null
    }

    /** The reason why [off] does not let [gpu] run, or null. */
    private fun off(gpu: OrtDevice, off: Pair<String, Off>?): Pair<Off, String>? = when {
        off == null || off.first == gpu.id -> null
        off.second == Off.PROPERTY -> Off.PROPERTY to "the property $PROPERTY is \"$forced\""
        else -> Off.SETTING to "the GPU is off in the settings of the app"
    }

    /** Why the UI shows no GPU ([Preview.off]). */
    enum class Off {
        /** The property [PROPERTY] (a test or a support case). */
        PROPERTY,
        /** The setting of the app ([allowGpu]). */
        SETTING,
        /** The app has no GPU device for this operating system. */
        NO_GPU_DEVICE,
        /** No plugin, no adapter, or an error ([Preview.reason]). */
        UNUSABLE,
        /** The saved self-test, or too many stops of the app during GPU work, chose the CPU for each model. */
        SELF_TEST,
    }

    /**
     * What the UI shows before a run: [name] is the GPU that a run will try ("NVIDIA GeForce RTX 3060"), or null with
     * [off]. [tested]: a saved self-test chose this GPU for at least one model; false: no saved self-test yet, so the
     * first run tests the GPU and can still use the CPU. [reason]: a text for the log.
     */
    class Preview(val name: String?, val tested: Boolean, val off: Off?, val reason: String, val speeds: Map<String, Speed> = emptyMap())

    /**
     * The self-test times of one model: [gpuMs] on the GPU and [cpuMs] on the CPU of this computer (the shortest of the
     * test runs). [ratio] is gpuMs / cpuMs, limited to more than 0 and at most 1; a bad number gives 1 (the CPU time).
     */
    class Speed(val gpuMs: Double, val cpuMs: Double) {
        val valid: Boolean get() = gpuMs.isFinite() && cpuMs.isFinite() && gpuMs > 0 && cpuMs > 0
        val ratio: Double get() = if (valid) minOf(1.0, gpuMs / cpuMs) else 1.0

        companion object {
            /** A model that the next run puts on the CPU (ratio 1): the saved self-test chose the CPU. */
            val CPU = Speed(1.0, 1.0)
        }
    }

    @Volatile
    private var last: Preview? = null

    /**
     * The times of the models for the time estimate of the next run ([Preview.speeds] of the last [preview]). It never
     * waits: no preview yet, the setting or the property of the CPU, or a fault gives an empty map (the CPU estimate).
     * Call [preview] again after a change of the setting.
     * - A model that the saved self-test put on the GPU: its self-test times.
     * - A model that the next run puts on the CPU (a saved "too slow", also one that the next run tests again; a wrong
     *   output; the last permitted stop during GPU work): [Speed.CPU].
     * - A model with no valid self-test: the times of the saved self-test of an earlier app version or model file on the
     *   same GPU and driver, when there is one ([Speed.CPU] when that test chose the CPU).
     * - Else no entry: the GPU tests the model in the next run ([gpuNext]; the estimate uses a careful ratio,
     *   [DeviceSpeed.of]).
     */
    fun speeds(): Map<String, Speed> = try {
        if (gpuNext()) last?.speeds ?: emptyMap() else emptyMap()
    } catch (e: Exception) {
        emptyMap()
    }

    /** True when the next run uses or tests a GPU (the last [preview] names one, and no setting turns it off). */
    fun gpuNext(): Boolean = try {
        val off = off()
        devices.dropLast(1).any { off(it, off) == null } && last?.name != null
    } catch (e: Exception) {
        false
    }

    /**
     * The GPU that the next run of [models] will try (see [Preview]). It reads the saved self-tests and does not run one.
     * Not on the UI thread: the first call can start the GPU device (the WebGPU plugin: about 1 s) and reads the model
     * files for their SHA-256 (about 0.5 s). Use [previewLater] from the UI.
     */
    fun preview(models: List<OrtModel>): Preview = previewNow(models).also { last = it }

    private fun previewNow(models: List<OrtModel>): Preview {
        val gpus = devices.dropLast(1)
        if (gpus.isEmpty()) return Preview(null, false, Off.NO_GPU_DEVICE, "the app has no GPU device for this operating system")
        val off = off()
        var last: Preview? = null
        for (gpu in gpus) {
            val p = off(gpu, off)?.let { Preview(null, false, it.first, it.second) } ?: try {
                previewOf(gpu, models)
            } catch (e: Exception) {
                Preview(null, false, Off.UNUSABLE, "error: ${e.message}")
            } catch (e: LinkageError) {
                // ONNX Runtime does not load: the run tells it with its own error text (OrtLoad)
                Preview(null, false, Off.UNUSABLE, "error: ${e.message}")
            }
            if (p.name != null) return p
            last = p
        }
        return last!!
    }

    /** [preview] on its own thread: the UI gets the result later and never waits. */
    fun previewLater(models: List<OrtModel>): CompletableFuture<Preview> {
        val result = CompletableFuture<Preview>()
        thread(name = "ort-preview", isDaemon = true) {
            try {
                result.complete(preview(models))
            } catch (e: Throwable) {
                result.completeExceptionally(e)
            }
        }
        return result
    }

    private fun previewOf(gpu: OrtDevice, models: List<OrtModel>): Preview {
        broken[gpu.id]?.let { return Preview(null, false, Off.UNUSABLE, it) }
        gpu.unusable()?.let { return Preview(null, false, Off.UNUSABLE, it) }
        val name = gpu.name() ?: gpu.id
        // the marks that the next run counts as the last permitted stop ([countStop]): these models go to the CPU
        val stopped = leftMarks(gpu.version()).map { it.key }.takeIf { stops(gpu.version()) + 1 >= STOPS_FINAL }.orEmpty()
        // for each model: true = the saved self-test chose the GPU, false = the CPU, null = not tested yet
        val speeds = LinkedHashMap<String, Speed>()
        val states = models.map { model ->
            val pair = "${gpu.version()}|${model.name}"
            when {
                broken[pair] != null -> false
                !model.file.isFile -> null
                else -> {
                    val key = key(gpu, model)
                    if (key in stopped) false
                    // a "too slow" that the next run tests again counts as not tested yet
                    else saved(pair, key)?.let { s -> if (again(pair, s)) null else s.ok }
                        ?.also { ok -> if (ok) savedSpeed(pair, key)?.let { speeds[model.name] = it } }
                }
            }.also { state -> if (model.name !in speeds) estimate(pair, state)?.let { speeds[model.name] = it } }
        }
        return when {
            states.any { it == true } -> Preview(name, true, null, "saved self-test: ${gpu.id} for at least one model", speeds)
            states.isNotEmpty() && states.all { it == false } ->
                Preview(null, false, Off.SELF_TEST, "saved self-test: the CPU for each model")
            else -> Preview(name, false, null, "not tested yet", speeds)
        }
    }

    /**
     * The times for the estimate of a model with no valid saved times ([speeds]): [Speed.CPU] when the next run puts it
     * on the CPU; the times of the last saved self-test of [pair] (this key, or an earlier app version or model file),
     * [Speed.CPU] when that test chose the CPU; else null (not tested on this GPU and driver).
     */
    private fun estimate(pair: String, state: Boolean?): Speed? = when (state) {
        false -> Speed.CPU
        true -> null
        else -> synchronized(FILES) {
            val t = tests()[pair] as? Map<*, *> ?: return null
            if (t["ok"] != true) return Speed.CPU
            val gpu = (t["gpuMs"] as? Number)?.toDouble() ?: return null
            val cpu = (t["cpuMs"] as? Number)?.toDouble() ?: return null
            Speed(gpu, cpu).takeIf { it.valid }
        }
    }

    private fun mark(gpu: OrtDevice, model: OrtModel, key: String) =
        Mark(File(marksFolder, "${model.name}${markEnd(gpu.version())}"), key)

    private val marksFolder get() = File(folder, "running")

    private fun markEnd(version: String) = "-${Integer.toHexString(version.hashCode())}"

    /** The marks of ended processes for the GPU [version], with this app and this ONNX Runtime, that are not [counted]. */
    private fun leftMarks(version: String): List<Mark.Left> = Mark.left(marksFolder, markEnd(version))
        .filter { it.id !in counted && it.key.startsWith("$version|") && it.key.endsWith("|$appVersion|${ortVersion()}") }

    /**
     * Counts a stop of the app during GPU work: the marks of an ended process, for all models of [gpu] together (one stop
     * can leave two marks: the detector and the pose model). The last permitted stop saves "the CPU" for the models with
     * a mark. The marks go, so each stop counts one time.
     *
     * The count is on the disk before the marks go. So a second stop between the two steps can only count a stop two
     * times, and never lose it. When the count cannot be saved, an exception stops the use of the GPU, and the marks stay
     * for the next start.
     */
    private fun countStop(gpu: OrtDevice): Unit = synchronized(FILES) {
        val version = gpu.version()
        val before = stops(version)
        val left = leftMarks(version)
        if (left.isEmpty()) {
            // the stop of an earlier build ([stoppedOnce]): the next self-test replaces its entry, so the count is saved now
            if (before > 0 && readTests()["stops|$version"] == null) check(saveStops(version, before)) { NOT_SAVED }
            return
        }
        val stops = before + 1
        val names = left.map { it.key.removePrefix("$version|").substringBefore('|') }
        // one write for the count and the models
        val saved = change { all ->
            putStops(all, version, stops)
            if (stops >= STOPS_FINAL) left.zip(names) { mark, name -> put(all, "$version|$name", mark.key, false, STOPPED, stops = stops) }
        }
        check(saved) { NOT_SAVED }
        left.forEach { counted += it.id }
        left.forEach { Mark.remove(it) }
        logger.warn {
            "The app stopped while ${gpu.id} loaded or ran ${names.joinToString(", ")} (stop $stops in a row): " +
                if (stops >= STOPS_FINAL) "these models stay on the CPU" else "the GPU gets one more try"
        }
    }

    private fun tryGpu(gpu: OrtDevice, model: OrtModel, cpu: OrtDevice, cancel: () -> Boolean): Choice {
        val pair = "${gpu.version()}|${model.name}"
        (broken[gpu.id] ?: broken[pair])?.let { return Choice(null, it) }
        // a fault of the choice (no access to the folder, for example) must never stop a run
        return try {
            gpu.unusable()?.let { return Choice(null, it) }
            countStop(gpu)
            val key = key(gpu, model)
            val mark = mark(gpu, model, key)
            val saved = saved(pair, key)
            val again = saved != null && again(pair, saved)
            if (saved != null && !saved.ok && !again) return Choice(null, "saved self-test: ${saved.reason}")
            if (again) logger.info { "ONNX model ${model.name}: ${gpu.id} was too slow ${saved!!.slow} time(s) in a row: test again" }
            load(gpu, model, cpu, cancel, pair, key, mark, tested = saved?.takeIf { it.ok }?.reason, slow = saved?.slow ?: 0)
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
     * [slow]: the "too slow" results in a row before this test.
     */
    private fun load(
        gpu: OrtDevice, model: OrtModel, cpu: OrtDevice, cancel: () -> Boolean, pair: String, key: String, mark: Mark, tested: String?,
        slow: Int,
    ): Choice {
        val done = CompletableFuture<Choice>()
        // true: nobody waits for the result any more (the lock is [done])
        var left = false
        var late = false
        thread(name = "ort-${gpu.id}-${model.name}", isDaemon = true) { locks.computeIfAbsent(pair) { ReentrantLock() }.withLock {
            val choice = try {
                if (tested == null) test(gpu, model, cpu, mark) { ok, why, ms, tooSlow ->
                    if (tooSlow) slowHere.add(pair)
                    synchronized(done) { if (!late) save(pair, key, ok, why, ms, if (tooSlow) slow + 1 else 0) }
                }
                else Choice(safe(gpu, model, cpu, openGpu(gpu, model, mark), mark, pair), "saved self-test: $tested")
            } catch (e: Throwable) {
                mark.clear()
                logger.warn(e) { "ONNX model ${model.name}: ${gpu.id} does not load" }
                broken[pair] = "error: ${e.message}"
                // a normal end of the app can stop a load with an error: this is no fault of the GPU
                if (tested == null && !appEnds()) synchronized(done) { if (!late) save(pair, key, false, "error: ${e.message}") }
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

    /** True when the JVM ends: it takes no new shutdown hook then. */
    private fun appEnds(): Boolean = runCatching {
        val hook = Thread {}
        Runtime.getRuntime().addShutdownHook(hook)
        Runtime.getRuntime().removeShutdownHook(hook)
    }.isFailure

    /** The self-test. [save] gets ok, the reason, the times, and true for "too slow" (not final at once). */
    private fun test(gpu: OrtDevice, model: OrtModel, cpu: OrtDevice, mark: Mark, save: (Boolean, String, Speed?, Boolean) -> Unit): Choice {
        val reference = model.reference() ?: return Choice(null, "no stored output for the self-test")
        if (reference.modelSha != model.sha) return Choice(null, "the stored output of the self-test is for another model file")
        val input = model.testInput()
        val cpuRuns = cpu.open(model, null).use { timed(it, input, model.batch, CPU_RUNS, 0.0, 0.0, Double.MAX_VALUE) }
        val want = cpuRuns.out
        val cpuMs = cpuRuns.best
        val net = openGpu(gpu, model, mark)
        var keep = false
        try {
            val gpuRuns = locked(gpu) { timed(net, input, model.batch, GPU_RUNS, GPU_STABLE_MS, GPU_CAP_MS, CLEARLY_SLOWER * cpuMs) }
            val got = gpuRuns.out
            val gpuMs = gpuRuns.best
            val difference = maxOf(OrtReference.difference(got, want), reference.difference(got))
            val numbers = "difference $difference, limit ${model.limit}; %.0f ms, CPU %.0f ms".format(java.util.Locale.ROOT, gpuMs, cpuMs)
            val fault = bad(got) ?: when {
                difference > model.limit -> "wrong output"
                gpuMs > SPEED * cpuMs -> TOO_SLOW
                else -> null
            }
            // the single times show a slow state of the GPU (a slow start, other work) in the log of a user
            if (fault == TOO_SLOW) logger.info { "ONNX model ${model.name}: ${gpu.id} too slow: GPU ${gpuRuns.text()}; CPU ${cpuRuns.text()}" }
            save(fault == null, listOfNotNull(fault, numbers).joinToString(": "), Speed(gpuMs, cpuMs), fault == TOO_SLOW)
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

    /** The runs of one part of the self-test: the outputs of the last run, the shortest time, each time in ms. */
    private class Runs(val out: List<FloatBuffer>, val best: Double, val firstMs: Double, val times: List<Double>) {
        fun text(): String {
            val shown = times.take(LOG_RUNS).joinToString(", ") { "%.1f".format(java.util.Locale.ROOT, it) } +
                if (times.size > LOG_RUNS) ", ... (${times.size} runs)" else ""
            return "first run %.1f ms (not counted), runs %s ms".format(java.util.Locale.ROOT, firstMs, shown)
        }
    }

    /**
     * The runs of one part of the self-test. The first run does not count (it compiles and loads). Then at least
     * [runs] counted runs, and more while they still get faster: the test ends when no run was [IMPROVE] of the best or
     * faster in the last [stableMs] ms of runs, or after [capMs] ms. A laptop GPU starts at a low clock: on an RTX 3060,
     * hrnet took 70, 61, 48, ... ms in the first runs and 20 to 25 ms later. A best time over [slowerMs] ends the test at
     * once (a GPU that is clearly slower than the CPU: DINOv2 can take seconds there).
     */
    private fun timed(net: OrtNet, input: FloatBuffer, rows: Int, runs: Int, stableMs: Double, capMs: Double, slowerMs: Double): Runs {
        val first = nanos()
        var out = net.run(input.duplicate(), rows)
        val firstMs = (nanos() - first) / 1e6
        val times = ArrayList<Double>()
        var best = Double.MAX_VALUE
        var bestAt = 0.0
        var sum = 0.0
        while (true) {
            val t = nanos()
            out = net.run(input.duplicate(), rows)
            val ms = (nanos() - t) / 1e6
            times.add(ms)
            sum += ms
            if (ms < best * IMPROVE) bestAt = sum
            best = minOf(best, ms)
            if (best > slowerMs) break
            if (times.size >= runs && (sum - bestAt >= stableMs || sum >= capMs || times.size >= MAX_RUNS)) break
        }
        return Runs(out, best, firstMs, times)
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
        override var onGpu = true
            private set

        /** The GPU gave at least one good output. */
        private var ran = false

        override fun run(input: FloatBuffer, rows: Int): List<FloatBuffer> {
            if (onGpu) {
                val fault = try {
                    val out = locked(gpu) { net.run(input.duplicate(), rows) }
                    bad(out) ?: return out.also { ran = true }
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
            if (!onGpu) return net.close()
            closeGpu()
            if (ran) worked += gpu.version()
        }

        private fun closeGpu() {
            runCatching { locked(gpu) { net.close() } }
            mark.clear()
        }
    }

    // ---- the saved self-tests: device|model -> key, app, ok, reason; and "stops|device" -> key, stops ----

    private val testsFile get() = File(folder, "self-tests.json")

    /** The saved self-tests. A file that does not open counts as no self-test. */
    private fun tests(): MutableMap<String, Any?> = runCatching { readTests() }.getOrDefault(linkedMapOf())

    /**
     * The saved self-tests; no file or a damaged file: empty. A file that is there but does not open throws: a change of
     * an empty map would delete the count of stops.
     */
    private fun readTests(): MutableMap<String, Any?> = try {
        @Suppress("UNCHECKED_CAST")
        JsonFileIO.read(DetectJson.mapper, testsFile.path, LinkedHashMap::class.java) as MutableMap<String, Any?>
    } catch (e: NoSuchFileException) {
        linkedMapOf()
    } catch (e: JsonProcessingException) {
        linkedMapOf()
    }

    /** A saved self-test: [ok] (the GPU), the [reason], and [slow] = the "too slow" results in a row (0: none). */
    private class Saved(val ok: Boolean, val reason: String, val slow: Int)

    private fun saved(pair: String, key: String): Saved? = synchronized(FILES) {
        val t = tests()[pair] as? Map<*, *> ?: return null
        if (t["key"] != key) return null
        val ok = t["ok"] as? Boolean ?: return null
        val reason = t["reason"].toString()
        if (stoppedOnce(t)) return null
        // an entry of an earlier build has no count: its "too slow" counts as one
        val slow = (t["slow"] as? Number)?.toInt() ?: if (!ok && reason.startsWith(TOO_SLOW)) 1 else 0
        Saved(ok, reason, slow)
    }

    /** True when [saved] is a "too slow" that this start of the app tests again (see the class comment). */
    private fun again(pair: String, saved: Saved): Boolean = !saved.ok && saved.slow in 1 until SLOW_FINAL && pair !in slowHere

    /** The saved times of the self-test of [pair], or null (an older entry, a failed load, or a bad number). */
    private fun savedSpeed(pair: String, key: String): Speed? = synchronized(FILES) {
        val t = tests()[pair] as? Map<*, *> ?: return null
        if (t["key"] != key) return null
        val gpu = (t["gpuMs"] as? Number)?.toDouble() ?: return null
        val cpu = (t["cpuMs"] as? Number)?.toDouble() ?: return null
        Speed(gpu, cpu).takeIf { it.valid }
    }

    /** An entry of an earlier build: it saved "the CPU" after one stop, with no count. It is one stop and no self-test. */
    private fun stoppedOnce(t: Map<*, *>): Boolean = t["ok"] == false && t["reason"] == STOPPED && t["stops"] == null

    private fun stopsKey(version: String) = "$version|$appVersion|${ortVersion()}"

    /** The stops of the app in a row during the work of the GPU [version] ([countStop]), for this app and ONNX Runtime. */
    private fun stops(version: String): Int = synchronized(FILES) {
        val all = readTests()
        val t = all["stops|$version"] as? Map<*, *>
        if (t != null && t["key"] == stopsKey(version)) return (t["stops"] as? Number)?.toInt() ?: 0
        val end = "|$appVersion|${ortVersion()}"
        if (all.any { (pair, e) -> pair.startsWith("$version|") && e is Map<*, *> && stoppedOnce(e) && e["key"].toString().endsWith(end) }) 1 else 0
    }

    private fun saveStops(version: String, stops: Int): Boolean = change { putStops(it, version, stops) }

    private fun putStops(all: MutableMap<String, Any?>, version: String, stops: Int) {
        all["stops|$version"] = linkedMapOf("key" to stopsKey(version), "stops" to stops)
    }

    private fun save(pair: String, key: String, ok: Boolean, reason: String, speed: Speed? = null, slow: Int = 0) {
        change { put(it, pair, key, ok, reason, speed, slow) }
    }

    private fun put(
        all: MutableMap<String, Any?>, pair: String, key: String, ok: Boolean, reason: String, speed: Speed? = null, slow: Int = 0, stops: Int = 0,
    ) {
        // the tests of other app versions are not valid any more ([saved] reads only this key), but their times stay
        // for the estimate of the first run of a new version ([estimate]) until the same pair is tested again
        all[pair] = linkedMapOf<String, Any>("key" to key, "app" to appVersion, "ok" to ok, "reason" to reason).apply {
            speed?.takeIf { it.valid }?.let { put("gpuMs", it.gpuMs); put("cpuMs", it.cpuMs) }
            if (slow > 0) put("slow", slow)
            if (stops > 0) put("stops", stops)
        }
    }

    /**
     * Changes the file of the saved self-tests in one step: a stop of the computer leaves the old or the new content. True
     * when the new content is on the disk; a fault goes to the log.
     */
    private fun change(body: (MutableMap<String, Any?>) -> Unit): Boolean = synchronized(FILES) {
        runCatching {
            val all = readTests()
            body(all)
            JsonFileIO.writeAtomically(WRITER, testsFile.path, all, sync = true)
        }.onFailure { logger.warn(it) { "The self-test is not saved" } }.isSuccess
    }

    /** The mark that a GPU loads or runs a model (see the class comment). [file] has the [key] and the process. */
    private class Mark(private val file: File, private val key: String) {
        private var held = false

        /** A mark of a process that ended, with its [text]. */
        class Left(val file: File, text: String) {
            val key = text.substringBefore(PROCESS)

            /** The file and the text: a later mark in the same file has another process. */
            val id = "$file|$text"
        }

        /** Writes the mark to the disk. When that is not possible, an exception stops the use of the GPU. */
        fun set() = synchronized(own) {
            check(!closing) { "the app closes" }
            hook
            if (!held) own.merge(file, 1, Int::plus)
            held = true
            file.parentFile.mkdirs()
            FileOutputStream(file).use { it.write((key + PROCESS + me).toByteArray()); it.fd.sync() }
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

            /**
             * A normal end of the app removes the marks of this process. A crash in a driver does not come here. The lock:
             * a [set] at the same time cannot write its mark after this.
             */
            private val hook by lazy {
                Runtime.getRuntime().addShutdownHook(Thread({ synchronized(own) { closing = true; own.keys.forEach { it.delete() } } }, "ort-marks"))
            }

            /** The line of the process in a mark, after the key. A mark of an earlier build has only the key. */
            private const val PROCESS = "\nprocess "
            private val me by lazy { process(ProcessHandle.current()) }

            private fun process(p: ProcessHandle) = "${p.pid()} ${p.info().startInstant().map { it.toEpochMilli() }.orElse(0)}"

            /** True when the process of a mark still runs, for example a second window of the app. A PID can be used again, so its start time counts too. */
            private fun alive(process: String): Boolean {
                val pid = process.substringBefore(' ').toLongOrNull() ?: return false
                return ProcessHandle.of(pid).map { it.isAlive && process(it) == process }.orElse(false)
            }

            /** The marks in [folder] with the name end [end] whose process ended. */
            fun left(folder: File, end: String): List<Left> = synchronized(own) {
                folder.listFiles { f -> f.name.endsWith(end) }.orEmpty().filter { !own.containsKey(it) }.mapNotNull { file ->
                    val text = runCatching { file.readText() }.getOrNull() ?: return@mapNotNull null
                    if (alive(text.substringAfter(PROCESS, ""))) null else Left(file, text)
                }
            }

            /** Deletes [mark], but not a new mark of this process in the same file. */
            fun remove(mark: Left) = synchronized(own) { if (!own.containsKey(mark.file)) mark.file.delete() }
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
        /** The counted runs of the self-test on the CPU (after one that does not count). */
        private const val CPU_RUNS = 2

        /**
         * The GPU part of the self-test ([timed]): at least [GPU_RUNS] counted runs; it ends when the runs of the last
         * [GPU_STABLE_MS] ms gave no new best, or after [GPU_CAP_MS] ms, or after [MAX_RUNS] runs. A new best is
         * [IMPROVE] of the best or less.
         */
        private const val GPU_RUNS = 3
        private const val GPU_STABLE_MS = 200.0
        private const val GPU_CAP_MS = 1500.0
        private const val MAX_RUNS = 100
        private const val IMPROVE = 0.95

        /** A GPU run of more than this many times the CPU time ends the GPU part at once ("too slow"). */
        private const val CLEARLY_SLOWER = 2.0

        /** The most single times of one part of the self-test in the log line of a "too slow" result. */
        private const val LOG_RUNS = 30

        /** "Too slow" in this many tests in a row (each at a new start of the app) is final until the key changes. */
        const val SLOW_FINAL = 3

        /** This many stops of the app in a row during GPU work are final until the key changes. */
        const val STOPS_FINAL = 2
        // the saved reason, and the start of the next one (log texts, not UI texts)
        private val STOPPED = "the app stopped while this GPU loaded or ran the model"
        private val TOO_SLOW = "too slow"
        private val NOT_SAVED = "the count of stops during GPU work is not saved"
        private val WRITER by lazy { DetectJson.mapper.copy().enable(SerializationFeature.INDENT_OUTPUT) }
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

        /**
         * The setting of the app "use the GPU for the detection" (true by default). The UI gives a supplier of the
         * setting; the selector reads it at each model open ([open]).
         */
        @Volatile
        var allowGpu: () -> Boolean = { true }
    }
}
