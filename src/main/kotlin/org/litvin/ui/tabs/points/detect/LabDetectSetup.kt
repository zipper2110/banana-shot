package org.litvin.ui.tabs.points.detect

import io.github.oshai.kotlinlogging.KotlinLogging
import org.litvin.points.components.PointsDispatcher
import org.litvin.autodetect.AdvancedRunner
import org.litvin.autodetect.DetectLab
import org.litvin.autodetect.DetectPrefs
import org.litvin.autodetect.DetectRunner
import org.litvin.shared.util.Edition
import org.litvin.ui.tabs.points.PointsReviewLab
import org.litvin.ui.tabs.points.PointsScoring
import java.io.File

/**
 * The detection of the lab (A197). Step 4 of the advanced detection plan (auto-detect): the released detection [basic]
 * stays the base, and the lab adds the Advanced run ([AdvancedRunner]: Basic, then the lab script [runner] with `rows`).
 * The Detect tab of the release shows both ([RoughSetup.tab] on the [AdvancedRunner]). The old lab wizard window
 * ([DetectWizard]) does not open from the normal way any more.
 */
internal class LabDetectSetup(val runner: DetectRunner, private val basic: DetectSetup, appDataRoot: File) : DetectSetup {
    /** The runner of the tab: Basic as released, and Advanced for the paid app ([advancedAllowed]). */
    val advanced = AdvancedRunner(basic.engine, runner, advancedAllowed = { advancedAllowed() })

    override val engine get() = advanced
    override val prefs: DetectPrefs get() = basic.prefs
    override val roughOnly: Boolean get() = runner.lab.roughOnly

    private val release = RoughSetup(advanced, File(appDataRoot, DetectSetups.WORK_FOLDER), prefs)

    override fun tab(host: DetectHost, openReview: (String?) -> Unit) = release.tab(host, openReview)

    override fun panelLab(points: ReviewPoints, dispatcher: PointsDispatcher, scoring: PointsScoring, projectDir: () -> File?) =
        PointsReviewLab(points, dispatcher, scoring, projectDir, { roughOnly }, prefs)

    /** The release wizard on the runner of the tab. Internal for tests. */
    internal fun roughWizard(host: DetectHost) = release.wizard(host)

    companion object {
        /** The gate of an Advanced run (decision 2 of the plan): only the paid app. The UI has the same gate. */
        fun advancedAllowed(): Boolean = Edition.isPaid
    }
}

/** The lab setup for [DetectSetups]: found by its class name, so that no release file refers to it. */
internal object LabDetectSetups : DetectSetupSource {
    private val logger = KotlinLogging.logger {}

    /** With no released detection there is no base for the lab: the lab alone does not run any more (step 4). */
    override fun load(appDataRoot: File): DetectSetup? = null

    override fun load(appDataRoot: File, basic: DetectSetup?): DetectSetup? {
        val lab = DetectLab.load(appDataRoot) ?: return null
        if (basic == null) {
            logger.warn { "Lab detection: no released detection on this PC, so no Advanced run" }
            return null
        }
        return LabDetectSetup(DetectRunner(lab, appDataRoot), basic, appDataRoot)
    }
}
