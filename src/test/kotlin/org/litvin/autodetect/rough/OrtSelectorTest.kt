package org.litvin.autodetect.rough

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.FloatBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The choice of the device (B-84) with false devices: no model file and no GPU is necessary. */
class OrtSelectorTest {
    @TempDir
    lateinit var dir: File

    private val clock = AtomicLong()
    private val folder get() = File(dir, "ort")
    private val marks get() = File(folder, "running").listFiles().orEmpty()
    private val mark get() = marks.singleOrNull() ?: File(folder, "running/none")

    /** The right output of the toy model: two values for each row. */
    private fun right(input: FloatBuffer, rows: Int) = FloatArray(2 * rows) { input.get(input.position() + it) * 2 + 1 }

    /** A false device. [ms]: the time of one run; [times]: the time of each run (the last one repeats). [output]: the values. */
    private inner class Fake(
        override val id: String,
        val ms: Long = 10,
        var driver: String = "1",
        override val usesCache: Boolean = false,
        val onOpen: (File?) -> Unit = {},
        val output: (FloatBuffer, Int) -> FloatArray = ::right,
        val hardware: String? = null,
        val fault: String? = null,
        val times: List<Long>? = null,
    ) : OrtDevice {
        override fun name() = hardware
        override fun unusable() = fault
        @Volatile var opened = 0
        @Volatile var closed = 0
        var runs = 0
        override fun version() = driver
        override fun open(model: OrtModel, cache: File?): OrtNet {
            opened++
            onOpen(cache)
            return object : OrtNet {
                override fun run(input: FloatBuffer, rows: Int): List<FloatBuffer> {
                    clock.addAndGet((times?.let { it[minOf(runs, it.size - 1)] } ?: ms) * 1_000_000)
                    runs++
                    return listOf(FloatBuffer.wrap(output(input, rows)))
                }
                override fun close() { closed++ }
            }
        }
    }

    private val file by lazy { File(dir, "toy.onnx").apply { writeText("toy") } }
    private val testInput = floatArrayOf(1f, 2f, 3f, 4f)

    private fun model(reference: FloatArray? = floatArrayOf(3f, 5f, 7f, 9f), batch: Int = 2, name: String = "toy"): OrtModel {
        var m: OrtModel? = null
        m = OrtModel(name, file, "in", longArrayOf(2), batch, null, listOf("out"), limit = 0.01f, threads = 1,
            testInput = { FloatBuffer.wrap(testInput) },
            reference = { reference?.let { OrtReference.of(m!!.sha, listOf(FloatBuffer.wrap(it))) } })
        return m
    }

    private fun selector(
        gpu: OrtDevice, cpu: OrtDevice, forced: String? = null, app: String = "2.1", free: Long = 100_000_000_000L, limitMs: Long = 20_000,
        gpuAllowed: () -> Boolean = { true },
    ) = OrtSelector(listOf(gpu, cpu), folder, forced, app, { "1.32" }, { free }, limitMs, clock::get, gpuAllowed)

    private fun OrtNet.values(vararg v: Float) = run(FloatBuffer.wrap(v), v.size / 2)[0].let { b -> FloatArray(b.remaining()) { b.get(b.position() + it) } }

    private val saved get() = File(folder, "self-tests.json").readText()

    @Test
    fun `a right and fast GPU runs the model, and the next start does not test again`() {
        val gpu = Fake("gpu"); val cpu = Fake("cpu", ms = 100)
        selector(gpu, cpu).open(model()).use { net ->
            val before = gpu.runs
            assertContentEquals(floatArrayOf(21f, 41f), net.values(10f, 20f))
            assertEquals(before + 1, gpu.runs)
            assertEquals(cpu.opened, cpu.closed, "the CPU session of the self-test is closed")
        }
        val gpu2 = Fake("gpu"); val cpu2 = Fake("cpu", ms = 100)
        selector(gpu2, cpu2).open(model()).use { it.values(1f, 2f) }
        assertEquals(0, cpu2.opened)
        assertEquals(1, gpu2.runs)
    }

    @Test
    fun `a wrong GPU output with no error selects the CPU, also at the next start`() {
        // the Intel UHD case: the constant 0.5
        for (wrong in listOf<(FloatBuffer, Int) -> FloatArray>(
            { _, n -> FloatArray(2 * n) { 0.5f } },
            { x, n -> right(x, n).also { it[3 % it.size] += 0.02f } },
            { x, n -> right(x, n).also { it[0] = Float.NaN } },
            { x, n -> right(x, n).copyOf(1) },
        )) {
            folder.deleteRecursively()
            val gpu = Fake("gpu", output = wrong); val cpu = Fake("cpu", ms = 100)
            selector(gpu, cpu).open(model()).use { assertContentEquals(floatArrayOf(21f, 41f), it.values(10f, 20f)) }
            assertEquals(1, gpu.closed)
            assertFalse(mark.exists())
            val gpu2 = Fake("gpu", output = wrong)
            selector(gpu2, cpu).open(model()).use { assertContentEquals(floatArrayOf(3f, 3f), it.values(1f, 1f)) }
            assertEquals(0, gpu2.opened, "the saved self-test is used")
        }
    }

