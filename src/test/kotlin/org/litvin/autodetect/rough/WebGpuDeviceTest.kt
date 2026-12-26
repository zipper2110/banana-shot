package org.litvin.autodetect.rough

import ai.onnxruntime.OrtHardwareDevice.OrtHardwareDeviceType
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.FloatBuffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The WebGPU device of Windows (B-85): the faults that must give the CPU, and the choice of the adapter. */
class WebGpuDeviceTest {
    @TempDir
    lateinit var dir: File

    private val marks get() = File(dir, "ort")
    private val drivers = listOf(
        WebGpuDevice.DisplayDriver("PCI\\VEN_8086&DEV_9A60&SUBSYS_0A5D1028", "32.0.101.7088"),
        WebGpuDevice.DisplayDriver("pci\\ven_10de&dev_2520&subsys_0a5d1028", "32.0.16.1656"),
    )

    /** A CPU that tells that it ran. */
    private object Cpu : OrtDevice {
        override val id = "cpu"
        override fun version() = ""
        val net = object : OrtNet {
            override fun run(input: FloatBuffer, rows: Int) = listOf(input)
            override fun close() {}
        }
        override fun open(model: OrtModel, cache: File?): OrtNet = net
    }

    private fun model() = OrtModel("toy", File(dir, "toy.onnx").apply { writeText("toy") }, "in", longArrayOf(2), 1, null,
        listOf("out"), 0.01f, 1, testInput = { FloatBuffer.allocate(2) })

    private fun pluginFolder(dll: String = "not a DLL", compiler: Boolean = true) = File(dir, "plugin").apply {
        mkdirs()
        File(this, WebGpuDevice.PLUGIN_FILE).writeText(dll)
        if (compiler) File(this, WebGpuDevice.COMPILER_FILE).writeText("not a DLL")
    }

    private fun selector(gpu: OrtDevice, forced: String? = null) = OrtSelector(listOf(gpu, Cpu), File(dir, "selector"), forced, "2.1", { "1.32" })

    @Test
    fun `the high-performance GPU is the only choice`() {
        fun gpu(index: String?) = WebGpuDevice.Adapter(OrtHardwareDeviceType.GPU, index?.let { mapOf("DxgiHighPerformanceIndex" to it) }.orEmpty())
        assertEquals(1, WebGpuDevice.choose(listOf(gpu("1"), gpu("0"))))
        assertEquals(0, WebGpuDevice.choose(listOf(gpu("0"), WebGpuDevice.Adapter(OrtHardwareDeviceType.CPU, emptyMap()))))
        assertEquals(1, WebGpuDevice.choose(listOf(gpu(null), gpu("2"))))
        assertNull(WebGpuDevice.choose(listOf(WebGpuDevice.Adapter(OrtHardwareDeviceType.CPU, emptyMap()))))
        assertNull(WebGpuDevice.choose(emptyList()))
    }

    @Test
    fun `the driver version comes from the registry entry of the same vendor and device`() {
        assertEquals("32.0.16.1656", WebGpuDevice.driverVersion(drivers, 0x10de, 0x2520))
        assertEquals("32.0.101.7088", WebGpuDevice.driverVersion(drivers, 0x8086, 0x9a60))
        assertNull(WebGpuDevice.driverVersion(drivers, 0x1002, 0x73bf))
    }

    @Test
    fun `no plugin files select the CPU with the reason, and nothing is saved`() {
        for (folder in listOf(File(dir, "missing"), pluginFolder(compiler = false))) {
            val gpu = WebGpuDevice(folder, marks, { drivers })
            assertTrue(gpu.unusable()!!.startsWith("the WebGPU plugin files are not in"), gpu.unusable())
            assertTrue(gpu.version().startsWith("webgpu: "))
            assertSame(Cpu.net, selector(gpu).open(model()))
        }
        assertFalse(File(dir, "selector").exists())
    }

    @Test
    fun `a damaged plugin file selects the CPU and removes the start mark`() {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        val gpu = WebGpuDevice(pluginFolder(), marks, { drivers })
        assertSame(Cpu.net, selector(gpu).open(model()))
        assertTrue(gpu.unusable()!!.startsWith("the WebGPU plugin does not start"), gpu.unusable())
        assertFalse(File(marks, "running/webgpu-start").exists())
    }

