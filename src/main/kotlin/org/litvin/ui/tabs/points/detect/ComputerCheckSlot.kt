package org.litvin.ui.tabs.points.detect

import javax.swing.JComponent

/**
 * A148 (S5): the computer check of step 1. The wizard puts [component] under the notice. [belowMinimum] changes the
 * Next button to "Proceed anyway". [setVideoSeconds] gives the length of video that the run detects.
 */
internal interface ComputerCheckSlot {
    val component: JComponent
    val belowMinimum: Boolean

    /** True while the check runs (option B: Next of step 1 waits for the check). */
    val checking: Boolean get() = false

    /** True when the RAM is below the minimum (option B: the note of step 1 names the memory). */
    val ramBelow: Boolean get() = belowMinimum

    /** True when the free disk space is less than the run needs (option B: the note of step 1 names the disk). */
    val diskBelow: Boolean get() = false

    /** A159: the estimated seconds of a full run (the level Medium) of the range on this computer, or null. */
    val runSeconds: Double? get() = null

    /** A166: the estimated seconds of a Basic Rough run (no ball stages) of the range on this computer, or null. */
    val roughSeconds: Double? get() = null

    /** A166: true when the computer has no usable GPU, so the levels with the ball stages run on the CPU (slow). */
    val noGpu: Boolean get() = false

    /** The name of the class of the computer ("Fast"), or null while the check runs. The settings step shows it. */
    val className: String? get() = null
    fun setVideoSeconds(seconds: Double?)

    /** Runs [action] on the EDT when [belowMinimum] can have changed (the check runs on a thread of its own). */
    fun whenChanged(action: () -> Unit) {}
}

/** The computer check of A148 in the slot of step 1. */
internal class ComputerCheckAdapter(private val panel: ComputerCheckPanel) : ComputerCheckSlot {
    override val component: JComponent get() = panel.component
    override val belowMinimum: Boolean get() = panel.belowMinimum
    override val checking: Boolean get() = panel.check == null
    override val ramBelow: Boolean get() = panel.check?.ramBelowMinimum == true
    override val diskBelow: Boolean get() = panel.check?.diskTooSmall == true
    override val runSeconds: Double? get() = panel.check?.runSeconds
    override val roughSeconds: Double? get() = panel.check?.roughSeconds
    override val noGpu: Boolean
        get() = panel.check?.facts?.gpuKind.let { it == org.litvin.autodetect.GpuKind.OTHER || it == org.litvin.autodetect.GpuKind.NONE }
    /** A197: the release view rates no speed: no class. */
    override val className: String? get() = panel.check?.takeIf { !it.roughOnly }?.speedClass?.let(ComputerCheckTexts::className)
    override fun setVideoSeconds(seconds: Double?) = panel.setRangeSeconds(seconds)
    override fun whenChanged(action: () -> Unit) {
        panel.onResult = { action() }
    }
}
