package org.litvin.ui.tabs.points.detect

import org.litvin.autodetect.ComputerCheck
import org.litvin.autodetect.ComputerProbe
import org.litvin.autodetect.GpuKind
import org.litvin.autodetect.MachineFacts
import org.litvin.autodetect.SpeedClass
import org.litvin.i18n.DisplayFormats
import org.litvin.i18n.tr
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
    val TITLE get() = tr("detect.cc.title")
    val CHECKING get() = tr("detect.cc.checking")
    val PROCEED_ANYWAY get() = tr("detect.cc.proceedAnyway")
    val NOT_SUPPORTED get() = tr("detect.cc.notSupported")
    val RAM get() = tr("detect.cc.ram")
    val DISK get() = tr("detect.cc.disk")
    val GPU get() = tr("detect.cc.gpu")
    val CPU get() = tr("detect.cc.cpu")

    /** A197: the class word of the release view when the computer meets the minimum (no rating of the speed). */
    val MEETS_MINIMUM get() = tr("detect.cc.meetsMinimum")
    val UNKNOWN get() = tr("detect.cc.unknown")

    /** The name of the class (catalog: the settings step uses it in a sentence, the user, 2026-12-11). */
    fun className(c: SpeedClass) = tr(
        when (c) {
            SpeedClass.FAST -> "detect.class.fast"
            SpeedClass.MEDIUM -> "detect.class.medium"
            SpeedClass.SLOW -> "detect.class.slow"
            SpeedClass.BASIC_ONLY -> "detect.class.basicOnly"
            SpeedClass.BELOW_MINIMUM -> "detect.class.below"
        },
    )

    /** The reasons of the class "below the minimum", one line each. */
    fun reasons(check: ComputerCheck): List<String> = buildList {
        if (check.ramBelowMinimum) add(tr("detect.cc.reason.ram", "ram" to gb(check.facts.totalRamMb), "min" to gbWhole(ComputerCheck.MIN_RAM_GB)))
        if (check.diskTooSmall) add(tr("detect.cc.reason.disk", "free" to gb(check.facts.freeDiskMb), "need" to gb(check.diskNeedMb)))
        // A166: a slow computer (also one with no usable GPU) is not below the minimum: Basic runs on it.
    }

    fun ramValue(f: MachineFacts) = when {
        f.totalRamMb == null -> UNKNOWN
        f.freeRamMb == null -> gb(f.totalRamMb)
        else -> tr("detect.cc.ramValue", "total" to gb(f.totalRamMb), "free" to gb(f.freeRamMb))
    }

    fun ramNote(check: ComputerCheck) = when {
        check.facts.totalRamMb == null -> ""
        check.ramBelowMinimum -> tr("detect.cc.ramNote.min", "min" to gbWhole(ComputerCheck.MIN_RAM_GB))
        check.ramBelowRecommended -> tr("detect.cc.ramNote.oneByOne", "rec" to gbWhole(ComputerCheck.RECOMMENDED_RAM_GB))
        else -> tr("detect.cc.ramNote.rec", "rec" to gbWhole(ComputerCheck.RECOMMENDED_RAM_GB))
    }

    /** A197: the RAM row of the release view: the available memory now, not the size of the RAM. */
    fun ramFreeValue(f: MachineFacts) = f.freeRamMb?.let { tr("detect.cc.ramAvailable", "free" to gb(it)) } ?: UNKNOWN

    /** A197: the need of the run (about 1 GB of free memory), and "close other apps" when the memory is low. */
    fun ramNeedNote(check: ComputerCheck): String {
        val need = gbWhole(ComputerCheck.RELEASE_RAM_NEED_GB)
        return if (check.ramLow) tr("detect.cc.ramNote.closeApps", "need" to need) else tr("detect.cc.ramNote.need", "need" to need)
    }

    fun diskValue(check: ComputerCheck): String {
        val free = check.facts.freeDiskMb ?: return UNKNOWN
        val drive = check.facts.diskPath?.let(::drive)   // a Windows drive only
        return if (drive == null) tr("detect.cc.diskValue", "free" to gb(free)) else tr("detect.cc.diskValueOn", "free" to gb(free), "drive" to drive)
    }

    fun diskNote(check: ComputerCheck) = check.diskNeedMb?.let { tr("detect.cc.diskNote.need", "need" to gb(it)) }
        ?: tr("detect.cc.diskNote.hour", "size" to gb(ComputerCheck.DISK_MB_PER_HOUR.toLong()))

    fun gpuValue(f: MachineFacts) = when (f.gpuKind) {
        GpuKind.NVIDIA, GpuKind.APPLE -> f.gpu ?: UNKNOWN
        GpuKind.OTHER -> tr("detect.cc.gpu.otherValue", "gpu" to f.gpu.toString())
        GpuKind.NONE -> tr("detect.cc.gpu.none")
    }

    /** A197: the CPU row of the release view: the name of the processor, and the threads (no claim about the speed). */
    fun cpuValue(f: MachineFacts) = f.cpu ?: UNKNOWN

    fun cpuNote(f: MachineFacts) = f.threads?.let { tr("detect.cc.cpuNote.threads", "count" to it) } ?: ""

    fun gpuNote(f: MachineFacts) = when (f.gpuKind) {
        GpuKind.NVIDIA -> tr("detect.cc.gpuNote.cuda")
        GpuKind.APPLE -> tr("detect.cc.gpuNote.metal")
        GpuKind.OTHER, GpuKind.NONE -> tr("detect.cc.gpuNote.cpu")
    }

    fun gb(mb: Long?): String = if (mb == null) UNKNOWN else if (mb >= 100 * 1024) gbWhole((mb + 512) / 1024) else
        tr("detect.cc.gb", "n" to String.format(Locale.ROOT, "%.1f", mb / 1024.0))

    /** A whole number of GB: "16 GB". */
    fun gbWhole(n: Number): String = tr("detect.cc.gb", "n" to n.toString())

    /** "D:\" of a Windows path; null for another path. */
    private fun drive(path: String): String? = Regex("^[A-Za-z]:\\\\").find(path)?.value
}

