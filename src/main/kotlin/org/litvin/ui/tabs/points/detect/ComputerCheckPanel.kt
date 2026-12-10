package org.litvin.ui.tabs.points.detect

import org.litvin.autodetect.ComputerCheck
import org.litvin.autodetect.ComputerProbe
import org.litvin.autodetect.GpuKind
import org.litvin.autodetect.MachineFacts
import org.litvin.autodetect.SpeedClass
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiKit
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Dimension
import java.awt.EventQueue
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.geom.Path2D
import java.io.File
import java.util.Locale
import javax.swing.BoxLayout
import javax.swing.JComponent
import javax.swing.JPanel
import kotlin.concurrent.thread
import kotlin.math.ln

/** The texts of the computer check (A148). */
internal object ComputerCheckTexts {
    const val TITLE = "Your computer"
    const val CHECKING = "Checking the computer..."
    const val PROCEED_ANYWAY = "Proceed anyway"
    const val NOT_SUPPORTED = "This computer is below the minimum. The detection is not supported on it."
    const val RAM = "RAM"
    const val DISK = "Disk"
    const val GPU = "GPU"
    const val UNKNOWN = "not known"

    fun className(c: SpeedClass) = when (c) {
        SpeedClass.FAST -> "Fast"
        SpeedClass.MEDIUM -> "Medium"
        SpeedClass.SLOW -> "Slow"
        SpeedClass.BASIC_ONLY -> "Basic only"
        SpeedClass.BELOW_MINIMUM -> "Below the minimum"
    }

    /** The scale under the class: the run hours for each hour of video. */
    fun scaleLabel(c: SpeedClass) = when (c) {
        SpeedClass.FAST -> "Fast: up to 2 h"
        SpeedClass.MEDIUM -> "Medium: up to 4 h"
        SpeedClass.SLOW -> "Slow: up to 10 h"
        SpeedClass.BASIC_ONLY -> "Basic only: over 10 h"
        SpeedClass.BELOW_MINIMUM -> "Below the minimum"
    }

    const val SCALE_NOTE = "Run time for each hour of video"

    /** A166: the levels that need the ball stages; their time is the full run. */
    const val OTHER_LEVELS = "Precise, Medium and Advanced"

    /** A166: the first line of the class [SpeedClass.BASIC_ONLY]. */
    const val BASIC_ONLY_NOTE = "Basic Rough runs on this computer. The other levels take many hours."

    fun perHour(hours: Double) = "about ${hours(hours)} for each hour of video"

    /** A166: the time of a Basic Rough run of the range. */
    fun rough(check: ComputerCheck): String {
        val run = check.roughSeconds ?: return "Basic Rough: ${perHour(check.rough.hoursPerHour)}."
        val range = DetectTexts.duration((check.rangeSeconds ?: 0.0).toLong())
        return "Basic Rough: ${about(run)} for $range of video."
    }

    /** The time of a full run of the range: the levels Precise, Medium and Advanced (A166). */
    fun estimate(check: ComputerCheck): String {
        val run = check.runSeconds ?: return "$OTHER_LEVELS: ${perHour(check.estimate.hoursPerHour)}."
        // A computer that is too slow and has no measurement: only the lower limit is known.
        if (check.tooSlow && !check.estimate.measured) {
            return "$OTHER_LEVELS: more than ${hours((check.rangeSeconds ?: 0.0) / 3600.0 * ComputerCheck.SLOW_MAX_H)}."
        }
        return "$OTHER_LEVELS: ${about(run)}."
    }

    fun basis(check: ComputerCheck) = if (check.speedClass == SpeedClass.BASIC_ONLY && check.rough.measured) {
        // A166: the full run is not measured on the CPU, but Basic Rough is.
        "Basic Rough measured on a ${check.rough.speed.name}."
    } else if (check.estimate.measured) {
        "Measured on a ${check.estimate.speed.name}."
    } else {
        "Not measured on this type of computer. The real time can be very different."
    }

    /** The reasons of the class "below the minimum", one line each. */
    fun reasons(check: ComputerCheck): List<String> = buildList {
        if (check.ramBelowMinimum) add("The RAM is ${gb(check.facts.totalRamMb)}. The minimum is ${ComputerCheck.MIN_RAM_GB} GB.")
        if (check.diskTooSmall) add("The free disk space is ${gb(check.facts.freeDiskMb)}. The run needs ${gb(check.diskNeedMb)}.")
        // A166: a slow computer (also one with no usable GPU) is not below the minimum: Basic Rough runs on it.
    }

