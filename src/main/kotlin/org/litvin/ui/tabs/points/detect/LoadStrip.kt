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

    // Option B (.load of the Detection step): one tile under the other, 10 px apart; no sample yet: no height
    private val count get() = if (last == null) 0 else if (gpu.isNotEmpty()) 3 else 2
    private val stripHeight get() = if (count == 0) 0 else count * TILE + (count - 1) * TILE_GAP

    override fun getPreferredSize() = Dimension(ComputerCheckPanel.WIDTH_PX, stripHeight)
    override fun getMaximumSize() = Dimension(Int.MAX_VALUE, stripHeight)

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
        val first = last == null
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
        if (first) revalidate()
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
            parts.forEachIndexed { i, (label, value, q) -> paintTile(g2, i * (TILE + TILE_GAP), label, value, q) }
        } finally {
            g2.dispose()
        }
    }

    /**
     * .ltile: --inset, --line, radius 10, padding 10 14; the name (10.5 px, 700, .1em, upper case, --fg-3) over the
     * value (15 px, 650), and the line of the last samples (110 x 32 px) at the right: a 12 % lime area and a 1.6 px line.
     */
    private fun paintTile(g2: Graphics2D, y: Int, label: String, value: String, q: ArrayDeque<Double>) {
        UiKit.paintBox(g2, 0, y, width - 1, TILE - 1, 10, Palette.INSET, Palette.LINE)
        val lf = UiKit.trackedFont(10.5f, 0.1, UiKit.Weight.BOLD)
        val vf = UiKit.font(15f, UiKit.Weight.SEMIBOLD)
        val textTop = y + (TILE - 37) / 2f
        UiKit.drawText(g2, org.litvin.i18n.DisplayFormats.upper(label), lf, Palette.FG_3, 15f, textTop, 15f)
        UiKit.drawText(g2, value, vf, Palette.FG, 15f, textTop + 15f, 22f)
        val gw = SPARK_W
        val gx = width - 15 - gw
        val gh = SPARK_H
        val gy = y + (TILE - gh) / 2
        if (q.size >= 2) {
            val path = Path2D.Double()
            val area = Path2D.Double()
            q.forEachIndexed { i, v ->
                val px = gx + gw * (i + HISTORY - q.size) / (HISTORY - 1.0)
                // the path of the mockup: h - v * h + 1 in a 32 px box with h = 30
                val py = gy + (gh - 2) * (1 - v) + 1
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
            g2.color = Palette.withAlpha(color, 31)
            g2.fill(area)
            g2.color = color
            g2.stroke = java.awt.BasicStroke(1.6f, java.awt.BasicStroke.CAP_BUTT, java.awt.BasicStroke.JOIN_ROUND)
            g2.draw(path)
        }
    }

    private fun color(v: Double): Color = if (v >= HIGH) Palette.YELLOW else Palette.LIME

    companion object {
        /** The height of a tile (10 + 37 + 10, and the border), the gap between the tiles, and the line of the samples. */
        const val TILE = 59
        const val TILE_GAP = 10
        const val SPARK_W = 110
        const val SPARK_H = 32

        /** The samples on the line: 2 min at one sample each 2 s. */
        const val HISTORY = 60

        /** A load from this value shows yellow. */
        const val HIGH = 0.9
    }
}
