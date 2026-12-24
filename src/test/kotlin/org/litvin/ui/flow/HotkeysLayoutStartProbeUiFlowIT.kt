package org.litvin.ui.flow

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.litvin.ui.flow.driver.WindowsKeyboard
import java.io.File
import java.util.concurrent.TimeUnit

/** B-89, step 1: starts [LayoutAtStartProbeMain] in a new JVM and prints its measurement. */
class HotkeysLayoutStartProbeUiFlowIT {
    @Test
    @Timeout(value = 3, unit = TimeUnit.MINUTES)
    fun `a JVM that starts with the Russian layout`() {
        assumeTrue(WindowsKeyboard.available, "only Windows can change the layout here")
        val java = File(System.getProperty("java.home"), "bin/java").path
        val process = ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), LayoutAtStartProbeMain::class.java.name)
            .redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        process.waitFor(2, TimeUnit.MINUTES)
        println(output.lines().filter { "LAYOUT-START" in it || "Exception" in it || "at " in it.trim().take(3) }.joinToString("\n"))
        println("LAYOUT-START exit ${process.exitValue()}")
    }
}