    @Test
    fun `a GPU that agrees with this CPU but not with the stored output is not used`() {
        val gpu = Fake("gpu"); val cpu = Fake("cpu", ms = 100)
        selector(gpu, cpu).open(model(floatArrayOf(3f, 5f, 7f, 8f))).close()
        assertTrue("wrong output" in saved)
    }

    @Test
    fun `a GPU that is not clearly faster is not used`() {
        for ((ms, used) in listOf(79L to true, 81L to false, 300L to false)) {
            folder.deleteRecursively()
            val gpu = Fake("gpu", ms = ms); val cpu = Fake("cpu", ms = 100)
            selector(gpu, cpu).open(model()).use { net ->
                val before = gpu.runs
                net.values(1f, 2f)
                assertEquals(used, gpu.runs > before, "$ms ms")
            }
        }
    }

    @Test
    fun `a GPU that is really slower stays on the CPU, and after 3 starts in a row the result is final`() {
        val cpu = Fake("cpu", ms = 100)
        for (start in 1..OrtSelector.SLOW_FINAL) {
            val gpu = Fake("gpu", ms = 300)
            selector(gpu, cpu).open(model()).use { net -> val n = gpu.runs; net.values(1f, 2f); assertEquals(n, gpu.runs, "start $start") }
            assertEquals(1, gpu.opened, "start $start tests again")
            assertTrue("\"slow\" : $start" in saved, saved)
            val preview = selector(Fake("gpu"), cpu).preview(listOf(model()))
            if (start < OrtSelector.SLOW_FINAL) {
                assertNotNull(preview.name, "the next start tests again: not tested yet")
                assertFalse(preview.tested)
            } else assertEquals(OrtSelector.Off.SELF_TEST, preview.off)
        }
        val gpu = Fake("gpu", ms = 300)
        selector(gpu, cpu).open(model()).use { it.values(1f, 2f) }
        assertEquals(0, gpu.opened, "final: no test until the key changes")
        assertTrue(selector(Fake("gpu"), cpu).speeds().isEmpty(), "the CPU estimate")
    }

    @Test
    fun `one slow self-test is not final, the next start tests again and uses a fast GPU`() {
        val cpu = Fake("cpu", ms = 100)
        val slow = Fake("gpu", ms = 90)
        val s = selector(slow, cpu)
        s.open(model()).close()
        s.open(model()).close()
        assertEquals(1, slow.opened, "no second test in the same process")
        assertTrue("too slow" in saved)
        val fast = Fake("gpu", ms = 30)
        selector(fast, cpu).open(model()).use { net -> val n = fast.runs; net.values(1f, 2f); assertEquals(n + 1, fast.runs) }
        assertFalse("too slow" in saved || "\"slow\"" in saved, saved)
        // a wrong output stays final at once
        folder.deleteRecursively()
        selector(Fake("gpu", output = { _, n -> FloatArray(2 * n) { 0.5f } }), cpu).open(model()).close()
        val again = Fake("gpu")
        selector(again, cpu).open(model()).close()
        assertEquals(0, again.opened)
    }

    @Test
    fun `an older saved "too slow" with no count is tested again`() {
        val cpu = Fake("cpu", ms = 100)
        selector(Fake("gpu", ms = 300), cpu).open(model()).close()
        File(folder, "self-tests.json").writeText(saved.replace(Regex(",\\s*\"slow\"\\s*:\\s*\\d+"), ""))
        assertFalse("\"slow\"" in saved)
        val fast = Fake("gpu", ms = 30)
        selector(fast, cpu).open(model()).close()
        assertEquals(1, fast.opened)
        assertTrue("\"ok\" : true" in saved, saved)
    }

