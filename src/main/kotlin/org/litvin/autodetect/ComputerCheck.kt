package org.litvin.autodetect

import java.io.File
import java.lang.management.ManagementFactory
import java.util.concurrent.TimeUnit

/** The kind of the graphics processor that the detection can use. */
enum class GpuKind {
    /** An NVIDIA GPU with a driver (nvidia-smi answers): the detection uses CUDA. */
    NVIDIA,

    /** An Apple chip (M1, M2, ...): the detection uses Metal (MPS). */
    APPLE,

    /** A GPU that the detection does not use (for example an integrated Intel or AMD GPU): the detection uses the CPU. */
    OTHER,

    /** No GPU found. */
    NONE,
}

/**
 * The facts of the computer for the computer check (A148). A null value is not known. [os] is "Windows", "macOS" or
 * "Linux". [freeRamMb] is the memory that new programs can get now (Windows: the available physical memory; macOS: the
 * free and the inactive pages; Linux: MemAvailable). [freeDiskMb] is the free space of the drive of [diskPath], the
 * work folder of the detection. [cpu] is the name of the processor (on a Mac, the chip: "Apple M1"). [threads] is the
 * count of logical processors that the JVM can use (the in-app Rough runner uses all of them).
 */
data class MachineFacts(
    val os: String,
    val totalRamMb: Long?,
    val freeRamMb: Long?,
    val freeDiskMb: Long?,
    val diskPath: String?,
    val gpu: String?,
    val gpuKind: GpuKind,
    val cpu: String? = null,
    val threads: Int? = null,
)

/** The class of the computer for the detection: the run time for each hour of video (the user, 2026-12-09, item 13). */
enum class SpeedClass {
    /** Less than 8 GB RAM, or not enough disk. */
    BELOW_MINIMUM,

    /**
     * A full run takes more than [ComputerCheck.SLOW_MAX_H] hours for each hour of video (A166, the user, 2026-12-10,
     * "Basic on any machine"): Basic Rough runs (sound and pictures only, [ComputerCheck.rough]); Precise, Medium and
     * Advanced get a warning with their time, not a block.
     */
    BASIC_ONLY,
    SLOW,
    MEDIUM,
    FAST,
}

/**
 * A measured speed of a type of computer: [hoursPerHour] is the run time of a full detection in hours for each hour of
 * video. [source] names the measurement.
 */
data class MeasuredSpeed(val name: String, val hoursPerHour: Double, val source: String)

/**
 * The estimate of the run time on a computer. [speed] is the measurement that the estimate uses. [measured] is true
 * when the computer is of the type of that measurement; false when the type has no measurement, so the time is
 * uncertain.
 */
data class SpeedEstimate(val speed: MeasuredSpeed, val hoursPerHour: Double, val measured: Boolean)

/**
 * The computer check of step 1 of the detection wizard (A148; the user, 2026-12-09, items 2 and 13): the RAM against
 * the minimum and the recommended RAM, the free disk against the need of the run, the GPU, the class of the computer,
 * and the estimated run time of the selected range.
 */
