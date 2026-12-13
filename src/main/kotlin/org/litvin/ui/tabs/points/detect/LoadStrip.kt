package org.litvin.ui.tabs.points.detect

import org.litvin.i18n.tr
import org.litvin.autodetect.LoadSample
import org.litvin.autodetect.SystemLoad
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiKit
import java.awt.Color
import java.awt.Dimension
import java.awt.EventQueue
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.geom.Path2D
import java.util.Locale
import javax.swing.JPanel

/** The texts of the load strip (A148). */
internal object LoadTexts {
    val CPU get() = tr("detect.load.cpu")
    val RAM get() = tr("detect.cc.ram")
    val GPU get() = tr("detect.cc.gpu")
    const val NO_VALUE = "-"

    fun percent(part: Double?) = part?.let { tr("detect.load.percent", "n" to (it * 100).toInt().toString()) } ?: NO_VALUE

    fun ram(used: Long?, total: Long?) = if (used == null || total == null) NO_VALUE else tr(
        "detect.load.ram",
        "used" to String.format(Locale.ROOT, "%.1f", used / 1024.0),
        "total" to String.format(Locale.ROOT, "%.1f", total / 1024.0),
    )
}

/**
 * The live load of the computer on the progress step of the detection wizard (A148; the user, 2026-12-09, item 8): CPU,
 * RAM and GPU, each with its value and a line of the last [HISTORY] samples (2 min at one sample each 2 s). The strip
 * samples only while it is shown (addNotify, removeNotify). With no GPU value (a Mac, no NVIDIA GPU) the GPU part does
 * not show.
 *
 * Component ID: detect-load.
 */
internal class LoadStrip(private val sampler: ((LoadSample) -> Unit) -> SystemLoad? = { SystemLoad(onSample = it) }) : JPanel(null) {
    private val cpu = ArrayDeque<Double>()
    private val ram = ArrayDeque<Double>()
    private val gpu = ArrayDeque<Double>()
    private var last: LoadSample? = null
    private var load: SystemLoad? = null

    init {
        name = "detect-load"
        isOpaque = false
    }

    override fun getPreferredSize() = Dimension(ComputerCheckPanel.WIDTH_PX, 44)
    override fun getMaximumSize() = Dimension(Int.MAX_VALUE, 44)

    override fun addNotify() {
        super.addNotify()
        if (load == null) load = sampler { s -> EventQueue.invokeLater { add(s) } }?.also { it.start() }
    }

    override fun removeNotify() {
        load?.stop()
        load = null
        super.removeNotify()
    }

    /** Adds a sample (the sampler calls it on the EDT; tests call it). */
    internal fun add(s: LoadSample) {
        last = s
        fun push(q: ArrayDeque<Double>, v: Double?) {
            if (v == null) return
            q.addLast(v.coerceIn(0.0, 1.0))
            while (q.size > HISTORY) q.removeFirst()
        }
        push(cpu, s.cpu)
        push(ram, if (s.ramUsedMb != null && s.ramTotalMb != null && s.ramTotalMb > 0) s.ramUsedMb.toDouble() / s.ramTotalMb else null)
        push(gpu, s.gpu)
        getAccessibleContext().accessibleName = listOf(
            "${LoadTexts.CPU} ${LoadTexts.percent(s.cpu)}", "${LoadTexts.RAM} ${LoadTexts.ram(s.ramUsedMb, s.ramTotalMb)}",
        ).plus(if (s.gpu != null) listOf("${LoadTexts.GPU} ${LoadTexts.percent(s.gpu)}") else emptyList()).joinToString(", ")
        repaint()
    }

    override fun paintComponent(g: Graphics) {
        val s = last ?: return
        val g2 = UiKit.smooth(g)
        try {
            val parts = buildList {
                add(Triple(LoadTexts.CPU, LoadTexts.percent(s.cpu), cpu))
                add(Triple(LoadTexts.RAM, LoadTexts.ram(s.ramUsedMb, s.ramTotalMb), ram))
                if (gpu.isNotEmpty()) add(Triple(LoadTexts.GPU, LoadTexts.percent(s.gpu), gpu))
            }
            val gap = 12
            val w = (width - gap * (parts.size - 1)) / parts.size
            parts.forEachIndexed { i, (label, value, q) -> paintPart(g2, i * (w + gap), w, label, value, q) }
        } finally {
            g2.dispose()
        }
    }

    private fun paintPart(g2: Graphics2D, x: Int, w: Int, label: String, value: String, q: ArrayDeque<Double>) {
        val h = height
        UiKit.paintBox(g2, x, 0, w - 1, h - 1, 8, Palette.CARD, Palette.LINE)
        val lf = UiKit.font(11.5f, UiKit.Weight.SEMIBOLD)
        val vf = UiKit.font(13f)
        UiKit.drawText(g2, label, lf, Palette.FG_2, (x + 10).toFloat(), 4f, 18f)
        UiKit.drawText(g2, value, vf, Palette.FG, (x + 10).toFloat(), 21f, 18f)
        // the line of the last samples, on the right half of the part
        val gx = x + w / 2
        val gw = w / 2 - 10
        val gy = 8
        val gh = h - 16
        if (q.size >= 2 && gw > 10) {
            val path = Path2D.Double()
            val area = Path2D.Double()
            q.forEachIndexed { i, v ->
                val px = gx + gw * (i + HISTORY - q.size) / (HISTORY - 1.0)
                val py = gy + gh * (1 - v)
                if (i == 0) {
                    path.moveTo(px, py)
                    area.moveTo(px, (gy + gh).toDouble())
                    area.lineTo(px, py)
                } else {
                    path.lineTo(px, py)
                    area.lineTo(px, py)
                }
            }
            area.lineTo((gx + gw).toDouble(), (gy + gh).toDouble())
            area.closePath()
            val color = color(q.last())
            g2.color = Palette.LIME_TINT
            g2.fill(area)
            g2.color = color
            g2.draw(path)
        }
    }

    private fun color(v: Double): Color = if (v >= HIGH) Palette.YELLOW else Palette.LIME

    companion object {
        /** The samples on the line: 2 min at one sample each 2 s. */
        const val HISTORY = 60

        /** A load from this value shows yellow. */
        const val HIGH = 0.9
    }
}
