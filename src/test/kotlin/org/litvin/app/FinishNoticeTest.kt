package org.litvin.app

import org.litvin.autodetect.DetectState
import org.litvin.export.RenderFailReason
import org.litvin.export.RenderRunResult
import java.awt.EventQueue
import kotlin.test.Test
import kotlin.test.assertEquals

class FinishNoticeTest {
    private val shown = mutableListOf<Boolean>()
    private var active = false
    private val notice = FinishNotice(appIsActive = { active }, show = { _, failed -> shown += failed })

    private fun failures(): List<Boolean> {
        EventQueue.invokeAndWait {}
        return shown.toList()
    }

    @Test
    fun `an export that ends in the background gives a notice`() {
        notice.onExport(RenderRunResult.Completed(1_000, 1_000))
        notice.onExport(RenderRunResult.Failed(RenderFailReason.FFMPEG_EXIT))
        notice.onExport(RenderRunResult.Canceled)
        assertEquals(listOf(false, true), failures())
    }

    @Test
    fun `an active app gives no notice`() {
        active = true
        notice.onExport(RenderRunResult.Completed(1_000, 1_000))
        assertEquals(emptyList(), failures())
    }

    @Test
    fun `a detection that did not run gives no notice`() {
        notice.onDetect(DetectState.Idle)
        assertEquals(emptyList(), failures())
    }
}