    @Test
    fun `the GPU runs until they get no faster, so a GPU at a low clock is measured when it is fast`() {
        // the first run compiles; then the runs get faster (a laptop GPU that clocks up): the old 3 runs gave 70 ms
        val ramp = Fake("gpu", times = listOf(300L, 90, 80, 70, 60, 50, 40, 30, 20))
        val cpu = Fake("cpu", ms = 50)
        selector(ramp, cpu).open(model()).use { net -> val n = ramp.runs; net.values(1f, 2f); assertEquals(n + 1, ramp.runs) }
        assertTrue("20 ms, CPU 50 ms" in saved, saved)
        // a steady GPU: the counted runs end 200 ms after the best (1 + 21 runs of 10 ms); the CPU: 1 + 2 runs
        folder.deleteRecursively()
        val gpu = Fake("gpu", ms = 10); val cpu2 = Fake("cpu", ms = 100)
        selector(gpu, cpu2).open(model()).close()
        assertEquals(22, gpu.runs)
        assertEquals(3, cpu2.runs)
        // a long model keeps 1 + 3 runs
        folder.deleteRecursively()
        val long = Fake("gpu", ms = 200); val cpu3 = Fake("cpu", ms = 1000)
        selector(long, cpu3).open(model()).close()
        assertEquals(4, long.runs)
        // a GPU that gets faster all the time but stays slow ends at the time cap (1.5 s: 1 + 10 runs) on the CPU
        folder.deleteRecursively()
        val slow = Fake("gpu", times = listOf(300L, 200, 188, 176, 166, 156, 146, 137, 129, 121, 114, 107, 101))
        selector(slow, Fake("cpu", ms = 100)).open(model()).close()
        assertTrue("too slow" in saved, saved)
        assertEquals(11, slow.runs)
        // a GPU that is clearly slower (more than 2 times the CPU) ends after 1 counted run: DINOv2 on a slow GPU
        folder.deleteRecursively()
        val uhd = Fake("gpu", ms = 5000)
        selector(uhd, Fake("cpu", ms = 1000)).open(model()).close()
        assertTrue("too slow" in saved, saved)
        assertEquals(2, uhd.runs)
    }

    @Test
    fun `a GPU that does not open selects the CPU`() {
        val gpu = Fake("gpu", onOpen = { error("no driver") }); val cpu = Fake("cpu", ms = 100)
        val s = selector(gpu, cpu)
        s.open(model()).use { assertContentEquals(floatArrayOf(3f, 5f), it.values(1f, 2f)) }
        assertTrue("no driver" in saved)
        assertFalse(mark.exists())
        s.open(model()).close()
        assertEquals(1, gpu.opened)
    }

    @Test
    fun `no stored output for this model file selects the CPU and saves nothing`() {
        val gpu = Fake("gpu")
        selector(gpu, Fake("cpu", ms = 100)).open(model(reference = null)).close()
        val other = OrtModel("toy", file, "in", longArrayOf(2), 2, null, listOf("out"), 0.01f, 1,
            testInput = { FloatBuffer.wrap(testInput) }, reference = { OrtReference("another file", emptyList()) })
        selector(gpu, Fake("cpu", ms = 100)).open(other).close()
        assertEquals(0, gpu.opened)
        assertFalse(File(folder, "self-tests.json").exists())
    }

    @Test
    fun `an error or a bad output in the run changes to the CPU with the same input`() {
        for (fault in listOf<() -> FloatArray>({ error("device lost") }, { floatArrayOf(Float.NaN, 1f) }, { floatArrayOf(0.5f, 0.5f) })) {
            folder.deleteRecursively()
            var broken = false
            val gpu = Fake("gpu", output = { x, n -> if (broken) fault() else right(x, n) }); val cpu = Fake("cpu", ms = 100)
            val s = selector(gpu, cpu)
            s.open(model()).use { net ->
                assertContentEquals(floatArrayOf(3f, 5f), net.values(1f, 2f))
                assertTrue(mark.exists())
                broken = true
                assertContentEquals(floatArrayOf(7f, 9f), net.values(3f, 4f))
                assertFalse(mark.exists())
                assertEquals(1, gpu.closed)
                broken = false
                val before = gpu.runs
                assertContentEquals(floatArrayOf(11f, 13f), net.values(5f, 6f))
                assertEquals(before, gpu.runs, "the run stays on the CPU")
            }
            s.open(model()).close()
            assertEquals(1, gpu.opened, "this app start does not use the GPU again")
            assertEquals(cpu.opened, cpu.closed)
        }
    }

    /**
     * The app stops while the GPU has [models] open, and nothing removes the marks. [process]: the process in the marks
     * (this one does not exist), or null for the mark of an earlier build.
     */
    private fun stopDuringGpuWork(cpu: Fake, vararg models: OrtModel = arrayOf(model()), process: String? = "999999999 0", before: (OrtSelector) -> Unit = {}) {
        val s = selector(Fake("gpu"), cpu)
        before(s)
        val nets = models.map { m -> s.open(m).also { it.values(1f, 2f) } }
        val texts = marks.associateWith { it.readText().substringBefore("\nprocess ") }
        assertEquals(models.size, texts.size, "the GPU has the models open")
        nets.forEach { it.close() }
        assertEquals(0, marks.size, "a normal end removes the marks")
        texts.forEach { (file, key) -> file.writeText(key + process?.let { "\nprocess $it" }.orEmpty()) }
    }