/**
 * The computer check of step 1 of the detection wizard (A148; the user, 2026-12-09, items 2 and 13): the class of the
 * computer on a scale (Basic only, slow, medium, fast), and one row each for the RAM, the free disk space and the GPU.
 * The user (2026-12-11, "Step 0 computer block"): no time and no mode on this step. At this point the user did not
 * select a mode yet, so the card shows only the class word and the scale with the names of all classes. The run time is
 * only on the settings step. DetectWizard places [component]; with [ComputerCheck.belowMinimum]
 * it shows [ComputerCheckTexts.PROCEED_ANYWAY] in place of "Next".
 *
 * The probe runs once, on a thread of its own (it starts nvidia-smi or sysctl). [onResult] then gets the check on the
 * EDT. [setRangeSeconds] changes the range of the estimate.
 *
 * Component IDs: detect-computer-check, detect-check-class, detect-check-ram, detect-check-disk, detect-check-gpu,
 * detect-check-cpu.
 *
 * A197 (the manager, 2026-12-13): the release view ([roughOnly]) runs Rough on the CPU only. It has a CPU row in place
 * of the GPU row, no rating of the speed (the card says only whether the computer meets the minimum), the available
 * memory against the need of the run with a warning only (the user, 2026-12-13: no recommended RAM size), and the disk
 * need of the in-app runner ([ComputerCheck.RELEASE_DISK_MB]).
 */
