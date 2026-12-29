package org.litvin.autodetect.rough

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtEpDevice
import ai.onnxruntime.OrtHardwareDevice
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import io.github.oshai.kotlinlogging.KotlinLogging
import org.litvin.ApplicationLayout
import java.io.File
import java.io.FileOutputStream

/**
 * The GPU of a Windows PC (B-85), with the WebGPU plugin of ONNX Runtime (Microsoft, onnxruntime-ep-webgpu, MIT). The
 * plugin is a DLL next to the app ([folder]); the ONNX Runtime of the app loads it at run time
 * (registerExecutionProviderLibrary), so the app needs no build of ONNX Runtime of its own. The plugin uses Direct3D 12.
 *
 * S4 lab check (docs/auto-analysis/windows-gpu-distribution.md, 2026-12-22): on an RTX 3060 the outputs of the 3 models
 * agree with the CPU (self-test difference 0.0001 or less), 5.7, 1.85 and 7.0 times faster. On an Intel UHD the outputs
 * agree too, but the UHD is slower than the CPU: the self-test of [OrtSelector] keeps the CPU there.
 *
 * - One adapter in one process: the default context of the plugin has one device in each process. So this device is
 *   the high-performance adapter of Windows (DxgiHighPerformanceIndex 0), and no other adapter is ever opened.
 * - [version]: the plugin version, the vendor and device IDs and the driver version (from the registry). Not the
 *   LUID: Windows gives a new LUID at each restart.
 * - The start of the plugin (the load of the DLL and the search for adapters) runs inside the display driver. A mark file
 *   ([markFolder]) is there during this start. A mark that an earlier process left tells that the app stopped during the
 *   start: a crash of the driver, but also the Task Manager or a loss of power. So the plugin gets one more try. After
 *   [OrtSelector.STOPS_FINAL] stops in a row, the CPU is used until the plugin file or a display driver changes. A good
 *   start and a normal end of the app remove the mark. When the start did not answer for [HANG_MS], a normal end of the
 *   app keeps the mark and counts as a stop.
 * - No plugin files, a damaged file, no adapter (no GPU, an old driver), or a mark: [unusable] gives the reason, and
 *   [OrtSelector] logs it and uses the CPU.
 */