data class ComputerCheck(
    val facts: MachineFacts,
    val estimate: SpeedEstimate,
    val rangeSeconds: Double?,
    /** A166: the estimate of a Basic Rough run (no ball stages) on this computer. */
    val rough: SpeedEstimate = roughEstimate(facts),
    /**
     * A194 (the manager, 2026-12-12): the release view runs Basic Rough only. The class comes from the Rough estimate,
     * and no GPU is no warning (Rough runs on the CPU). The RAM minimum stays (8 GB) until the A192 kit measures the peak
     * memory.
     */
    val roughOnly: Boolean = false,
) {
    /**
     * The disk space that a run of the range needs, in MB, or null when the range is not known. The release view: the
     * fixed [RELEASE_DISK_MB] for each length (the in-app runner keeps no frames and no sound files).
     */
    val diskNeedMb: Long? get() = if (roughOnly) RELEASE_DISK_MB else rangeSeconds?.let(::diskNeedMb)

    /** Below the minimum RAM: a block. The release view has no RAM minimum (A197: the run needs about 1 GB). */
    val ramBelowMinimum: Boolean get() = !roughOnly && facts.totalRamMb?.let { it < MIN_RAM_MEASURED_MB } ?: false
    val ramBelowRecommended: Boolean get() = facts.totalRamMb?.let { it < RECOMMENDED_RAM_MEASURED_MB } ?: false

    /**
     * A197 (the user, 2026-12-13): the release view: the available memory now is less than the need of the run
     * ([RELEASE_RAM_NEED_MB]) and a margin ([RELEASE_RAM_MARGIN_MB]). A warning, not a block: the user closes other apps.
     */
    val ramLow: Boolean get() = roughOnly && facts.freeRamMb?.let { it < RELEASE_RAM_NEED_MB + RELEASE_RAM_MARGIN_MB } ?: false
    val diskTooSmall: Boolean get() = diskNeedMb?.let { need -> facts.freeDiskMb?.let { it < need } } ?: false
    val tooSlow: Boolean get() = !roughOnly && estimate.hoursPerHour > SLOW_MAX_H

    /** The estimate of the class: Rough in the release view ([roughOnly]), else the full run. */
    val classEstimate: SpeedEstimate get() = if (roughOnly) rough else estimate

    val speedClass: SpeedClass
        get() = when {
            ramBelowMinimum || diskTooSmall -> SpeedClass.BELOW_MINIMUM
            tooSlow -> SpeedClass.BASIC_ONLY
            classEstimate.hoursPerHour > MEDIUM_MAX_H -> SpeedClass.SLOW
            classEstimate.hoursPerHour > FAST_MAX_H -> SpeedClass.MEDIUM
            else -> SpeedClass.FAST
        }

    /** True: the wizard shows "Proceed anyway", and the panel says that the computer is not supported. */
    val belowMinimum: Boolean get() = speedClass == SpeedClass.BELOW_MINIMUM

    /** The estimated run time of the range in seconds, or null when the range is not known. */
    val runSeconds: Double? get() = rangeSeconds?.let { it * estimate.hoursPerHour }

    /**
     * A166: the estimated run time of a Basic Rough run of the range in seconds, or null when the range is not known.
     * The release view: null. The estimates of [rough] are the times of the lab script (with the GPU); the in-app runner
     * gives its own estimate ([org.litvin.autodetect.DetectEngine.estimateSeconds]).
     */
    val roughSeconds: Double? get() = if (roughOnly) null else rangeSeconds?.let { it * rough.hoursPerHour }

    companion object {
        /** The classes by the run hours for each hour of video (item 13): fast up to 2 h, medium up to 4 h, slow up to 10 h. */
        const val FAST_MAX_H = 2.0
        const val MEDIUM_MAX_H = 4.0
        const val SLOW_MAX_H = 10.0

        /** The minimum and the recommended RAM (item 13), in GB as the user names them. */
        const val MIN_RAM_GB = 8
        const val RECOMMENDED_RAM_GB = 16

        /**
         * The limits that the check compares with the RAM that the system reports. A computer with 8 GB reports less
         * (Windows keeps a part for the hardware or the integrated GPU, for example 7.8 GB), so the limits are 0.5 GB
         * lower than the nominal sizes.
         */
        const val MIN_RAM_MEASURED_MB = MIN_RAM_GB * 1024L - 512
        const val RECOMMENDED_RAM_MEASURED_MB = RECOMMENDED_RAM_GB * 1024L - 512

        /**
         * The disk space of a run for each hour of video: the work folder of the full Misha run (E312: 4507 MB for
         * 8758 s of 4K video, with the keyframes, the audio and the net band files) is 1853 MB for each hour.
         */
        const val DISK_MB_PER_HOUR = 1853.0

        /** A fixed part of the disk need: the files that a run writes and removes, and the project files. */
        const val DISK_RESERVE_MB = 1024L

        /**
         * A197: the disk need of a run in the release view, for each length of video. The in-app Rough run of the
         * app run (S2, 2026-12-13, 10 minutes of video) wrote 16 KB: run.log, result.json and the import files of the
         * project (ffmpeg gives the frames and the sound through pipes). 100 MB is a large margin over that.
         */
        const val RELEASE_DISK_MB = 100L

        /**
         * A197: the free memory that a run of the release view needs: the peak of the in-app Rough run is below 1 GB
         * (the A192 kit, the PC and the Mac). The text names 1 GB (the user, 2026-12-13).
         */
        const val RELEASE_RAM_NEED_MB = 1024L
        const val RELEASE_RAM_NEED_GB = 1

        /** A197: the margin over [RELEASE_RAM_NEED_MB] before the release view warns about the available memory. */
        const val RELEASE_RAM_MARGIN_MB = 512L

        fun diskNeedMb(rangeSeconds: Double): Long = (rangeSeconds / 3600.0 * DISK_MB_PER_HOUR).toLong() + DISK_RESERVE_MB

        /** The PC with the RTX 3060 (E312, the full Misha run on f84f0624): 15,041 s for 8758 s of video. */
        val PC_RTX_3060 = MeasuredSpeed("PC with an NVIDIA RTX 3060", 1.72, "E312")

        /** The MacBook Air M1 with 8 GB (S6 runs, E321: 9.1 times on a 2-minute clip; about 9.5 for a full run). */
        val MAC_M1_8GB = MeasuredSpeed("MacBook Air M1 with 8 GB", 9.5, "E321")

        /**
         * A computer that runs the detection on the CPU only. No measurement: the ball and the pose stages on a CPU are
         * much slower than on the Mac (which uses its GPU for the ball). The value only puts such a computer in the class
         * [SpeedClass.BASIC_ONLY] (A166); the panel shows it as uncertain.
         */
        val CPU_ONLY = MeasuredSpeed("computer with no usable GPU", 20.0, "no measurement")

        /** The estimate for [facts]: a measured type, or the nearest type marked as not measured. */
        fun estimate(facts: MachineFacts): SpeedEstimate = when (facts.gpuKind) {
            GpuKind.NVIDIA -> SpeedEstimate(PC_RTX_3060, PC_RTX_3060.hoursPerHour, facts.gpu.orEmpty().contains("3060"))
            GpuKind.APPLE -> {
                val m1 = facts.cpu.orEmpty().trim().equals("Apple M1", ignoreCase = true)
                val ram8 = facts.totalRamMb?.let { it <= 9 * 1024L } ?: false
                SpeedEstimate(MAC_M1_8GB, MAC_M1_8GB.hoursPerHour, m1 && ram8)
            }
            GpuKind.OTHER, GpuKind.NONE -> SpeedEstimate(CPU_ONLY, CPU_ONLY.hoursPerHour, false)
        }

        /**
         * A166: Basic Rough (media, audio, image, rallies) on the PC with the RTX 3060: the stage times of the full
         * Misha run (E312: 495 + 46 + 93 + 1 s for 8758 s of 4K video).
         */
        val PC_RTX_3060_ROUGH = MeasuredSpeed("PC with an NVIDIA RTX 3060", 0.0726, "E312")

        /**
         * A166: Basic Rough with no GPU (PyTorch and ONNX Runtime on the CPU, software decode) on the lab PC (Intel
         * i7-11800H, 8 cores, 16 threads): the full Misha video, 4K (journal E327: 2286 s for 8758 s; the iPhone video,
         * 1080p: 0.20).
         */
        val CPU_ROUGH = MeasuredSpeed("PC with an Intel i7-11800H, CPU only", 0.26, "E327")

        /**
         * A166: the Basic Rough estimate for [facts]. NVIDIA: the RTX 3060; no usable GPU: the CPU measurement; the Mac:
         * no measurement, the CPU time as the upper limit (DINO runs on the Apple GPU).
         */
        fun roughEstimate(facts: MachineFacts): SpeedEstimate = when (facts.gpuKind) {
            GpuKind.NVIDIA -> SpeedEstimate(PC_RTX_3060_ROUGH, PC_RTX_3060_ROUGH.hoursPerHour, facts.gpu.orEmpty().contains("3060"))
            GpuKind.APPLE -> SpeedEstimate(CPU_ROUGH, CPU_ROUGH.hoursPerHour, false)
            GpuKind.OTHER, GpuKind.NONE -> SpeedEstimate(CPU_ROUGH, CPU_ROUGH.hoursPerHour, true)
        }

        fun of(facts: MachineFacts, rangeSeconds: Double?, roughOnly: Boolean = false) =
            ComputerCheck(facts, estimate(facts), rangeSeconds, roughOnly = roughOnly)
    }
}