    fun ramValue(f: MachineFacts) = when {
        f.totalRamMb == null -> UNKNOWN
        f.freeRamMb == null -> gb(f.totalRamMb)
        else -> "${gb(f.totalRamMb)}, ${gb(f.freeRamMb)} free now"
    }

    fun ramNote(check: ComputerCheck) = when {
        check.facts.totalRamMb == null -> ""
        check.ramBelowMinimum -> "Minimum ${ComputerCheck.MIN_RAM_GB} GB"
        check.ramBelowRecommended -> "Recommended ${ComputerCheck.RECOMMENDED_RAM_GB} GB: the steps run one after another"
        else -> "Recommended ${ComputerCheck.RECOMMENDED_RAM_GB} GB"
    }

    fun diskValue(check: ComputerCheck): String {
        val free = check.facts.freeDiskMb ?: return UNKNOWN
        val drive = check.facts.diskPath?.let(::drive)?.let { " on $it" }.orEmpty()   // a Windows drive only
        return "${gb(free)} free$drive"
    }

    fun diskNote(check: ComputerCheck) = check.diskNeedMb?.let { "The run needs ${gb(it)}" }
        ?: "About ${gb(ComputerCheck.DISK_MB_PER_HOUR.toLong())} for each hour of video"

    fun gpuValue(f: MachineFacts) = when (f.gpuKind) {
        GpuKind.NVIDIA, GpuKind.APPLE -> f.gpu ?: UNKNOWN
        GpuKind.OTHER -> "No usable GPU (${f.gpu})"
        GpuKind.NONE -> "No usable GPU"
    }

    fun gpuNote(f: MachineFacts) = when (f.gpuKind) {
        GpuKind.NVIDIA -> "The detection uses CUDA"
        GpuKind.APPLE -> "The detection uses Metal"
        GpuKind.OTHER, GpuKind.NONE -> "The detection uses the CPU"
    }

    fun gb(mb: Long?): String = if (mb == null) UNKNOWN else if (mb >= 100 * 1024) "${(mb + 512) / 1024} GB" else
        String.format(Locale.ROOT, "%.1f GB", mb / 1024.0)

    /** "about 2 h 35 min": rounded to 5 min (an estimate is not exact). */
    fun about(seconds: Double): String {
        val min = ((seconds / 60.0 / 5.0).let { kotlin.math.ceil(it) } * 5).toLong().coerceAtLeast(5)
        return if (min < 60) "about $min min" else "about ${min / 60} h ${(min % 60).toString().padStart(2, '0')} min"
    }

    fun hours(h: Double): String = if (h < 10) String.format(Locale.ROOT, "%.1f h", h) else "${h.toInt()} h"

    /** "D:\" of a Windows path; null for another path. */
    private fun drive(path: String): String? = Regex("^[A-Za-z]:\\\\").find(path)?.value
}

/**
 * The computer check of step 1 of the detection wizard (A148; the user, 2026-12-09, items 2 and 13): the class of the
 * computer on a scale (below the minimum, slow, medium, fast), the estimated run time of the selected range, and one row
 * each for the RAM, the free disk space and the GPU. DetectWizard places [component]; with [ComputerCheck.belowMinimum]
 * it shows [ComputerCheckTexts.PROCEED_ANYWAY] in place of "Next".
 *
 * The probe runs once, on a thread of its own (it starts nvidia-smi or sysctl). [onResult] then gets the check on the
 * EDT. [setRangeSeconds] changes the range of the estimate.
 *
 * Component IDs: detect-computer-check, detect-check-class, detect-check-ram, detect-check-disk, detect-check-gpu.
 */
