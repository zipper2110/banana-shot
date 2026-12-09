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
    fun `a computer with no usable GPU is below the minimum`() {
        val check = ComputerCheck.of(pc.copy(gpu = "Intel(R) UHD Graphics", gpuKind = GpuKind.OTHER), 3_600.0)
        assertEquals(SpeedClass.BELOW_MINIMUM, check.speedClass)
        assertTrue(check.tooSlow)
        assertFalse(check.estimate.measured)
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
        assertEquals(SpeedClass.BELOW_MINIMUM, cls(10.1))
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
}