/** Reads the [MachineFacts] of a computer. Tests give fixed facts. */
fun interface ComputerProbe {
    fun facts(workRoot: File?): MachineFacts

    companion object {
        /** The probe of this computer. It starts short commands (nvidia-smi, sysctl); call it off the EDT. */
        fun system(): ComputerProbe = ComputerProbe { SystemFacts.read(it) }
    }
}

/** The facts of this computer, from the JVM and from short system commands with a time limit. */
object SystemFacts {
    val os: String = System.getProperty("os.name").orEmpty().let {
        when {
            it.startsWith("Windows") -> "Windows"
            it.startsWith("Mac") -> "macOS"
            else -> "Linux"
        }
    }

    /**
     * The bean of the RAM and the CPU load. It needs the modules java.management and jdk.management. The 2.0.0 dry
     * run (2026-12-19) had a bundled runtime without them: then the bean is null, and only the RAM and the CPU load
     * are unknown. The disk and the other facts stay.
     */
    private val bean: com.sun.management.OperatingSystemMXBean? by lazy {
        try {
            ManagementFactory.getOperatingSystemMXBean() as? com.sun.management.OperatingSystemMXBean
        } catch (_: LinkageError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    fun read(workRoot: File?): MachineFacts {
        val disk = workRoot?.let(::existingParent)
        val cpu = cpuName()
        val (gpu, kind) = gpu(cpu)
        return MachineFacts(
            os = os,
            totalRamMb = totalRamMb(),
            freeRamMb = freeRamMb(),
            freeDiskMb = disk?.usableSpace?.takeIf { it > 0 }?.let { it / MB },
            diskPath = disk?.absolutePath,
            gpu = gpu,
            gpuKind = kind,
            cpu = cpu,
            threads = Runtime.getRuntime().availableProcessors(),
        )
    }

    /** The name of the processor: sysctl on a Mac, the registry on Windows, /proc/cpuinfo on Linux; null when not known. */
    fun cpuName(): String? = when (os) {
        "macOS" -> command(listOf("sysctl", "-n", "machdep.cpu.brand_string"))?.trim()
        "Windows" -> command(listOf("reg", "query", "HKLM\\HARDWARE\\DESCRIPTION\\System\\CentralProcessor\\0", "/v", "ProcessorNameString"))
            ?.let(::windowsCpuName)
        else -> runCatching { linuxCpuName(File("/proc/cpuinfo").readText()) }.getOrNull()
    }?.takeIf { it.isNotBlank() }

    /** The value of ProcessorNameString in the output of `reg query`. */
    internal fun windowsCpuName(regQuery: String): String? =
        Regex("ProcessorNameString\\s+REG_SZ\\s+(.+)").find(regQuery)?.groupValues?.get(1)?.trim()

    /** The first "model name" of /proc/cpuinfo. */
    internal fun linuxCpuName(cpuinfo: String): String? =
        Regex("^model name\\s*:\\s*(.+)$", RegexOption.MULTILINE).find(cpuinfo)?.groupValues?.get(1)?.trim()

    fun totalRamMb(): Long? = bean?.totalMemorySize?.takeIf { it > 0 }?.let { it / MB }

    /** The memory that new programs can get now, in MB (see [MachineFacts.freeRamMb]). */
    fun freeRamMb(): Long? = when (os) {
        "macOS" -> command(listOf("vm_stat"))?.let(::macAvailableMb)
        "Linux" -> runCatching { linuxAvailableMb(File("/proc/meminfo").readText()) }.getOrNull()
        else -> bean?.freeMemorySize?.takeIf { it >= 0 }?.let { it / MB }   // Windows: GlobalMemoryStatusEx ullAvailPhys
    }

    /** The CPU load of the whole system, 0 to 1, or null when it is not known yet. */
    fun cpuLoad(): Double? = bean?.cpuLoad?.takeIf { it >= 0 }

    /**
     * The available memory of a Mac from the output of `vm_stat`: the free and the inactive pages (as psutil counts
     * the available memory on macOS; "Pages free" of vm_stat has no speculative pages).
     */
    internal fun macAvailableMb(vmStat: String): Long? {
        val pageSize = Regex("page size of (\\d+) bytes").find(vmStat)?.groupValues?.get(1)?.toLongOrNull() ?: return null
        fun pages(name: String) = Regex("^$name:\\s+(\\d+)", RegexOption.MULTILINE).find(vmStat)?.groupValues?.get(1)?.toLongOrNull()
        val free = pages("Pages free") ?: return null
        val inactive = pages("Pages inactive") ?: 0L
        return (free + inactive) * pageSize / MB
    }

    internal fun linuxAvailableMb(meminfo: String): Long? =
        Regex("^MemAvailable:\\s+(\\d+) kB", RegexOption.MULTILINE).find(meminfo)?.groupValues?.get(1)?.toLongOrNull()?.let { it / 1024 }

    /** The GPU name and kind. A Mac: the chip. Else nvidia-smi, then (Windows) the display adapters. */
    private fun gpu(cpu: String?): Pair<String?, GpuKind> {
        if (os == "macOS") {
            return if (cpu != null && cpu.startsWith("Apple")) "$cpu GPU" to GpuKind.APPLE else null to GpuKind.NONE
        }
        val nvidia = command(listOf("nvidia-smi", "--query-gpu=name", "--format=csv,noheader"))
            ?.lineSequence()?.map { it.trim() }?.firstOrNull { it.isNotEmpty() }
        if (nvidia != null) return nvidia to GpuKind.NVIDIA
        if (os == "Windows") {
            val names = command(
                listOf("powershell", "-NoProfile", "-NonInteractive", "-Command", "(Get-CimInstance Win32_VideoController).Name"),
                timeoutS = 8,
            )?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
            val name = names.firstOrNull { !it.contains("Basic Display", ignoreCase = true) } ?: names.firstOrNull()
            if (name != null) return name to GpuKind.OTHER
        }
        return null to GpuKind.NONE
    }

    private fun existingParent(file: File): File? {
        var f: File? = file.absoluteFile
        while (f != null && !f.exists()) f = f.parentFile
        return f
    }

    /** The output of a short command, or null when it fails, exits with an error, or runs longer than [timeoutS]. */
    internal fun command(cmd: List<String>, timeoutS: Long = 4): String? = runCatching {
        val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
        p.outputStream.close()
        val out = StringBuilder()
        val reader = Thread { out.append(p.inputStream.bufferedReader().readText()) }.apply { isDaemon = true; start() }
        if (!p.waitFor(timeoutS, TimeUnit.SECONDS)) {
            p.destroyForcibly()
            return@runCatching null
        }
        reader.join(1000)
        out.toString().takeIf { p.exitValue() == 0 }
    }.getOrNull()

    private const val MB = 1024L * 1024L
}
