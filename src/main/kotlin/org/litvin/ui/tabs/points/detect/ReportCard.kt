package org.litvin.ui.tabs.points.detect

import org.kordamp.ikonli.material2.Material2OutlinedMZ
import org.litvin.i18n.tr
import org.litvin.ui.commons.HeightForWidth
import org.litvin.ui.commons.heightAtWidth
import java.awt.BorderLayout
import javax.swing.JComponent
import javax.swing.JPanel

/**
 * B-87 (the author, 2026-12-27): the card of the failed page that asks for a report. It has the photo of the author, the
 * reason and "Send a report" ([onSend]). After the server has a report of this failure ([source], see
 * [PoorDetectionAsk.sent]), the card says thank you and has no button. The report can come from the button or from the
 * window that opens after failures in a row, so the card listens while it is in a window.
 */
internal class ReportCard(private val source: Any, private val onSend: () -> Unit) : JPanel(BorderLayout()), HeightForWidth {
    private var thanks = PoorDetectionAsk.isSent(source)
    private var box = box()
    private var stopListening: () -> Unit = {}

    init {
        name = "$ID-card"
        isOpaque = false
        add(box)
    }

    private fun box(): NextBox =
        if (thanks) NextBox(null, tr("detect.wiz.report.thanks"), null, emptyList(), id = ID)
        else NextBox(null, tr("detect.wiz.report.title"), tr("detect.wiz.report.text"),
            listOf<JComponent>(bigButton(tr("detect.wiz.sendReport"), "detect-send-report", Material2OutlinedMZ.MAIL_OUTLINE, tip = tr("detect.wiz.sendReport.tip")) { onSend() }),
            id = ID)

    private fun sync() {
        val sent = PoorDetectionAsk.isSent(source)
        if (sent == thanks) return
        thanks = sent
        remove(box)
        box = box()
        add(box)
        revalidate()
        repaint()
    }

    override fun addNotify() {
        super.addNotify()
        stopListening()
        stopListening = PoorDetectionAsk.onSent(::sync)
        sync()
    }

    override fun removeNotify() {
        stopListening()
        stopListening = {}
        super.removeNotify()
    }

    override fun heightForWidth(width: Int): Int = heightAtWidth(box, width)

    companion object {
        const val ID = "detect-report"
    }
}