    /** One run of the next start of the app: true when the GPU ran [m]. */
    private fun usesGpu(cpu: Fake, m: OrtModel = model(), gpu: Fake = Fake("gpu"), app: String = "2.1", end: Boolean = false): Boolean {
        val s = selector(gpu, cpu, app = app)
        s.open(m).use { assertContentEquals(floatArrayOf(3f, 5f), it.values(1f, 2f)) }
        assertEquals(0, marks.size)
        if (end) s.runEnded()
        return gpu.opened > 0
    }

    @Test
    fun `one stop of the app during GPU work gives the GPU one more try`() {
        val cpu = Fake("cpu", ms = 100)
        stopDuringGpuWork(cpu)
        val preview = selector(Fake("gpu"), cpu).preview(listOf(model()))
        assertEquals("gpu", preview.name)
        assertTrue(preview.tested, "the saved self-test stays")
        val opened = cpu.opened
        assertTrue(usesGpu(cpu))
        assertEquals(opened, cpu.opened, "no second self-test")
        assertTrue("\"stops\" : 1" in saved, saved)
    }

    @Test
    fun `two stops in a row keep the model on the CPU until the key changes`() {
        val cpu = Fake("cpu", ms = 100)
        stopDuringGpuWork(cpu)
        stopDuringGpuWork(cpu)
        assertEquals(OrtSelector.Off.SELF_TEST, selector(Fake("gpu"), cpu).preview(listOf(model())).off, "the preview knows it before the run")
        assertFalse(usesGpu(cpu))
        assertEquals(OrtSelector.Off.SELF_TEST, selector(Fake("gpu"), cpu).preview(listOf(model())).off)
        assertFalse(usesGpu(cpu, end = true))
        assertFalse(usesGpu(cpu), "a run on the CPU does not clear the count")
        assertFalse(usesGpu(cpu, gpu = Fake("gpu-1")), "also when the GPU has another number now")
        assertTrue(usesGpu(cpu, app = "2.2"), "a new app version tests again")
        assertTrue(usesGpu(cpu, gpu = Fake("gpu", driver = "2")), "a new driver tests again")
    }

    @Test
    fun `a complete run between two stops clears the count`() {
        val cpu = Fake("cpu", ms = 100)
        repeat(3) {
            stopDuringGpuWork(cpu)
            assertTrue(usesGpu(cpu, end = true), "stop ${it + 1}")
            assertTrue("\"stops\" : 0" in saved, saved)
        }
    }

    @Test
    fun `a good stage before the stop does not clear the count`() {
        // a driver that always stops the app in the last stage of a run must not get a new try in each run
        val cpu = Fake("cpu", ms = 100)
        repeat(2) { stopDuringGpuWork(cpu, before = { s -> s.open(model()).use { it.values(1f, 2f) } }) }
        assertFalse(usesGpu(cpu))
    }

    @Test
    fun `one stop with two open models counts one time, and the next stop with another model is the second`() {
        val cpu = Fake("cpu", ms = 100)
        stopDuringGpuWork(cpu, model(name = "detector"), model(name = "pose"))
        assertTrue(usesGpu(cpu, model(name = "detector")))
        assertTrue(usesGpu(cpu, model(name = "pose")))
        assertTrue("\"stops\" : 1" in saved, saved)
        stopDuringGpuWork(cpu, model(name = "image"))
        assertFalse(usesGpu(cpu, model(name = "image")))
        assertTrue(usesGpu(cpu, model(name = "pose")), "only the models with a mark of the last stop go to the CPU")
    }

    @Test
    fun `a wrong output after a stop is final`() {
        val cpu = Fake("cpu", ms = 100)
        stopDuringGpuWork(cpu)
        File(folder, "self-tests.json").delete()
        selector(Fake("gpu", output = { _, n -> FloatArray(2 * n) { 0.5f } }), cpu).open(model()).close()
        assertTrue("all output values are 0.5" in saved && "\"stops\" : 1" in saved, saved)
        assertFalse(usesGpu(cpu, end = true))
        assertFalse(usesGpu(cpu))
    }

    @Test
    fun `a mark of an earlier build counts as one stop, and a mark of another app version or a damaged mark does not count`() {
        val cpu = Fake("cpu", ms = 100)
        stopDuringGpuWork(cpu, process = null)
        val old = mark
        val key = old.readText()
        assertTrue(usesGpu(cpu))
        for (text in listOf(key.replace("|2.1|", "|2.0|"), "", "\nprocess ", "x\nprocess y z")) {
            old.writeText(text)
            assertTrue(usesGpu(cpu), text)
            assertTrue("\"stops\" : 1" in saved, saved)
        }
        old.writeText(key)
        assertFalse(usesGpu(cpu), "the second stop")
    }