    /** A start of the plugin in a new process: the reason of the CPU, and the start mark during the start (null: no start). */
    private fun startPlugin(drivers: List<WebGpuDevice.DisplayDriver> = this.drivers): Pair<String, String?> {
        var text: String? = null
        val gpu = WebGpuDevice(plugin, marks, { drivers }) { text = startMark.readText(); emptyList() }
        return gpu.unusable()!! to text
    }

    // written one time: the time of the plugin file is in the key of the mark
    private val plugin by lazy { pluginFolder() }
    private val startMark get() = File(marks, "running/webgpu-start")

    @Test
    fun `one stop during the start of the plugin gives one more try, two in a row keep the CPU until a driver changes`() {
        // the app stops during the start: nothing removes the mark
        val first = assertNotNull(startPlugin().second)
        assertFalse(startMark.exists(), "a start with an answer removes the mark")
        startMark.writeText(first)
        val second = assertNotNull(startPlugin().second, "one more try")
        startMark.writeText(second)
        repeat(2) {
            val (reason, text) = startPlugin()
            assertTrue(reason.startsWith("the app stopped while the WebGPU plugin started"), reason)
            assertNull(text, "no start")
            assertTrue(startMark.isFile)
        }
        // a new display driver: the plugin starts again
        assertNotNull(startPlugin(drivers.map { it.copy(version = it.version + "1") }).second)
    }

    @Test
    fun `a good start of the plugin between two stops clears the count, and a mark of an earlier build is one stop`() {
        val first = assertNotNull(startPlugin().second)
        // an earlier build wrote only the key
        startMark.writeText(first.substringBefore("\n"))
        repeat(3) {
            assertNotNull(startPlugin().second)
            startMark.writeText(first)
        }
        startMark.writeText("")
        assertNotNull(startPlugin().second, "a damaged mark does not count")
    }

    @Test
    fun `a load Error of the plugin selects the CPU and removes the start mark`() {
        for (fault in listOf(UnsatisfiedLinkError("Can't find dependent libraries"), IllegalStateException("no devices"))) {
            val gpu = WebGpuDevice(pluginFolder(), marks, { drivers }) { throw fault }
            assertSame(Cpu.net, selector(gpu).open(model()))
            assertTrue(gpu.unusable()!!.startsWith("the WebGPU plugin does not start: ${fault.message}"), gpu.unusable())
            assertFalse(File(marks, "running/webgpu-start").exists())
            // the next start (a new process) tries the plugin again
            assertNull(WebGpuDevice(pluginFolder(), marks, { drivers }) { emptyList() }.unusable()?.takeIf { it.startsWith("the app stopped") })
        }
    }

    @Test
    fun `the property cpu does not start the plugin`() {
        val gpu = WebGpuDevice(pluginFolder(), marks, { error("no driver read") })
        assertSame(Cpu.net, selector(gpu, forced = "cpu").open(model()))
        assertFalse(File(marks, "running").exists())
    }

    @Test
    fun `Windows on x64 offers the WebGPU device and the CPU, in this order`() {
        assertTrue(WebGpuDevice.supported("Windows 11", "amd64"))
        assertFalse(WebGpuDevice.supported("Windows 11", "aarch64"))
        assertFalse(WebGpuDevice.supported("Linux", "amd64"))
        assertEquals(listOf("cpu"), OrtDevices.candidates("Linux", "amd64").map { it.id })
    }

    @Test
    fun `the plugin of the development folder starts on this PC`() {
        val folder = File("target/native/windows-x64/onnxruntime-webgpu")
        assumeTrue(System.getProperty("os.name").startsWith("Windows") && File(folder, WebGpuDevice.PLUGIN_FILE).isFile)
        val gpu = WebGpuDevice(folder, marks)
        assertNull(gpu.unusable(), gpu.unusable())
        val version = gpu.version()
        assertTrue(Regex("webgpu \\S+, .+ 0x[0-9a-f]{4}:0x[0-9a-f]{4}, driver \\S+").matches(version), version)
        assertFalse(version.endsWith("driver unknown"), version)
        assertNotNull(WebGpuDevice.windowsDisplayDrivers().firstOrNull())
    }
}
