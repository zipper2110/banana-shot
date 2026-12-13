package org.litvin.autodetect

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ComputerCheckTest {
    private val gb = 1024L

    /** The lab PC: RTX 3060, 23.5 GB RAM (E312). */
    private val pc = MachineFacts("Windows", 23_900, 5_000, 400 * gb, "D:\\bananashot-lab", "NVIDIA GeForce RTX 3060", GpuKind.NVIDIA)

    /** The MacBook Air M1 with 8 GB (E321). */
    private val mac = MachineFacts("macOS", 8_192, 2_000, 100 * gb, "/Users/x", "Apple M1 GPU", GpuKind.APPLE, cpu = "Apple M1")

    @Test
    fun `the PC with the RTX 3060 is fast, measured, 1_72 h for each hour`() {
        val check = ComputerCheck.of(pc, 3_600.0)
        assertEquals(SpeedClass.FAST, check.speedClass)
        assertTrue(check.estimate.measured)
        assertEquals(1.72 * 3_600, check.runSeconds!!, 1e-6)
        assertFalse(check.belowMinimum)
    }

    @Test
    fun `the MacBook Air M1 with 8 GB is slow, measured`() {
        val check = ComputerCheck.of(mac, 1_800.0)
        assertEquals(SpeedClass.SLOW, check.speedClass)
        assertTrue(check.estimate.measured)
        assertTrue(check.ramBelowRecommended)
        assertFalse(check.ramBelowMinimum)
    }

    @Test
    fun `a type with no measurement gets the nearest measurement, marked as uncertain`() {
        assertFalse(ComputerCheck.of(pc.copy(gpu = "NVIDIA GeForce RTX 4070"), 3_600.0).estimate.measured)
        assertFalse(ComputerCheck.of(mac.copy(cpu = "Apple M2", gpu = "Apple M2 GPU"), 3_600.0).estimate.measured)
        assertFalse(ComputerCheck.of(mac.copy(totalRamMb = 16 * gb), 3_600.0).estimate.measured)
    }

    @Test
    fun `a computer with no usable GPU runs Basic Rough, and the other levels only get a warning`() {
        // A166 (the user, 2026-12-10, "Basic on any machine"): Basic Rough runs on the CPU; no block.
        val check = ComputerCheck.of(pc.copy(gpu = "Intel(R) UHD Graphics", gpuKind = GpuKind.OTHER), 3_600.0)
        assertEquals(SpeedClass.BASIC_ONLY, check.speedClass)
        assertTrue(check.tooSlow)
        assertFalse(check.belowMinimum)
        assertFalse(check.estimate.measured)
        assertTrue(check.rough.measured)
        assertEquals(ComputerCheck.CPU_ROUGH.hoursPerHour * 3_600, check.roughSeconds!!, 1e-6)
        // Too little RAM is still below the minimum.
        assertTrue(ComputerCheck.of(pc.copy(totalRamMb = 6 * gb, gpuKind = GpuKind.NONE, gpu = null), 3_600.0).belowMinimum)
    }

    @Test
    fun `the Basic Rough time is measured on the PC and on the CPU only`() {
        assertEquals(ComputerCheck.PC_RTX_3060_ROUGH.hoursPerHour * 1_800, ComputerCheck.of(pc, 1_800.0).roughSeconds!!, 1e-6)
        assertTrue(ComputerCheck.of(pc, 1_800.0).rough.measured)
        assertFalse(ComputerCheck.of(mac, 1_800.0).rough.measured)       // the Mac: no measurement; the CPU time as the limit
        assertTrue(ComputerCheck.PC_RTX_3060_ROUGH.hoursPerHour < ComputerCheck.CPU_ROUGH.hoursPerHour)
        assertTrue(ComputerCheck.CPU_ROUGH.hoursPerHour < 1.0)                // less than the video length (A166)
    }

    @Test
    fun `less than 8 GB RAM or too little disk is below the minimum`() {
        assertTrue(ComputerCheck.of(pc.copy(totalRamMb = 6 * gb), 3_600.0).belowMinimum)
        // A computer with 8 GB that reports a little less is not below the minimum.
        assertFalse(ComputerCheck.of(pc.copy(totalRamMb = 7_800), 3_600.0).ramBelowMinimum)
        // 2 h of video need 2 x 1853 + 1024 MB = 4730 MB.
        val small = ComputerCheck.of(pc.copy(freeDiskMb = 4_000), 7_200.0)
        assertEquals(4_730L, small.diskNeedMb)
        assertTrue(small.diskTooSmall)
        assertTrue(small.belowMinimum)
        assertFalse(ComputerCheck.of(pc.copy(freeDiskMb = 5_000), 7_200.0).belowMinimum)
    }

    @Test
    fun `the class limits are 2, 4 and 10 hours for each hour of video`() {
        fun cls(h: Double) = ComputerCheck(pc, SpeedEstimate(ComputerCheck.PC_RTX_3060, h, true), 3_600.0).speedClass
        assertEquals(SpeedClass.FAST, cls(2.0))
        assertEquals(SpeedClass.MEDIUM, cls(2.1))
        assertEquals(SpeedClass.MEDIUM, cls(4.0))
        assertEquals(SpeedClass.SLOW, cls(4.1))
        assertEquals(SpeedClass.SLOW, cls(10.0))
        assertEquals(SpeedClass.BASIC_ONLY, cls(10.1))
    }

    @Test
    fun `no range gives no run time and no disk need`() {
        val check = ComputerCheck.of(pc, null)
        assertNull(check.runSeconds)
        assertNull(check.diskNeedMb)
        assertFalse(check.diskTooSmall)
    }

    @Test
    fun `the available memory of a Mac is the free and the inactive pages of vm_stat`() {
        val vmStat = """
            Mach Virtual Memory Statistics: (page size of 16384 bytes)
            Pages free:                               12800.
            Pages active:                            200000.
            Pages inactive:                           51200.
            Pages speculative:                         3000.
        """.trimIndent()
        assertEquals((12_800L + 51_200L) * 16_384 / (1024 * 1024), SystemFacts.macAvailableMb(vmStat))
        assertNull(SystemFacts.macAvailableMb("no data"))
    }

    @Test
    fun `the available memory of Linux is MemAvailable`() {
        assertEquals(4_000L, SystemFacts.linuxAvailableMb("MemTotal: 16000000 kB\nMemAvailable:    4096000 kB\n"))
    }

    @Test
    fun `a line of nvidia-smi gives the GPU load`() {
        assertEquals(0.37, SystemLoad.parseGpuLine("37")!!, 1e-9)
        assertEquals(1.0, SystemLoad.parseGpuLine(" 100 ")!!, 1e-9)
        assertNull(SystemLoad.parseGpuLine("[N/A]"))
    }

    @Test
    fun `the CPU name comes from the registry on Windows and from cpuinfo on Linux (A197)`() {
        val reg = "\r\nHKEY_LOCAL_MACHINE\\HARDWARE\\DESCRIPTION\\System\\CentralProcessor\\0\r\n" +
            "    ProcessorNameString    REG_SZ    11th Gen Intel(R) Core(TM) i7-11800H @ 2.30GHz\r\n\r\n"
        assertEquals("11th Gen Intel(R) Core(TM) i7-11800H @ 2.30GHz", SystemFacts.windowsCpuName(reg))
        assertNull(SystemFacts.windowsCpuName("ERROR: The system was unable to find the specified registry key or value."))
        val cpuinfo = "processor\t: 0\nvendor_id\t: AuthenticAMD\nmodel name\t: AMD Ryzen 7 5800X 8-Core Processor\nprocessor\t: 1\n"
        assertEquals("AMD Ryzen 7 5800X 8-Core Processor", SystemFacts.linuxCpuName(cpuinfo))
    }
}
