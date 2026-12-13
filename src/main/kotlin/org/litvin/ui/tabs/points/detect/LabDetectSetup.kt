package org.litvin.ui.tabs.points.detect

import org.litvin.points.components.PointsDispatcher
import org.litvin.autodetect.DetectLab
import org.litvin.autodetect.DetectPrefs
import org.litvin.autodetect.DetectRunner
import org.litvin.ui.tabs.points.PointsReviewLab
import org.litvin.ui.tabs.points.PointsScoring
import java.awt.Component
import java.io.File

/**
 * The detection of the lab (A197): the Python runner of the lab file autodetect.json. With the lab switch off
 * ([DetectLab.roughOnly]) it opens the release wizard on the lab runner; else the lab wizard ([DetectWizard]).
 */
internal class LabDetectSetup(val runner: DetectRunner) : DetectSetup {
    override val engine get() = runner
    override val prefs: DetectPrefs get() = runner.prefs
    override val roughOnly: Boolean get() = runner.lab.roughOnly

    private val rough = RoughSetup(runner, runner.lab.workRoot.takeIf { it.isNotBlank() }?.let(::File), runner.prefs)

    override fun openWizard(owner: Component, host: DetectHost) =
        if (roughOnly) rough.openWizard(owner, host) else DetectWizard(owner, runner, host).open()

    override fun panelLab(points: ReviewPoints, dispatcher: PointsDispatcher, scoring: PointsScoring, projectDir: () -> File?) =
        PointsReviewLab(points, dispatcher, scoring, projectDir, { roughOnly }, prefs)

    /** The release wizard on the lab runner. Internal for tests. */
    internal fun roughWizard(owner: Component, host: DetectHost) = rough.wizard(owner, host)
}

/** The lab setup for [DetectSetups]: found by its class name, so that no release file refers to it. */
internal object LabDetectSetups : DetectSetupSource {
    override fun load(appDataRoot: File): DetectSetup? =
        DetectLab.load(appDataRoot)?.let { LabDetectSetup(DetectRunner(it, appDataRoot)) }
}
