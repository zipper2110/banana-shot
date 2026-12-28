package org.litvin.autodetect.rough

import com.sun.jna.Platform
import com.sun.jna.platform.win32.Kernel32Util
import com.sun.jna.platform.win32.WinNT
import io.github.oshai.kotlinlogging.KotlinLogging

/**
 * The real count of the processor cores of this computer, only for the time estimate ([OnnxRoughRunner]). The count of the
 * threads stays with the rule of [RoughImage.cores] (half of the logical processors). A computer with no SMT has as many
 * cores as logical processors: with the half, the estimate of an 8-core computer was 2 times too long.
 */
object ProcessorCores {
    private val logger = KotlinLogging.logger {}

    /** The cores that Windows tells (`GetLogicalProcessorInformationEx`), or null: another system, or the read failed. */
    fun count(): Int? = count(Platform.isWindows()) {
        Kernel32Util.getLogicalProcessorInformationEx(WinNT.LOGICAL_PROCESSOR_RELATIONSHIP.RelationProcessorCore).size
    }

    internal fun count(windows: Boolean, read: () -> Int): Int? {
        if (!windows) return null
        return try {
            read().takeIf { it > 0 }
        } catch (e: Exception) {
            logger.warn(e) { "The count of the cores is not known" }
            null
        } catch (e: LinkageError) {
            logger.warn(e) { "The count of the cores is not known" }
            null
        }
    }
}
