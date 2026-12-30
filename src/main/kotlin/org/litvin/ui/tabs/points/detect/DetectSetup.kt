package org.litvin.ui.tabs.points.detect

import io.github.oshai.kotlinlogging.KotlinLogging
import org.litvin.autodetect.DetectEngine
import org.litvin.autodetect.DetectPrefs
import org.litvin.autodetect.VideoIdentity
import org.litvin.autodetect.rough.OnnxRoughRunner
import org.litvin.autodetect.rough.RoughPipeline
import org.litvin.ui.tabs.points.DetectPanelLab
import org.litvin.ui.tabs.points.PointsScoring
import org.litvin.ApplicationLayout
import org.litvin.points.components.PointsDispatcher
import java.awt.Component
import java.io.File

/**
 * The detection of the app for the Points tab (A197): the runner, the kept choices, and the wizard. The release gives
 * [RoughSetup]. The lab gives its own setup from a lab file ([DetectSetups.LAB_CLASS]), so that no release file
 * refers to a lab file.
 */
internal interface DetectSetup {
    val engine: DetectEngine

    /**
     * Step 4 of the advanced detection plan (auto-detect): the runner that the analytics listen to. An Advanced run sends
     * no new values: the analytics see only its Basic part. The default is [engine].
     */
    val analyticsEngine: DetectEngine get() = engine
    val prefs: DetectPrefs

    /** True: the view of the first release (Basic Rough only, no winners). */
    val roughOnly: Boolean

    /**
     * Opens the detection wizard of the lab for [host]. Only "Create and detect points" of the New project window calls it
     * ([org.litvin.ui.tabs.points.SwingPointsPanel.startDetection]). The release has the Detect tab instead ([tab]).
     */
    fun openWizard(owner: Component, host: DetectHost) = Unit

    /**
     * S6 (the user, 2026-12-15): the Detect tab of the release, with the wizard and the review in the main window, or
     * null (the lab opens its own wizard window, [openWizard]). [openReview] opens the review at a point (or null).
     */
    fun tab(host: DetectHost, openReview: (String?) -> Unit): DetectTab? = null

    /**
     * The lab parts of the Points tab (the lab review, the lab records of the review), or null (the release). [points]
     * gives the clips of the Points tab; [projectDir] is the open project.
     */
    fun panelLab(points: ReviewPoints, dispatcher: PointsDispatcher, scoring: PointsScoring, projectDir: () -> File?): DetectPanelLab? = null

    /** Step B: the judge of a point with moved bounds ([BoundsJudging]), or null with no lab script. */
    fun clipJudge(): org.litvin.autodetect.ClipJudge? = null
}

/** The detection of the first release: [engine] (the in-app runner) and the release wizard ([RoughWizard]). */
internal class RoughSetup(
    override val engine: DetectEngine,
    /** The folder of the work folders of the runs, or null when the runner does not tell it. */
    private val workRoot: File?,
    override val prefs: DetectPrefs,
) : DetectSetup {
    override val roughOnly: Boolean get() = true

    override fun tab(host: DetectHost, openReview: (String?) -> Unit) = DetectTab(engine, { wizard(host) }, openReview)

    /** The release wizard. Internal for tests. */
    internal fun wizard(host: DetectHost) = RoughWizard(
        engine, host, workRoot,
        workDir = { dir, video -> workRoot?.let { File(it, VideoIdentity.workName(dir, video)) } },
        loadSettings = prefs::loadSettings,
        saveSettings = prefs::saveSettings,
    )
}

/** Gives a lab setup (in a lab file): its class name is [DetectSetups.LAB_CLASS]. */
internal fun interface DetectSetupSource {
    /** The lab setup, or null when the PC has no lab (no autodetect.json in [appDataRoot]). */
    fun load(appDataRoot: File): DetectSetup?

    /**
     * Step 4 of the advanced detection plan (auto-detect): the lab setup on top of the released detection [basic] (null:
     * no in-app detection), or null when the PC has no lab. The default ignores [basic].
     */
    fun load(appDataRoot: File, basic: DetectSetup?): DetectSetup? = load(appDataRoot)
}

/** Makes the detection of the app (A197). */
internal object DetectSetups {
    private val logger = KotlinLogging.logger {}

    /** The object of the lab setup ([DetectSetupSource]). The release has no such class. */
    const val LAB_CLASS = "org.litvin.ui.tabs.points.detect.LabDetectSetups"

    /** The work folders of the in-app runs, in the app data folder. */
    const val WORK_FOLDER = "detect-work"

    /**
     * The detection of the app: the in-app Rough runner when its model files are there ([OnnxRoughRunner.defaultModelDir]),
     * else null (no detection). Step 4 of the advanced detection plan (auto-detect): the released detection is always the
     * base, also on a PC with the lab; the lab setup adds the advanced run on top of it.
     */
    fun load(appDataRoot: File): DetectSetup? {
        val basic = rough(appDataRoot)
        return lab(appDataRoot, basic) ?: basic
    }

    private fun lab(appDataRoot: File, basic: DetectSetup?): DetectSetup? {
        val source = runCatching { Class.forName(LAB_CLASS).getField("INSTANCE").get(null) as? DetectSetupSource }.getOrNull() ?: return null
        return runCatching { source.load(appDataRoot, basic) }.onFailure { logger.warn(it) { "No lab detection" } }.getOrNull()
    }

    private fun rough(appDataRoot: File): DetectSetup? = runCatching {
        val layout = ApplicationLayout.current()
        val models = OnnxRoughRunner.defaultModelDir(layout)
        if (!File(models, RoughPipeline.DINO_FILE).isFile || !File(models, RoughPipeline.RALLY_FILE).isFile) return null
        OnnxRoughRunner.nativePath(layout)
        val workRoot = File(appDataRoot, WORK_FOLDER).apply { mkdirs() }
        val prefs = DetectPrefs(appDataRoot)
        // B-85: the setting "Use the GPU"; the selector reads it at each model open, so a change works at the next run
        org.litvin.autodetect.rough.OrtSelector.allowGpu = { prefs.loadSettings().detectGpu }
        val runner = OnnxRoughRunner(models, workRoot, layout.ffmpegExecutable, layout.ffprobeExecutable,
            realCores = org.litvin.autodetect.rough.ProcessorCores::count)
        RoughSetup(runner, workRoot, prefs)
    }.onFailure { logger.warn(it) { "No in-app detection" } }.getOrNull()
}