    @Test
    fun `the saved result of one stop from an earlier build gives one more try`() {
        val cpu = Fake("cpu", ms = 100)
        stopDuringGpuWork(cpu)
        val key = mark.readText().substringBefore("\n")
        mark.delete()
        File(folder, "self-tests.json").writeText(
            """{"1|toy": {"key": "$key", "app": "2.1", "ok": false, "reason": "the app stopped while this GPU loaded or ran the model"}}""")
        assertNotNull(selector(Fake("gpu"), cpu).preview(listOf(model())).name)
        stopDuringGpuWork(cpu)
        assertFalse(usesGpu(cpu), "the second stop")
    }

    @Test
    fun `the marks stay until the count is saved, so a stop is never lost`() {
        val cpu = Fake("cpu", ms = 100)
        stopDuringGpuWork(cpu)
        val file = File(folder, "self-tests.json")
        val before = file.readText()
        // the file cannot be replaced: a folder with a file in it
        file.delete()
        File(file, "x").apply { parentFile.mkdirs() }.writeText("x")
        val gpu = Fake("gpu")
        selector(gpu, cpu).open(model()).use { assertContentEquals(floatArrayOf(3f, 5f), it.values(1f, 2f)) }
        assertEquals(0, gpu.opened, "no GPU work with a stop that is not counted")
        assertTrue(mark.exists())
        // the next start can save again
        file.deleteRecursively()
        file.writeText(before)
        assertTrue(usesGpu(cpu))
        assertTrue("\"stops\" : 1" in saved, saved)
        assertEquals(listOf("running", "self-tests.json"), folder.list()!!.sorted(), "no temporary file stays")
    }

    @Test
    fun `a stop between the save of the count and the delete of the marks counts two times, not zero times`() {
        val cpu = Fake("cpu", ms = 100)
        stopDuringGpuWork(cpu)
        val left = mark
        val text = left.readText()
        assertTrue(usesGpu(cpu))
        left.writeText(text)
        assertFalse(usesGpu(cpu))
    }

    @Test
    fun `a mark that cannot be deleted counts one time in a process`() {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"), "an open file blocks the delete only on Windows")
        val cpu = Fake("cpu", ms = 100)
        val models = listOf(model(name = "detector"), model(name = "pose"))
        stopDuringGpuWork(cpu, *models.toTypedArray())
        val open = marks.map { it.inputStream() }
        try {
            assertFalse(marks.first().delete(), "the open file blocks the delete")
            val gpu = Fake("gpu")
            val s = selector(gpu, cpu)
            for (m in models) {
                s.open(m).use { it.values(1f, 2f) }
                assertTrue("\"stops\" : 1" in saved, saved)
                assertEquals("gpu", s.preview(models).name)
            }
            assertEquals(2, gpu.opened)
            assertEquals(2, marks.size, "the marks are still there")
        } finally {
            open.forEach { it.close() }
        }
    }

    @Test
    fun `the mark of a process that still runs is not a stop`() {
        val cpu = Fake("cpu", ms = 100)
        val me = ProcessHandle.current()
        val start = me.info().startInstant().map { it.toEpochMilli() }.orElse(0)
        repeat(3) { stopDuringGpuWork(cpu, process = "${me.pid()} $start") }
        assertTrue(usesGpu(cpu))
        assertFalse("\"stops\"" in saved, saved)
        // the PID of the ended process is in use again: another start time
        stopDuringGpuWork(cpu, process = "${me.pid()} ${start - 1}")
        assertTrue(usesGpu(cpu))
        assertTrue("\"stops\" : 1" in saved, saved)
    }

    @Test
    fun `a new app version, driver or model file tests again`() {
        val cpu = Fake("cpu", ms = 100)
        fun cpuOpens(gpu: Fake, app: String = "2.1"): Int { val n = cpu.opened; selector(gpu, cpu, app = app).open(model()).close(); return cpu.opened - n }
        assertEquals(1, cpuOpens(Fake("gpu")))
        assertEquals(0, cpuOpens(Fake("gpu")))
        assertEquals(1, cpuOpens(Fake("gpu"), app = "2.2"))
        assertEquals(1, cpuOpens(Fake("gpu", driver = "2"), app = "2.2"))
        file.writeText("toy 2")
        assertEquals(1, cpuOpens(Fake("gpu", driver = "2"), app = "2.2"))
    }

    @Test
    fun `a stop does not wait for the driver, and it does not count as a crash`() {
        val driver = CountDownLatch(1); val loading = CountDownLatch(1)
        val gpu = Fake("gpu", onOpen = { loading.countDown(); driver.await() }); val cpu = Fake("cpu", ms = 100)
        assertFailsWith<InterruptedException> { selector(gpu, cpu).open(model()) { loading.count == 0L } }
        assertTrue(mark.exists(), "the driver still loads")
        driver.countDown()
        waitFor { gpu.closed == 1 && !mark.exists() }
        val gpu2 = Fake("gpu")
        selector(gpu2, cpu).open(model()).use { it.values(1f, 2f); assertTrue(gpu2.runs > 0) }
    }