class WebGpuDevice(
    private val folder: File? = pluginFolder(),
    private val markFolder: File = File(ApplicationLayout.current().appDataDirectory, "ort"),
    private val drivers: () -> List<DisplayDriver> = ::windowsDisplayDrivers,
    private val register: (File) -> List<OrtEpDevice> = ::registerOnce,
) : OrtDevice {
    override val id = ID

    /** WebGPU runs of 2 sessions at the same time are not tested: the runs wait for each other. */
    override val oneAtATime = true

    private val state: State by lazy { start() }

    override fun version(): String = when (val s = state) {
        is State.Ready -> "webgpu ${s.pluginVersion}, ${s.name} 0x${hex(s.vendorId)}:0x${hex(s.deviceId)}, driver ${s.driver}"
        is State.Unusable -> "webgpu: ${s.reason}"
    }

    private fun hex(id: Int) = Integer.toHexString(id).padStart(4, '0')

    override fun unusable(): String? = (state as? State.Unusable)?.reason

    override fun name(): String? = (state as? State.Ready)?.name

    override fun open(model: OrtModel, cache: File?): OrtNet {
        val ready = state as? State.Ready ?: error(unusable().orEmpty())
        return SessionNet(model, fixed = true) { options ->
            // adapterIndex 0: the first adapter of the high-performance order, the same adapter as [ready]
            options.addExecutionProvider(listOf(ready.device), mapOf("adapterIndex" to "0"))
        }
    }

    private sealed interface State {
        class Ready(val device: OrtEpDevice, val pluginVersion: String, val name: String, val vendorId: Int, val deviceId: Int, val driver: String) : State
        class Unusable(val reason: String) : State
    }

    private fun start(): State {
        val dll = folder?.let { File(it, PLUGIN_FILE) }
        if (dll == null || !dll.isFile || !File(folder, COMPILER_FILE).isFile) {
            return State.Unusable("the WebGPU plugin files are not in ${folder?.absolutePath ?: "the app folder"}")
        }
        val markKey = "${dll.length()} ${dll.lastModified()} " +
            runCatching { drivers().joinToString(";") { "${it.id}=${it.version}" } }.getOrDefault("")
        val mark = File(markFolder, "running/webgpu-start")
        // the mark: the key, and the stops in a row before that start (a mark of an earlier build has only the key)
        val old = if (mark.isFile) runCatching { mark.readText() }.getOrNull() else null
        val stops = if (old?.substringBefore(STOPS) == markKey) (old.substringAfter(STOPS, "").toIntOrNull() ?: 0) + 1 else 0
        if (stops >= OrtSelector.STOPS_FINAL) {
            return State.Unusable("the app stopped while the WebGPU plugin started, $stops times in a row; no new try until the plugin or a display driver changes")
        }
        if (stops > 0) logger.warn { "The app stopped while the WebGPU plugin started (stop $stops in a row): the plugin gets one more try" }
        val began = System.nanoTime()
        val hook = Thread({ if (System.nanoTime() - began < HANG_MS * 1_000_000) mark.delete() }, "webgpu-start-mark")
        return try {
            Runtime.getRuntime().addShutdownHook(hook)
            mark.parentFile.mkdirs()
            FileOutputStream(mark).use { it.write((markKey + STOPS + stops).toByteArray()); it.fd.sync() }
            val devices = register(dll)
            val index = choose(devices.map { Adapter(it.device.type, it.device.metadata) })
            mark.delete()
            if (index == null) return State.Unusable("no WebGPU adapter (no GPU, or an old display driver)")
            val ready = devices[index]
            val hw = ready.device
            val driver = runCatching { driverVersion(drivers(), hw.vendorId, hw.deviceId) }.getOrNull() ?: "unknown"
            State.Ready(ready, ready.epMetadata["version"] ?: "unknown", hw.metadata["Description"] ?: hw.vendor, hw.vendorId, hw.deviceId, driver)
        } catch (e: Exception) {
            failed(mark, e)
        } catch (e: LinkageError) {
            // a load fault of a DLL is an Error (UnsatisfiedLinkError): it must not leave the mark, or the GPU stays off
            failed(mark, e)
        } catch (e: Throwable) {
            mark.delete()
            throw e
        } finally {
            // it throws when the app ends now: then the hook does its work
            runCatching { Runtime.getRuntime().removeShutdownHook(hook) }
        }
    }

    private fun failed(mark: File, e: Throwable): State {
        mark.delete()
        logger.warn(e) { "The WebGPU plugin does not start" }
        return State.Unusable("the WebGPU plugin does not start: ${e.message}")
    }

    /** A device of the plugin, with the facts that [choose] reads. */
    internal class Adapter(val type: OrtHardwareDevice.OrtHardwareDeviceType, val metadata: Map<String, String>)

    /** A display driver of Windows: [id] is its MatchingDeviceId (for example pci\ven_10de&dev_2520&subsys_...). */
    data class DisplayDriver(val id: String, val version: String)

    companion object {
        private val logger = KotlinLogging.logger {}
        const val ID = "webgpu"
        const val PLUGIN_FILE = "onnxruntime_providers_webgpu.dll"
        const val COMPILER_FILE = "dxcompiler.dll"
        private const val EP_NAME = "WebGpuExecutionProvider"
        private const val FOLDER = "onnxruntime-webgpu"
        private const val STOPS = "\nstops "

        /** The start of the plugin takes about 1 s. After this time, the driver does not answer. */
        private const val HANG_MS = 30_000L

        /** The property for tests and support: the folder of the plugin files. */
        const val FOLDER_PROPERTY = "bananashot.webgpuPlugin"

        /** True on the systems of this device: Windows on x64. */
        fun supported(os: String, arch: String): Boolean =
            os.startsWith("Windows", ignoreCase = true) && arch.lowercase() in setOf("amd64", "x86_64")

        /**
         * The folder of the plugin files: the property [FOLDER_PROPERTY], else `natives/windows-x64/onnxruntime-webgpu`
         * of the app folder, else `target/native/windows-x64/onnxruntime-webgpu` (development).
         */
        fun pluginFolder(): File? {
            System.getProperty(FOLDER_PROPERTY)?.trim()?.takeIf { it.isNotEmpty() }?.let { return File(it) }
            val app = File(ApplicationLayout.current().nativeRoot, FOLDER)
            return listOf(app, File("target/native/windows-x64/$FOLDER")).firstOrNull { File(it, PLUGIN_FILE).isFile } ?: app
        }

        /** A plugin file is registered one time in a process: the devices of that registration, or its error. */
        private val registered = HashMap<String, Result<List<OrtEpDevice>>>()

        @Synchronized
        private fun registerOnce(dll: File): List<OrtEpDevice> = registered.getOrPut(dll.absolutePath) {
            runCatching {
                val env = OrtEnvironment.getEnvironment()
                env.registerExecutionProviderLibrary(ID, dll.absolutePath)
                env.epDevices.filter { it.epName == EP_NAME }
            }
        }.getOrThrow()

        /**
         * The index of the adapter to use, or null: the GPU with the lowest DxgiHighPerformanceIndex (0: the adapter that
         * Windows gives first for high performance). Only one adapter: the plugin has one device in each process.
         */
        internal fun choose(adapters: List<Adapter>): Int? = adapters.indices
            .filter { adapters[it].type == OrtHardwareDevice.OrtHardwareDeviceType.GPU }
            .minByOrNull { adapters[it].metadata["DxgiHighPerformanceIndex"]?.toIntOrNull() ?: Int.MAX_VALUE }

        /** The driver version of the GPU [vendorId]:[deviceId] in [drivers], or null. */
        internal fun driverVersion(drivers: List<DisplayDriver>, vendorId: Int, deviceId: Int): String? {
            val key = "ven_%04x&dev_%04x".format(java.util.Locale.ROOT, vendorId, deviceId)
            return drivers.firstOrNull { it.id.lowercase().contains(key) }?.version
        }

        private const val DISPLAY_CLASS = "SYSTEM\\CurrentControlSet\\Control\\Class\\{4d36e968-e325-11ce-bfc1-08002be10318}"

        /** The display drivers in the registry (the display class key). A key with no access or no values is left out. */
        fun windowsDisplayDrivers(): List<DisplayDriver> =
            Advapi32Util.registryGetKeys(WinReg.HKEY_LOCAL_MACHINE, DISPLAY_CLASS).mapNotNull { sub ->
                runCatching {
                    val key = "$DISPLAY_CLASS\\$sub"
                    DisplayDriver(
                        Advapi32Util.registryGetStringValue(WinReg.HKEY_LOCAL_MACHINE, key, "MatchingDeviceId"),
                        Advapi32Util.registryGetStringValue(WinReg.HKEY_LOCAL_MACHINE, key, "DriverVersion"),
                    )
                }.getOrNull()
            }
    }
}
