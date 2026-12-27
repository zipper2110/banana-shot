package org.litvin.export

import org.litvin.media.SourceFile
import org.litvin.media.SourceFileInfo
import org.litvin.media.SourcePicture
import org.litvin.media.SourceSound
import kotlin.test.Test
import kotlin.test.assertEquals

/** B-100: the export makes the files of one project equal only when their frame rate or sound is different. */
class SourceMixTest {
    private fun file(name: String, rate: String = "50/1", sound: SourceSound? = SourceSound("aac", 48_000, 2)) =
        SourceFileInfo(SourceFile(name), SourcePicture("hevc", 3840, 2160, rate, "yuv420p10le"), sound)

    @Test
    fun `equal files have no mix`() {
        assertEquals(SourceMix.NONE, SourceMix.of(listOf(file("a"), file("b"), null)))
        assertEquals(SourceMix.NONE, SourceMix.of(listOf(file("a", sound = null), file("b", sound = null))))
    }

    @Test
    fun `a different frame rate gives the highest frame rate`() {
        assertEquals(
            SourceMix(frameRate = ExportFrameRate("50/1", 50.0), sampleRate = 48_000),
            SourceMix.of(listOf(file("a", "30000/1001"), file("b"), file("c"))),
        )
    }

    @Test
    fun `a different sound gives one sound rate and the files with no sound`() {
        val mono = SourceSound("aac", 48_000, 1)
        val slow = SourceSound("aac", 44_100, 2)
        assertEquals(SourceMix(sampleRate = 48_000), SourceMix.of(listOf(file("a"), file("b", sound = mono))))
        assertEquals(SourceMix(sampleRate = 48_000), SourceMix.of(listOf(file("a", sound = slow), file("b"))))
        assertEquals(
            SourceMix(sampleRate = 44_100, silentFiles = setOf("a")),
            SourceMix.of(listOf(file("a", sound = null), file("b", sound = slow))),
        )
    }

    @Test
    fun `the source has the highest frame rate and bitrate only when the frame rates are different`() {
        fun info(rate: String, bits: Long) =
            ExportSourceInfo(frameRate = ExportFrameRates.parse(rate), bitrate = ExportSourceBitrate(bits))
        val low = info("30000/1001", 40_000_000)
        val high = info("50/1", 90_000_000)

        assertEquals(high, ExportSourceProbe.combine(listOf(low, high)))
        assertEquals(low, ExportSourceProbe.combine(listOf(low, low.copy(bitrate = high.bitrate))))
        assertEquals(low, ExportSourceProbe.combine(listOf(low, ExportSourceInfo.UNKNOWN)))
    }
}
