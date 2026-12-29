package org.litvin.autodetect

import java.io.File

// A197: the lab file autodetect.json (lab only; the release has no lab).

/**
 * Where the lab is on this PC. The file `autodetect.json` in the app data folder gives it. The app shows the detection
 * only when this file is there and is correct.
 * - [python]: the Python of the lab venv.
 * - [script]: the path of `detect.py`.
 * - [workRoot]: the folder for the work files of the runs. They are large (the keyframes of a match are some GB).
 * - [environment]: more environment variables for the process, for example `HF_HOME`.
 * - [labTools] (A194, the user, 2026-12-12): the lab switch. True (the default): the wizard and the review show the
 *   levels, Precise, the players and score step, the identify step, the Expert tab and the other lab tools. False: the
 *   view of the first release ([DetectLab.roughOnly]): Basic Rough only (the rally boundaries, no winners). A lab PC
 *   sets `"labTools": false` in the file to see the release view.
 */
data class DetectLab(
    val python: String = "",
    val script: String = "",
    val workRoot: String = "",
    val environment: Map<String, String> = emptyMap(),
    val labTools: Boolean = true,
) {
    /** A194: true for the view of the first release (Basic Rough only); see [labTools]. */
    @get:com.fasterxml.jackson.annotation.JsonIgnore
    val roughOnly: Boolean get() = !labTools

    companion object {
        const val FILE_NAME = "autodetect.json"

        /** Step 4 of the advanced detection plan: the system property with the path of `detect.py` (for tests). */
        const val SCRIPT_PROPERTY = "bananashot.detectScript"

        /** The path of `detect.py` in a checkout, from the working folder of the app. */
        const val CHECKOUT_SCRIPT = "tools/auto-analysis/detect.py"

        private val logger = io.github.oshai.kotlinlogging.KotlinLogging.logger {}

        /**
         * The lab of [appDataRoot], or null when the file is not there, does not parse, or names a missing file.
         *
         * The script (step 4, part 1; advanced-engine-note.md part 5) is the first file that is there: the property
         * [SCRIPT_PROPERTY] ([property]), then [CHECKOUT_SCRIPT] in the working folder of the app ([workingDir]), then
         * `script` of the file. Thus the app runs the script of its own checkout, and the file of the user does not
         * change. `python`, `workRoot` and the environment still come from the file. The log names the script.
         */
        fun load(
            appDataRoot: File,
            workingDir: File = File(System.getProperty("user.dir") ?: "."),
            property: String? = System.getProperty(SCRIPT_PROPERTY),
        ): DetectLab? {
            val file = File(appDataRoot, FILE_NAME)
            if (!file.isFile) return null
            val lab = runCatching { DetectJson.mapper.readValue(file, DetectLab::class.java) }.getOrNull() ?: return null
            val script = listOfNotNull(property?.takeIf { it.isNotBlank() }?.let(::File), File(workingDir, CHECKOUT_SCRIPT), File(lab.script))
                .firstOrNull { it.isFile }
            if (script == null) {
                logger.info { "No lab detection: no detect.py" }
                return null
            }
            logger.info { "Lab detection script: ${script.absolutePath}" }
            return lab.copy(script = script.absolutePath).takeIf { File(it.python).isFile && it.workRoot.isNotBlank() }
        }
    }
}
