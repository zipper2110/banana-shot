package org.litvin.ui.tabs.points.detect

import io.github.oshai.kotlinlogging.KotlinLogging
import org.litvin.points.components.PointsDispatcher
import org.litvin.autodetect.AdvancedRunner
import org.litvin.autodetect.DetectEngine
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
 * (DetectWizard) is deleted (2026-12-30). [runner] is null in the paid app on a PC with no lab
 * tools: the tab then shows Advanced off with the reason.
 */
internal class LabDetectSetup(val runner: DetectRunner?, private val basic: DetectSetup, appDataRoot: File) : DetectSetup {
    /** The runner of the tab: Basic as released, and Advanced for the paid app ([advancedAllowed]). */
    val advanced = AdvancedRunner(basic.engine, runner, advancedAllowed = { advancedAllowed() })

    override val engine: DetectEngine get() = advanced

    /** An Advanced run sends no new values: the analytics see the Basic runner only. */
    override val analyticsEngine: DetectEngine get() = basic.engine
    override val prefs: DetectPrefs get() = basic.prefs

    /** Decision 5 of the plan: the lab review tools only with labTools; the paid app with no lab has the release review. */
    override val roughOnly: Boolean get() = runner?.lab?.roughOnly ?: true

    private val release = RoughSetup(advanced, File(appDataRoot, DetectSetups.WORK_FOLDER), prefs)

    override fun tab(host: DetectHost, openReview: (String?) -> Unit) = release.tab(host, openReview)

    override fun panelLab(points: ReviewPoints, dispatcher: PointsDispatcher, scoring: PointsScoring, projectDir: () -> File?) =
        PointsReviewLab(dispatcher, projectDir) { roughOnly }

    override fun clipJudge(): org.litvin.autodetect.ClipJudge? = runner?.let { org.litvin.autodetect.ClipJudge(it.lab) }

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

    /**
     * The lab setup on top of [basic]: with the lab tools, or in the paid app with no lab tools (Advanced shows off with
     * the reason). The free app with no lab tools gets null: the released detection as in 2.1.0.
     */
    override fun load(appDataRoot: File, basic: DetectSetup?): DetectSetup? {
        if (basic == null) {
            if (DetectLab.load(appDataRoot) != null) logger.warn { "Lab detection: no released detection on this PC, so no Advanced run" }
            return null
        }
        val lab = DetectLab.load(appDataRoot)
        if (lab == null && !LabDetectSetup.advancedAllowed()) return null
        return LabDetectSetup(lab?.let { DetectRunner(it, appDataRoot) }, basic, appDataRoot)
    }
}