    @Test
    fun `a new start during the load of a stopped run uses the GPU and keeps the cache`() {
        val driver = CountDownLatch(1); val loading = CountDownLatch(1)
        // a load fails when another load deletes its folder
        val gpu = Fake("gpu", usesCache = true, onOpen = { c -> loading.countDown(); driver.await(); check(c!!.isDirectory) { "no folder" } })
        val cpu = Fake("cpu", ms = 100)
        val s = selector(gpu, cpu)
        assertFailsWith<InterruptedException> { s.open(model()) { loading.count == 0L } }
        thread { Thread.sleep(200); driver.countDown() }
        s.open(model()).use { net ->
            assertTrue(mark.exists(), "the end of the stopped load keeps the mark of the new one")
            val n = gpu.runs
            net.values(1f, 2f)
            assertEquals(n + 1, gpu.runs)
        }
        assertFalse(mark.exists())
        assertEquals(2, gpu.closed)
    }

    @Test
    fun `a driver that does not answer selects the CPU`() {
        val driver = CountDownLatch(1)
        val gpu = Fake("gpu", onOpen = { driver.await() }); val cpu = Fake("cpu", ms = 100)
        val s = selector(gpu, cpu, limitMs = 300)
        s.open(model()).use { assertContentEquals(floatArrayOf(3f, 5f), it.values(1f, 2f)) }
        assertTrue("no answer" in saved)
        s.open(model()).close()
        assertEquals(1, gpu.opened)
        driver.countDown()
        waitFor { gpu.closed == 1 }
        assertTrue("no answer" in saved, "a late answer does not change the result")
    }

    @Test
    fun `the property selects the CPU or one GPU`() {
        val gpu = Fake("gpu"); val cpu = Fake("cpu", ms = 100)
        selector(gpu, cpu, forced = "cpu").open(model()).close()
        selector(gpu, cpu, forced = "another-gpu").open(model()).close()
        assertEquals(0, gpu.opened)
        assertFalse(folder.exists())
        selector(gpu, cpu, forced = "gpu").open(model()).close()
        assertEquals(1, gpu.opened)
    }

    @Test
    fun `a computer with no GPU device runs the CPU and writes no files`() {
        for ((os, arch) in listOf("Windows 11" to "aarch64", "Mac OS X" to "x86_64", "Linux" to "amd64")) {
            assertEquals(listOf("cpu"), OrtDevices.candidates(os, arch).map { it.id })
        }
        // B-85: Windows x64 has the WebGPU device; without the plugin files it is unusable, and the CPU runs
        assertEquals(listOf("webgpu", "cpu"), OrtDevices.candidates("Windows 11", "amd64").map { it.id })
        assertEquals(listOf("coreml", "cpu"), OrtDevices.candidates("Mac OS X", "aarch64").map { it.id })
        val cpu = Fake("cpu")
        OrtSelector(listOf(cpu), folder, null, "2.1", { error("not necessary") }).open(model()).close()
        assertEquals(1, cpu.opened)
        assertEquals(0, cpu.runs)
        assertFalse(folder.exists())
    }

    @Test
    fun `the folder of the compiled model is used again, and old versions go`() {
        val folders = ArrayList<File?>()
        val cpu = Fake("cpu", ms = 100)
        fun gpu(driver: String = "1") = Fake("gpu", driver = driver, usesCache = true, onOpen = { c -> folders += c; c?.let { File(it, "compiled").writeText("x") } })
        selector(gpu(), cpu).open(model()).close()
        selector(gpu(), cpu).open(model()).close()
        val first = assertNotNull(folders[0])
        assertEquals(first, folders[1])
        assertTrue(File(first, "compiled").isFile)
        // a folder of a load that did not end
        File(first.parentFile, "ready").delete()
        File(first, "part").writeText("x")
        selector(gpu(), cpu).open(model()).close()
        assertFalse(File(first, "part").exists())
        // a new driver
        selector(gpu("2"), cpu).open(model()).close()
        assertFalse(first.exists())
        assertTrue(assertNotNull(folders.last()).isDirectory)
    }

    @Test
    fun `low disk space gives no new folder but keeps a complete one`() {
        val folders = ArrayList<File?>()
        val cpu = Fake("cpu", ms = 100)
        fun gpu() = Fake("gpu", usesCache = true, onOpen = { folders += it })
        selector(gpu(), cpu, free = 4_000_000_000L).open(model()).close()
        assertNull(folders.last())
        selector(gpu(), cpu, free = 6_000_000_000L).open(model()).close()
        assertNotNull(folders.last())
        selector(gpu(), cpu, free = 4_000_000_000L).open(model()).close()
        assertNotNull(folders.last())
    }

