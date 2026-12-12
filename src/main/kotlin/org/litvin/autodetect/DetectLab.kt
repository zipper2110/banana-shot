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

        /** The lab of [appDataRoot], or null when the file is not there, does not parse, or names a missing file. */
        fun load(appDataRoot: File): DetectLab? {
            val file = File(appDataRoot, FILE_NAME)
            if (!file.isFile) return null
            val lab = runCatching { DetectJson.mapper.readValue(file, DetectLab::class.java) }.getOrNull() ?: return null
            return lab.takeIf { File(it.python).isFile && File(it.script).isFile && it.workRoot.isNotBlank() }
        }
    }
}