internal class ComputerCheckPanel(
    private val workRoot: File?,
    rangeSeconds: Double?,
    private val probe: ComputerProbe = ComputerProbe.system(),
    probeNow: Boolean = true,
) {
    private var range: Double? = rangeSeconds
    private var facts: MachineFacts? = null

    /** The check, or null while the probe runs. */
    var check: ComputerCheck? = null
        private set

    /** True when the check is done and the computer is below the minimum ("Proceed anyway"). False while the probe runs. */
    val belowMinimum: Boolean get() = check?.belowMinimum == true

    /** Gets the check on the EDT when the probe ends, and after each [setRangeSeconds]. */
    var onResult: ((ComputerCheck) -> Unit)? = null

    private val classCard = ClassCard().apply { name = "detect-check-class" }
    private val ram = MeterRow(ComputerCheckTexts.RAM).apply { name = "detect-check-ram" }
    private val disk = MeterRow(ComputerCheckTexts.DISK).apply { name = "detect-check-disk" }
    private val gpu = MeterRow(ComputerCheckTexts.GPU).apply { name = "detect-check-gpu" }

    val component: JComponent = JPanel().apply {
        name = "detect-computer-check"
        isOpaque = false
        layout = BoxLayout(this, BoxLayout.Y_AXIS)
        add(classCard)
        add(ram)
        add(disk)
        add(gpu)
    }

    init {
        if (probeNow) {
            thread(name = "computer-check", isDaemon = true) {
                val f = runCatching { probe.facts(workRoot) }.getOrElse {
                    MachineFacts("", null, null, null, null, null, GpuKind.NONE)
                }
                EventQueue.invokeLater { show(f) }
            }
        }
    }

    /** Shows [f] (the probe calls it; tests call it with fixed facts). */
    internal fun show(f: MachineFacts) {
        facts = f
        render()
    }

    fun setRangeSeconds(seconds: Double?) {
        range = seconds
        if (facts != null) render()
    }

    private fun render() {
        val c = ComputerCheck.of(facts ?: return, range)
        check = c
        classCard.check = c
        val f = c.facts
        val total = f.totalRamMb
        ram.set(
            ComputerCheckTexts.ramValue(f), ComputerCheckTexts.ramNote(c),
            when {
                total == null -> Level.UNKNOWN
                c.ramBelowMinimum -> Level.BAD
                c.ramBelowRecommended -> Level.WARN
                else -> Level.OK
            },
            bar = total?.let {
                val scale = maxOf(32 * 1024.0, it * 1.1)
                Bar(it / scale, f.freeRamMb?.let { free -> free / scale },
                    listOf(ComputerCheck.MIN_RAM_GB * 1024 / scale to "${ComputerCheck.MIN_RAM_GB}", ComputerCheck.RECOMMENDED_RAM_GB * 1024 / scale to "${ComputerCheck.RECOMMENDED_RAM_GB}"))
            },
        )
        val need = c.diskNeedMb
        val free = f.freeDiskMb
        disk.set(
            ComputerCheckTexts.diskValue(c), ComputerCheckTexts.diskNote(c),
            when {
                free == null -> Level.UNKNOWN
                c.diskTooSmall -> Level.BAD
                else -> Level.OK
            },
            bar = if (free != null && need != null) Bar((need.toDouble() / free).coerceAtMost(1.0), null, emptyList()) else null,
        )
        gpu.set(
            ComputerCheckTexts.gpuValue(f), ComputerCheckTexts.gpuNote(f),
            gpuLevel(f),
            bar = null,
        )
        component.revalidate()
        component.repaint()
        onResult?.invoke(c)
    }

    internal enum class Level { OK, WARN, BAD, UNKNOWN }

    /** A bar: [fill] and [inner] (a lighter part from the left, for example the free RAM) are 0 to 1; [ticks] mark limits. */
    internal data class Bar(val fill: Double, val inner: Double?, val ticks: List<Pair<Double, String>>)

    /** The class of the computer: its name, the estimate, and a scale with a mark at the run hours of the computer. */
    internal class ClassCard : JPanel(null) {
        var check: ComputerCheck? = null
            set(value) {
                field = value
                getAccessibleContext().accessibleName = value?.let { ComputerCheckTexts.className(it.speedClass) }
                revalidate()
                repaint()
            }

        init {
            isOpaque = false
        }

        private fun lines(): List<String> = check?.let { c ->
            val times = listOf(ComputerCheckTexts.rough(c), ComputerCheckTexts.estimate(c))
            when {
                c.belowMinimum -> listOf(ComputerCheckTexts.NOT_SUPPORTED) + ComputerCheckTexts.reasons(c) + times
                c.speedClass == SpeedClass.BASIC_ONLY -> listOf(ComputerCheckTexts.BASIC_ONLY_NOTE) + times + ComputerCheckTexts.basis(c)
                else -> times + ComputerCheckTexts.basis(c)
            }
        } ?: emptyList()

        override fun getPreferredSize() = Dimension(WIDTH_PX, TOP + lines().size * LINE + SCALE_H + 14)
        override fun getMaximumSize() = Dimension(Int.MAX_VALUE, preferredSize.height)

        override fun paintComponent(g: Graphics) {
            val g2 = UiKit.smooth(g)
            try {
                paintCard(g2)
            } finally {
                g2.dispose()
            }
        }

        private fun paintCard(g2: Graphics2D) {
            val c = check
            val w = width
            UiKit.paintBox(g2, 0, 0, w - 1, height - 8, 10, Palette.CARD, if (c?.belowMinimum == true) Palette.RED_LINE else Palette.LINE)
            val titleFont = UiKit.font(12.5f, UiKit.Weight.SEMIBOLD)
            UiKit.drawText(g2, ComputerCheckTexts.TITLE.uppercase(), titleFont, Palette.FG_2, PAD.toFloat(), 10f, 18f)
            if (c == null) {
                UiKit.drawText(g2, ComputerCheckTexts.CHECKING, UiKit.font(16f), Palette.FG_2, PAD.toFloat(), 32f, 26f)
                return
            }
            val color = classColor(c.speedClass)
            UiKit.drawText(g2, ComputerCheckTexts.className(c.speedClass), UiKit.font(22f, UiKit.Weight.BOLD), color, PAD.toFloat(), 30f, 30f)
            val font = UiKit.font(13.5f)
            lines().forEachIndexed { i, text ->
                val ink = when {
                    i > 0 -> Palette.FG_2
                    c.belowMinimum -> Palette.RED_TEXT
                    c.speedClass == SpeedClass.BASIC_ONLY -> Palette.YELLOW_TEXT
                    else -> Palette.FG
                }
                UiKit.drawText(g2, UiKit.ellipsize(text, font, (w - 2 * PAD).toFloat()), font, ink, PAD.toFloat(), (TOP + i * LINE).toFloat(), LINE.toFloat())
            }
            paintScale(g2, c, TOP + lines().size * LINE + 6, w)
        }

        /** Four segments (Basic only on the left, fast on the right) on a log scale of the run hours of a full run. */
        private fun paintScale(g2: Graphics2D, c: ComputerCheck, top: Int, w: Int) {
            val x0 = PAD
            val x1 = w - PAD
            val barY = top + 4
            // the hours from 15 (left) to 1 (right): pos(h) is the x of h
            fun pos(h: Double): Int {
                val t = (ln(MAX_H) - ln(h.coerceIn(MIN_H, MAX_H))) / (ln(MAX_H) - ln(MIN_H))
                return (x0 + t * (x1 - x0)).toInt()
            }
            val cuts = listOf(MAX_H, ComputerCheck.SLOW_MAX_H, ComputerCheck.MEDIUM_MAX_H, ComputerCheck.FAST_MAX_H, MIN_H)
            val classes = listOf(SpeedClass.BASIC_ONLY, SpeedClass.SLOW, SpeedClass.MEDIUM, SpeedClass.FAST)
            val small = UiKit.font(11.5f)
            classes.forEachIndexed { i, cls ->
                val a = pos(cuts[i])
                val b = pos(cuts[i + 1])
                val on = cls == c.speedClass
                g2.color = if (on) classColor(cls) else classTint(cls)
                g2.fillRoundRect(a + 1, barY, b - a - 2, BAR_H, BAR_H, BAR_H)
                val label = ComputerCheckTexts.scaleLabel(cls)
                val lw = UiKit.textWidth(label, small)
                UiKit.drawText(g2, UiKit.ellipsize(label, small, (b - a - 4).toFloat()), small, if (on) Palette.FG else Palette.FG_3,
                    (a + ((b - a) - minOf(lw, (b - a - 4).toFloat())) / 2f), (barY + BAR_H + 4).toFloat(), 16f)
            }
            // the mark of this computer: a triangle over the bar
            val mx = pos(c.estimate.hoursPerHour).coerceIn(x0 + 4, x1 - 4)
            val tri = Path2D.Double().apply {
                moveTo(mx - 6.0, barY - 8.0)
                lineTo(mx + 6.0, barY - 8.0)
                lineTo(mx.toDouble(), barY - 1.0)
                closePath()
            }
            g2.color = Palette.FG_STRONG
            g2.fill(tri)
            if (!c.estimate.measured) {
                // an estimate with no measurement: a dashed range around the mark
                g2.stroke = BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, floatArrayOf(3f, 3f), 0f)
                val a = pos(c.estimate.hoursPerHour * 2).coerceAtLeast(x0)
                val b = pos(c.estimate.hoursPerHour / 2).coerceAtMost(x1)
                g2.drawLine(a, barY - 4, b, barY - 4)
            }
        }

        companion object {
            private const val PAD = 16
            private const val TOP = 64
            private const val LINE = 21
            private const val BAR_H = 10
            private const val SCALE_H = 34
            private const val MIN_H = 1.0
            private const val MAX_H = 25.0
        }
    }

    /** One row: a status dot, the name, a value line, a note line, and an optional bar. */
    internal class MeterRow(private val label: String) : JPanel(null) {
        private var value = ""
        private var note = ""
        private var level = Level.UNKNOWN
        private var bar: Bar? = null

        init {
            isOpaque = false
        }

        fun set(value: String, note: String, level: Level, bar: Bar?) {
            this.value = value
            this.note = note
            this.level = level
            this.bar = bar
            getAccessibleContext().accessibleName = "$label: $value"
            repaint()
        }

        override fun getPreferredSize() = Dimension(WIDTH_PX, 56)
        override fun getMaximumSize() = Dimension(Int.MAX_VALUE, 56)

        override fun paintComponent(g: Graphics) {
            val g2 = UiKit.smooth(g)
            try {
                val dot = when (level) {
                    Level.OK -> Palette.GREEN
                    Level.WARN -> Palette.YELLOW
                    Level.BAD -> Palette.RED
                    Level.UNKNOWN -> Palette.FG_3
                }
                g2.color = dot
                g2.fillOval(4, 14, 10, 10)
                UiKit.drawText(g2, label, UiKit.font(14f, UiKit.Weight.SEMIBOLD), Palette.FG, 24f, 8f, 22f)
                val textX = 74f
                val barW = 200
                val textW = width - textX - barW - 18
                UiKit.drawText(g2, UiKit.ellipsize(value, UiKit.font(14f), textW), UiKit.font(14f), Palette.FG, textX, 8f, 22f)
                UiKit.drawText(g2, UiKit.ellipsize(note, UiKit.font(12f), textW), UiKit.font(12f), Palette.FG_2, textX, 29f, 18f)
                bar?.let { paintBar(g2, it, width - barW - 4, 15, barW, dot) }
                g2.color = Palette.LINE
                g2.drawLine(0, height - 1, width, height - 1)
            } finally {
                g2.dispose()
            }
        }

        private fun paintBar(g2: Graphics2D, b: Bar, x: Int, y: Int, w: Int, color: Color) {
            val h = 8
            g2.color = Palette.LINE_2
            g2.fillRoundRect(x, y, w, h, h, h)
            g2.color = color
            g2.fillRoundRect(x, y, (b.fill.coerceIn(0.0, 1.0) * w).toInt().coerceAtLeast(h), h, h, h)
            b.inner?.let {
                g2.color = Palette.HIGHLIGHT
                g2.fillRoundRect(x, y + 2, (it.coerceIn(0.0, b.fill) * w).toInt(), h - 4, h - 4, h - 4)
            }
            val small = UiKit.font(10.5f)
            b.ticks.forEach { (t, text) ->
                val tx = x + (t * w).toInt()
                g2.color = Palette.FG
                g2.fillRect(tx - 1, y - 3, 2, h + 6)
                UiKit.drawText(g2, text, small, Palette.FG_2, tx - UiKit.textWidth(text, small) / 2f, (y + h + 3).toFloat(), 14f)
            }
        }
    }

    internal companion object {
        fun classColor(c: SpeedClass): Color = when (c) {
            SpeedClass.FAST -> Palette.LIME
            SpeedClass.MEDIUM -> Palette.SAGE
            SpeedClass.SLOW -> Palette.YELLOW
            SpeedClass.BASIC_ONLY -> Palette.YELLOW_TEXT
            SpeedClass.BELOW_MINIMUM -> Palette.RED
        }

        fun classTint(c: SpeedClass): Color = when (c) {
            SpeedClass.FAST -> Palette.LIME_TINT_2
            SpeedClass.MEDIUM -> Palette.SAGE_TINT
            SpeedClass.SLOW -> Palette.YELLOW_TINT
            SpeedClass.BASIC_ONLY -> Palette.YELLOW_TINT
            SpeedClass.BELOW_MINIMUM -> Palette.RED_TINT
        }

        /** A166: no usable GPU is a warning, not a problem: Basic Rough runs on the CPU. */
        fun gpuLevel(f: MachineFacts): Level = if (f.gpuKind == GpuKind.NVIDIA || f.gpuKind == GpuKind.APPLE) Level.OK else Level.WARN

        /** The width of the panel: the column of the wizard steps other than step 2. */
        const val WIDTH_PX = 640
    }
}