    @Test
    fun `a compiled model that does not load is made again`() {
        val cpu = Fake("cpu", ms = 100)
        val gpu = Fake("gpu", usesCache = true, onOpen = { c -> val f = File(c, "compiled"); if (f.isFile) error("damaged"); f.writeText("x") })
        selector(gpu, cpu).open(model()).close()
        selector(gpu, cpu).open(model()).use { net -> val n = gpu.runs; net.values(1f, 2f); assertEquals(n + 1, gpu.runs) }
        assertEquals(3, gpu.opened)
    }

    @Test
    fun `the stored outputs are for the model files of the app`() {
        val pinned = listOf("windows", "macos").map { File("distribution/$it/native-dependencies.json").readText().lowercase() }
        for (name in listOf("dinov2", "yolox", "hrnet")) {
            val r = assertNotNull(OrtReference.stored(name), name)
            for (text in pinned) assertTrue(r.modelSha in text, "$name: run OrtReferenceMain for the new model file")
            assertTrue(r.parts.all { p -> p.values.distinct().size > 1000 && p.values.max() - p.values.min() > 0.5f }, "$name: the stored output must not be constant")
        }
    }

    @Test
    fun `the setting is read at each open, and the property wins`() {
        var allowed = false
        val gpu = Fake("gpu"); val cpu = Fake("cpu", ms = 100)
        val selector = selector(gpu, cpu, gpuAllowed = { allowed })
        selector.open(model()).use { it.values(1f, 2f) }
        assertEquals(0, gpu.opened, "the setting is off: no self-test")
        allowed = true
        selector.open(model()).use { it.values(1f, 2f) }
        assertTrue(gpu.opened > 0, "the changed setting works at the next open")
        // the property wins over the setting, in both directions
        val gpu2 = Fake("gpu"); val cpu2 = Fake("cpu", ms = 100)
        selector(gpu2, cpu2, forced = "gpu", gpuAllowed = { false }).open(model()).use { it.values(1f, 2f) }
        assertTrue(gpu2.opened > 0)
        val gpu3 = Fake("gpu")
        selector(gpu3, cpu2, forced = "cpu", gpuAllowed = { true }).open(model()).use { it.values(1f, 2f) }
        assertEquals(0, gpu3.opened)
        // a fault of the setting does not stop the run: the GPU is allowed, as by default
        val gpu4 = Fake("gpu")
        selector(gpu4, cpu2, gpuAllowed = { error("no settings") }).open(model()).use { it.values(1f, 2f) }
        assertTrue(gpu4.opened > 0)
    }

    @Test
    fun `the preview gives the GPU name from the saved self-tests and runs no self-test`() {
        val gpu = Fake("gpu", hardware = "NVIDIA GeForce RTX 3060"); val cpu = Fake("cpu", ms = 100)
        val before = selector(gpu, cpu).previewLater(listOf(model())).get(10, java.util.concurrent.TimeUnit.SECONDS)
        assertEquals("NVIDIA GeForce RTX 3060", before.name)
        assertFalse(before.tested, "not tested yet")
        assertNull(before.off)
        assertEquals(0, gpu.opened + cpu.opened, "no self-test only for the name")
        selector(gpu, cpu).open(model()).close()
        val after = selector(Fake("gpu", hardware = "NVIDIA GeForce RTX 3060"), cpu).preview(listOf(model()))
        assertEquals("NVIDIA GeForce RTX 3060", after.name)
        assertTrue(after.tested)
        // mixed results: one model on the GPU is enough for the name
        val other = OrtModel("other", file, "in", longArrayOf(2), 2, null, listOf("out"), limit = 0.01f, threads = 1, testInput = { FloatBuffer.wrap(testInput) })
        assertTrue(selector(Fake("gpu"), cpu).preview(listOf(other, model())).tested)
        // the id when the device has no name
        assertEquals("gpu", selector(Fake("gpu"), cpu).preview(listOf(model())).name)
    }

