package org.litvin.autodetect

import io.github.oshai.kotlinlogging.KotlinLogging
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * One sample of the load of the computer (A148): [cpu] and [gpu] are 0 to 1, [ramUsedMb] and [ramTotalMb] are the
 * used and the total memory. A null value is not known (for example no GPU value on a Mac or with no NVIDIA GPU).
 */
data class LoadSample(val cpu: Double?, val ramUsedMb: Long?, val ramTotalMb: Long?, val gpu: Double?)

/**
 * Samples the load of the computer each [periodMs] while the detection runs (A148; the user, 2026-12-09, item 8: "show
 * the current CPU, RAM and GPU load if that costs little"). The costs are low:
 * - CPU and RAM come from the JVM (Windows, Linux) or one `vm_stat` (macOS) for each sample.
 * - The GPU value comes from one `nvidia-smi` process that writes a line each [periodMs] (`-lms`): no new process for
 *   each sample. With no NVIDIA GPU there is no GPU value.
 *
 * [start] and [stop] can be called again. [onSample] gets each sample on the sampler thread, not on the EDT.
 */
class SystemLoad(
    private val periodMs: Long = 2000,
    private val gpuKind: () -> GpuKind = { if (SystemFacts.os == "macOS") GpuKind.APPLE else GpuKind.NVIDIA },
    private val onSample: (LoadSample) -> Unit,
) {
    private val logger = KotlinLogging.logger {}
    private var timer: ScheduledExecutorService? = null
    private var smi: Process? = null

    @Volatile
    private var gpu: Double? = null

    @Synchronized
    fun start() {
        if (timer != null) return
        if (gpuKind() == GpuKind.NVIDIA) startSmi()
        timer = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "system-load").apply { isDaemon = true } }.also {
            it.scheduleAtFixedRate({ sample() }, 0, periodMs, TimeUnit.MILLISECONDS)
        }
    }

    @Synchronized
    fun stop() {
        timer?.shutdownNow()
        timer = null
        smi?.destroyForcibly()
        smi = null
        gpu = null
    }

    private fun sample() {
        runCatching {
            val total = SystemFacts.totalRamMb()
            val free = SystemFacts.freeRamMb()
            val used = if (total != null && free != null) (total - free).coerceAtLeast(0) else null
            onSample(LoadSample(SystemFacts.cpuLoad(), used, total, gpu))
        }.onFailure { logger.debug(it) { "Load sample failed" } }
    }

    /** One nvidia-smi process for the whole run. A missing nvidia-smi gives no GPU value. */
    private fun startSmi() {
        val p = runCatching {
            ProcessBuilder(
                "nvidia-smi", "--query-gpu=utilization.gpu", "--format=csv,noheader,nounits", "-lms", periodMs.toString(),
            ).redirectErrorStream(true).start()
        }.getOrNull() ?: return
        p.outputStream.close()
        smi = p
        thread(name = "system-load-gpu", isDaemon = true) {
            runCatching {
                p.inputStream.bufferedReader().forEachLine { line -> gpu = parseGpuLine(line) }
            }
            gpu = null
        }
    }

    companion object {
        /** The GPU load of one line of nvidia-smi ("37"), 0 to 1. With more GPUs, nvidia-smi writes a line for each; the last one shows. */
        internal fun parseGpuLine(line: String): Double? =
            line.split(",").firstOrNull()?.trim()?.toDoubleOrNull()?.let { (it / 100.0).coerceIn(0.0, 1.0) }
    }
}