internal class ComputerCheckPanel(
    private val workRoot: File?,
    rangeSeconds: Double?,
    private val probe: ComputerProbe = ComputerProbe.system(),
    probeNow: Boolean = true,
    /** A194: the release view (Basic Rough only): see [ComputerCheck.roughOnly]. The card has no class scale. */
    private val roughOnly: Boolean = false,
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

    // Option B (the user, 2026-12-16): the release view is one box with the verdict at the top and the facts in columns
    private val classCard = ClassCard(focus = roughOnly).apply { name = "detect-check-class" }
    private val ram = MeterRow(ComputerCheckTexts.RAM, focus = roughOnly).apply { name = "detect-check-ram" }
    private val disk = MeterRow(ComputerCheckTexts.DISK, focus = roughOnly).apply { name = "detect-check-disk" }
    private val gpu = MeterRow(ComputerCheckTexts.GPU).apply { name = "detect-check-gpu" }
    private val cpu = MeterRow(ComputerCheckTexts.CPU, focus = roughOnly).apply { name = "detect-check-cpu" }

    val component: JComponent = if (roughOnly) {
        // Option B of the mockups: RAM and disk in 2 columns; the CPU is not in this view (no requirement)
        FocusCheckBox(classCard, listOf(ram, disk)) { check }.apply { name = "detect-computer-check" }
    } else {
        JPanel().apply {
            name = "detect-computer-check"
            isOpaque = false
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            add(classCard)
            add(ram)
            add(disk)
            add(gpu)
        }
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
        val c = ComputerCheck.of(facts ?: return, range, roughOnly)
        check = c
        classCard.check = c
        val f = c.facts
        if (roughOnly) {
            // A197: the available memory now and the need of the run; a warning (no block) when it is low. Below the
            // minimum: the size of the RAM, the free memory and the reason (option B of the mockups).
            if (c.ramBelowMinimum) {
                ram.set(ComputerCheckTexts.ramValue(f), ComputerCheckTexts.reasons(c).first(), Level.BAD, bar = null)
            } else {
                ram.set(
                    ComputerCheckTexts.ramFreeValue(f), ComputerCheckTexts.ramNeedNote(c),
                    when {
                        f.freeRamMb == null -> Level.UNKNOWN
                        c.ramLow -> Level.WARN
                        else -> Level.OK
                    },
                    bar = null,
                )
            }
        } else {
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
        }
        val need = c.diskNeedMb
        val free = f.freeDiskMb
        disk.set(
            ComputerCheckTexts.diskValue(c), if (roughOnly && c.diskTooSmall) ComputerCheckTexts.reasons(c).last() else ComputerCheckTexts.diskNote(c),
            when {
                free == null -> Level.UNKNOWN
                c.diskTooSmall -> Level.BAD
                else -> Level.OK
            },
            bar = if (free != null && need != null) Bar((need.toDouble() / free).coerceAtMost(1.0), null, emptyList()) else null,
        )
        if (roughOnly) {
            // A197: the in-app Rough runs on the CPU: its name and threads, with no level (no claim about the speed)
            cpu.set(ComputerCheckTexts.cpuValue(f), ComputerCheckTexts.cpuNote(f), Level.NONE, bar = null)
        } else {
            gpu.set(ComputerCheckTexts.gpuValue(f), ComputerCheckTexts.gpuNote(f), gpuLevel(f), bar = null)
        }
        component.revalidate()
        component.repaint()
        onResult?.invoke(c)
    }

    /** The dot of a row. [NONE]: a row with no requirement (the CPU of the release view) has no dot. */
    internal enum class Level { OK, WARN, BAD, UNKNOWN, NONE }

    /** A bar: [fill] and [inner] (a lighter part from the left, for example the free RAM) are 0 to 1; [ticks] mark limits. */
    internal data class Bar(val fill: Double, val inner: Double?, val ticks: List<Pair<Double, String>>)

    /**
     * The class of the computer: its name and a scale with a mark at the class of the computer (no time, no mode).
     * [focus] (option B, the release view): the head of [FocusCheckBox]: an icon in a circle and the verdict.
     */
    internal class ClassCard(private val focus: Boolean = false) : JPanel(null) {
        var check: ComputerCheck? = null
            set(value) {
                field = value
                getAccessibleContext().accessibleName = value?.let(::word)
                revalidate()
                repaint()
            }

        init {
            isOpaque = false
        }

        /** The lines under the class word: only the reasons of "below the minimum" (no time and no mode). */
        internal fun lines(): List<String> = check?.let { c ->
            if (c.belowMinimum) listOf(ComputerCheckTexts.NOT_SUPPORTED) + ComputerCheckTexts.reasons(c) else emptyList()
        } ?: emptyList()

        /** A197: the word of the card: the class, or in the release view only whether the computer meets the minimum. */
        private fun word(c: ComputerCheck): String =
            if (c.roughOnly && !c.belowMinimum) ComputerCheckTexts.MEETS_MINIMUM else ComputerCheckTexts.className(c.speedClass)

        /** A194: the release view has no scale (A197: and no rating of the speed). */
        private val scaled get() = check?.roughOnly != true

        override fun getPreferredSize() = if (focus) {
            Dimension(WIDTH_PX, FOCUS_DISC)
        } else {
            Dimension(WIDTH_PX, TOP + lines().size * LINE + (if (scaled) SCALE_H else 0) + 20)
        }
        override fun getMaximumSize() = Dimension(Int.MAX_VALUE, preferredSize.height)

        override fun paintComponent(g: Graphics) {
            val g2 = UiKit.smooth(g)
            try {
                if (focus) paintFocus(g2) else paintCard(g2)
            } finally {
                g2.dispose()
            }
        }

        /** The angle of the spinner while the check runs (.pc-box.wait: the icon turns in 1.2 s). */
        var spin = 0.0

        /**
         * Option B (.pc-head of the mockups): a 42 px circle in the color of the verdict at 22 %, a filled 26 px icon, and
         * the verdict (600 17px/1.3). The reasons of "below the minimum" are in the RAM and disk columns.
         */
        private fun paintFocus(g2: Graphics2D) {
            val c = check
            val tone = focusTone(c)
            g2.color = Palette.withAlpha(tone, 56)
            g2.fillOval(0, 0, FOCUS_DISC, FOCUS_DISC)
            if (c == null) {
                // progress_activity: an open ring that turns
                g2.color = tone
                g2.stroke = BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                val r = 9.0
                val m = FOCUS_DISC / 2.0
                g2.draw(java.awt.geom.Arc2D.Double(m - r, m - r, 2 * r, 2 * r, 90.0 - spin, -270.0, java.awt.geom.Arc2D.OPEN))
            } else {
                val icon = UiKit.icon(focusIcon(c), 26, tone)
                icon.paintIcon(this, g2, (FOCUS_DISC - icon.iconWidth) / 2, (FOCUS_DISC - icon.iconHeight) / 2)
            }
            val x = (FOCUS_DISC + 14).toFloat()
            val w = (width - x).coerceAtLeast(1f)
            val titleFont = UiKit.font(17f, UiKit.Weight.SEMIBOLD)
            val line = 17f * 1.3f
            UiKit.drawText(g2, UiKit.ellipsize(focusVerdict(c), titleFont, w), titleFont, Palette.FG, x, (FOCUS_DISC - line) / 2f, line)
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
            val color = if (c.roughOnly && !c.belowMinimum) Palette.FG else classColor(c.speedClass)
            UiKit.drawText(g2, word(c), UiKit.font(22f, UiKit.Weight.BOLD), color, PAD.toFloat(), 30f, 30f)
            val font = UiKit.font(13.5f)
            lines().forEachIndexed { i, text ->
                val ink = if (i > 0) Palette.FG_2 else Palette.RED_TEXT
                UiKit.drawText(g2, UiKit.ellipsize(text, font, (w - 2 * PAD).toFloat()), font, ink, PAD.toFloat(), (TOP + i * LINE).toFloat(), LINE.toFloat())
            }
            if (scaled) paintScale(g2, c, TOP + lines().size * LINE + 6, w)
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
                val label = ComputerCheckTexts.className(cls)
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

    /**
     * One row: a status dot, the name, a value line, a note line, and an optional bar. [focus] (option B, the release
     * view): a column of [FocusCheckBox]: the dot and the name in capitals over the value and the note.
     */
    internal class MeterRow(private val label: String, private val focus: Boolean = false) : JPanel(null) {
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

        override fun getPreferredSize() = Dimension(if (focus) WIDTH_PX / 3 else WIDTH_PX, if (focus) FOCUS_ROW else 56)
        override fun getMaximumSize() = Dimension(Int.MAX_VALUE, preferredSize.height)

        private val dot
            get() = when (level) {
                Level.OK -> if (focus) Palette.LIME else Palette.GREEN
                Level.WARN -> Palette.YELLOW
                Level.BAD -> Palette.RED
                Level.UNKNOWN, Level.NONE -> Palette.FG_3
            }

        /** The start of the moving light on the bar while the check runs (0 to 1). */
        var shimmer = 0.0

        /**
         * Option B (.pc-strip > div of the mockups, padding 12 16): the dot and the name (11 px, .08em, 700, --fg-3), the
         * value (600 14 px) and the note (12 px). While the check runs: a thin bar with a moving light.
         */
        private fun paintFocus(g2: Graphics2D) {
            val key = UiKit.trackedFont(11f, 0.08, UiKit.Weight.BOLD)
            val keyLine = 11f * 1.45f
            var x = FOCUS_PAD_X.toFloat()
            if (level != Level.NONE && value.isNotEmpty()) {
                g2.color = dot
                g2.fill(java.awt.geom.Ellipse2D.Double(x.toDouble(), FOCUS_PAD_Y + (keyLine - 8) / 2.0, 8.0, 8.0))
                x += 15f
            }
            UiKit.drawText(g2, DisplayFormats.upper(label), key, Palette.FG_3, x, FOCUS_PAD_Y.toFloat(), keyLine)
            val w = (width - 2 * FOCUS_PAD_X).toFloat()
            if (value.isEmpty()) {
                // .bar.thin with i.live (45 %): --lime-deep to --lime-fill, and a 60 px light that moves in 1.6 s
                val y = FOCUS_PAD_Y + keyLine + 8
                val bar = java.awt.geom.RoundRectangle2D.Double(FOCUS_PAD_X.toDouble(), y.toDouble(), w.toDouble(), 4.0, 4.0, 4.0)
                g2.color = Palette.TRACK
                g2.fill(bar)
                val fill = java.awt.geom.RoundRectangle2D.Double(FOCUS_PAD_X.toDouble(), y.toDouble(), w * 0.45, 4.0, 4.0, 4.0)
                g2.paint = java.awt.GradientPaint(FOCUS_PAD_X.toFloat(), 0f, Palette.DETECT_LIME_DEEP, FOCUS_PAD_X + w * 0.45f, 0f, Palette.LIME_FILL)
                g2.fill(fill)
                val clip = g2.clip
                g2.clip(fill)
                val fw = w * 0.45f
                val sx = FOCUS_PAD_X - 60f + (fw + 120f) * shimmer.toFloat()
                g2.paint = java.awt.LinearGradientPaint(sx, 0f, sx + 60f, 0f, floatArrayOf(0f, 0.5f, 1f),
                    arrayOf(Palette.withAlpha(Palette.FG_STRONG, 0), Palette.withAlpha(Palette.FG_STRONG, 89), Palette.withAlpha(Palette.FG_STRONG, 0)))
                g2.fillRect(sx.toInt(), y.toInt(), 61, 4)
                g2.clip = clip
                return
            }
            val valueFont = UiKit.font(14f, UiKit.Weight.SEMIBOLD)
            val valueTop = FOCUS_PAD_Y + keyLine + 3
            UiKit.drawText(g2, UiKit.ellipsize(value, valueFont, w), valueFont, Palette.FG, FOCUS_PAD_X.toFloat(), valueTop, 14f * 1.45f)
            val noteColor = when (level) {
                Level.WARN -> Palette.YELLOW
                Level.BAD -> Palette.RED
                else -> Palette.FG_2
            }
            UiKit.drawText(g2, UiKit.ellipsize(note, UiKit.font(12f), w), UiKit.font(12f), noteColor, FOCUS_PAD_X.toFloat(),
                valueTop + 14f * 1.45f + 3, 12f * 1.45f)
        }

        override fun paintComponent(g: Graphics) {
            val g2 = UiKit.smooth(g)
            try {
                if (focus) return paintFocus(g2)
                g2.color = dot
                if (level != Level.NONE) g2.fillOval(4, 14, 10, 10)
                UiKit.drawText(g2, label, UiKit.font(14f, UiKit.Weight.SEMIBOLD), Palette.FG, 24f, 8f, 22f)
                val textX = 74f
                val barW = 200
                val textW = width - textX - (if (bar != null) barW else 0) - 18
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

    /**
     * Option B (the user, 2026-12-16): the computer check of the release view in one box. The verdict ([head]) is at the
     * top, and the facts ([rows]: RAM, disk, CPU) are in columns under a line. The box has the color of the verdict.
     */
    internal class FocusCheckBox(private val head: ClassCard, private val rows: List<MeterRow>, private val check: () -> ComputerCheck?) :
        JPanel(null), org.litvin.ui.commons.HeightForWidth {
        // While the check runs: the spinner of the head and the light on the bars (stops when the check ends or the
        // box is not shown)
        private val started = System.nanoTime()
        private val timer = javax.swing.Timer(1000 / 30) {
            if (check() != null || !isShowing) {
                (it.source as javax.swing.Timer).stop()
                return@Timer
            }
            val t = (System.nanoTime() - started) / 1e9
            head.spin = (t % 1.2) / 1.2 * 360.0
            rows.forEach { row -> row.shimmer = (t % 1.6) / 1.6 }
            repaint()
        }

        init {
            isOpaque = false
            add(head)
            rows.forEach { add(it) }
        }

        override fun addNotify() {
            super.addNotify()
            if (check() == null) timer.start()
        }

        override fun removeNotify() {
            timer.stop()
            super.removeNotify()
        }

        private fun stripHeight() = if (check() == null) WAIT_CELL else CELL

        // .pc-box: 1 px border; .pc-head: padding 14 18, the 42 px disc; .pc-strip: a 1 px top line and the cells
        override fun heightForWidth(width: Int) = 1 + HEAD_PAD_Y + FOCUS_DISC + HEAD_PAD_Y + 1 + stripHeight() + 1

        override fun getPreferredSize() = Dimension(WIDTH_PX, heightForWidth(WIDTH_PX))

        override fun doLayout() {
            head.setBounds(1 + HEAD_PAD_X, 1 + HEAD_PAD_Y, width - 2 - 2 * HEAD_PAD_X, FOCUS_DISC)
            val y = stripTop() + 1
            val w = (width - 2 - (rows.size - 1)) / rows.size.coerceAtLeast(1)
            rows.forEachIndexed { i, row -> row.setBounds(1 + i * (w + 1), y, w, stripHeight()) }
            if (check() == null && isShowing && !timer.isRunning) timer.start()
        }

        private fun stripTop() = 1 + HEAD_PAD_Y + FOCUS_DISC + HEAD_PAD_Y

        override fun paintComponent(g: Graphics) {
            val g2 = UiKit.smooth(g)
            try {
                // color-mix(--c 8 %) fill, --card strip, color-mix(--c 30 %) strip line, color-mix(--c 45 %) border
                val tone = focusTone(check())
                val box = java.awt.geom.RoundRectangle2D.Double(0.5, 0.5, width - 1.0, height - 1.0, 20.0, 20.0)
                g2.color = Palette.withAlpha(tone, 20)
                g2.fill(box)
                val clip = g2.clip
                g2.clip(box)
                val top = stripTop()
                g2.color = Palette.CARD
                g2.fillRect(0, top, width, height - top)
                g2.color = Palette.withAlpha(tone, 77)
                g2.fillRect(0, top, width, 1)
                g2.color = Palette.LINE
                rows.drop(1).forEach { row -> g2.fillRect(row.x - 1, top + 1, 1, height - top - 1) }
                g2.clip = clip
                g2.color = Palette.withAlpha(tone, 115)
                g2.draw(box)
            } finally {
                g2.dispose()
            }
        }

        private companion object {
            const val HEAD_PAD_X = 18
            const val HEAD_PAD_Y = 14

            /** A cell: padding 12, the name line (11 x 1.45), 3, the value line (14 x 1.45), 3, the note line (12 x 1.45). */
            const val CELL = 12 + 16 + 3 + 20 + 3 + 17 + 12

            /** A cell while the check runs: the name line, 8 and a 4 px bar. */
            const val WAIT_CELL = 12 + 16 + 8 + 4 + 12
        }
    }

    internal companion object {
        /** Option B: the color of the verdict: gray while the check runs, red below the minimum, yellow with low memory. */
        fun focusTone(c: ComputerCheck?): Color = when {
            c == null -> Palette.FG_3
            c.belowMinimum -> Palette.RED
            c.ramLow -> Palette.YELLOW
            else -> Palette.LIME
        }

        fun focusIcon(c: ComputerCheck?): org.kordamp.ikonli.Ikon = when {
            c == null -> org.kordamp.ikonli.material2.Material2AL.HOURGLASS_EMPTY
            c.belowMinimum -> org.kordamp.ikonli.material2.Material2AL.BLOCK
            c.ramLow -> org.kordamp.ikonli.material2.Material2MZ.WARNING
            else -> org.kordamp.ikonli.material2.Material2AL.CHECK_CIRCLE
        }

        fun focusVerdict(c: ComputerCheck?): String = when {
            c == null -> tr("detect.cc.focus.checking")
            c.belowMinimum -> tr("detect.cc.focus.below")
            c.ramLow -> tr("detect.cc.focus.low")
            else -> tr("detect.cc.focus.ready")
        }

        const val FOCUS_DISC = 42
        const val FOCUS_ROW = 83

        /** The padding of a column of the option B box (.pc-strip > div: 12 16). */
        const val FOCUS_PAD_X = 16
        const val FOCUS_PAD_Y = 12

        fun classColor(c: SpeedClass): Color = when (c) {
            SpeedClass.FAST -> Palette.LIME
            SpeedClass.MEDIUM -> Palette.DETECT_SAGE
            SpeedClass.SLOW -> Palette.YELLOW
            SpeedClass.BASIC_ONLY -> Palette.YELLOW_TEXT
            SpeedClass.BELOW_MINIMUM -> Palette.RED
        }

        fun classTint(c: SpeedClass): Color = when (c) {
            SpeedClass.FAST -> Palette.LIME_TINT_2
            SpeedClass.MEDIUM -> Palette.DETECT_SAGE_TINT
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