    @Test
    fun `B-85 the self-test times are saved, and the estimate gets them only from a preview, at once`() {
        val cpu = Fake("cpu", ms = 100)
        var allowed = true
        val selector = selector(Fake("gpu"), cpu, gpuAllowed = { allowed })
        assertTrue(selector.speeds().isEmpty(), "no preview yet: the CPU estimate")
        selector.open(model()).close()
        assertTrue("\"gpuMs\"" in saved && "\"cpuMs\"" in saved, saved)
        assertTrue(selector.speeds().isEmpty(), "the open does not change the estimate before a preview")
        selector.preview(listOf(model()))
        val speed = assertNotNull(selector.speeds()["toy"])
        assertEquals(0.1, speed.ratio, 1e-9)
        allowed = false
        assertTrue(selector.speeds().isEmpty(), "the setting off gives the CPU estimate at once")
        allowed = true
        assertEquals(0.1, selector.speeds().getValue("toy").ratio, 1e-9)
        // an entry of an older build has no times: no entry, so the estimate uses the careful ratio of DeviceSpeed
        File(folder, "self-tests.json").writeText(saved.replace(Regex(",\\s*\"gpuMs\"[^,]*,\\s*\"cpuMs\"\\s*:\\s*[0-9.E]+"), ""))
        val older = selector(Fake("gpu"), cpu)
        assertTrue(older.preview(listOf(model())).tested)
        assertTrue(older.speeds().isEmpty(), older.speeds().toString())
    }

    @Test
    fun `B-85 a new app version keeps the times of the earlier version for the estimate, and a CPU choice gives the CPU`() {
        val cpu = Fake("cpu", ms = 100)
        selector(Fake("gpu", ms = 20), cpu, app = "2.0").open(model()).close()
        // the next version: not tested yet, but the estimate gets the times of 2.0
        val next = selector(Fake("gpu"), cpu, app = "2.1")
        val preview = next.preview(listOf(model()))
        assertEquals("gpu", preview.name)
        assertFalse(preview.tested)
        assertTrue(next.gpuNext())
        assertEquals(0.2, next.speeds().getValue("toy").ratio, 1e-9)
        // the test of 2.1 keeps the entry of 2.0 out of the choice: it runs the self-test, and its times replace them
        next.open(model()).close()
        assertTrue("\"app\" : \"2.1\"" in saved && "\"app\" : \"2.0\"" !in saved, saved)
        assertEquals(0.2, next.speeds().getValue("toy").ratio, 1e-9, "the speeds change only at a preview")
        next.preview(listOf(model()))
        assertEquals(0.1, next.speeds().getValue("toy").ratio, 1e-9)
        // a "too slow" (also one that the next start tests again) and a wrong output: the CPU time
        folder.deleteRecursively()
        val slow = selector(Fake("gpu", ms = 90), cpu)
        slow.open(model()).close()
        val again = selector(Fake("gpu"), cpu)
        assertEquals("gpu", again.preview(listOf(model())).name, "the next start tests again")
        assertSame(OrtSelector.Speed.CPU, again.speeds()["toy"])
        folder.deleteRecursively()
        selector(Fake("gpu", output = { _, n -> FloatArray(2 * n) { 0.5f } }), cpu, app = "2.0").open(model()).close()
        val wrong = selector(Fake("gpu"), cpu, app = "2.1")
        wrong.preview(listOf(model()))
        assertSame(OrtSelector.Speed.CPU, wrong.speeds()["toy"], "the wrong output of 2.0")
        // no saved self-test at all: no entry, and the next run tests the GPU
        folder.deleteRecursively()
        val fresh = selector(Fake("gpu"), cpu)
        fresh.preview(listOf(model()))
        assertTrue(fresh.gpuNext())
        assertTrue(fresh.speeds().isEmpty())
        assertFalse(selector(Fake("gpu"), cpu, gpuAllowed = { false }).apply { preview(listOf(model())) }.gpuNext(), "the setting off")
    }

    @Test
    fun `the preview gives no GPU with a reason`() {
        val cpu = Fake("cpu", ms = 100)
        val wrong = Fake("gpu", output = { _, n -> FloatArray(2 * n) { 0.5f } })
        selector(wrong, cpu).open(model()).close()
        val tested = selector(Fake("gpu"), cpu).preview(listOf(model()))
        assertNull(tested.name)
        assertEquals(OrtSelector.Off.SELF_TEST, tested.off)
        folder.deleteRecursively()
        assertEquals(OrtSelector.Off.SETTING, selector(Fake("gpu"), cpu, gpuAllowed = { false }).preview(listOf(model())).off)
        assertEquals(OrtSelector.Off.PROPERTY, selector(Fake("gpu"), cpu, forced = "cpu").preview(listOf(model())).off)
        val noPlugin = selector(Fake("gpu", fault = "the WebGPU plugin files are not in x"), cpu).preview(listOf(model()))
        assertEquals(OrtSelector.Off.UNUSABLE, noPlugin.off)
        assertEquals("the WebGPU plugin files are not in x", noPlugin.reason)
        val none = OrtSelector(listOf(cpu), folder, null, "2.1", { error("not necessary") }).preview(listOf(model()))
        assertEquals(OrtSelector.Off.NO_GPU_DEVICE, none.off)
    }

    private fun waitFor(done: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000L
        while (!done()) { assertTrue(System.nanoTime() < end, "too long"); Thread.sleep(10) }
    }
}
