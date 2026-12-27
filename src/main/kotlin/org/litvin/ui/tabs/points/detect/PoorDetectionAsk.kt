package org.litvin.ui.tabs.points.detect

import org.litvin.JsonFileIO
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectJson
import java.io.File

/**
 * B-87: the record of the poor-detection check of the newest run of a project, in `autodetect/poor-detection.json`.
 * - [importFile]: the run, as the name of its import record (as [org.litvin.autodetect.ReviewStatsRecord.importFile]).
 * - [rangeSeconds]: the length of the detected range of the run, for the facts of the later moments.
 * - [asked]: the window showed for this run. It never shows again for it, and the rating dialog does not open for it.
 *
 * The app writes the record when the run is added (the first moment), also when the run is not poor. A run with no
 * record (a run of an older version) never gets the window.
 */
internal data class PoorDetectionRecord(
    val version: Int = 1,
    val importFile: String? = null,
    val rangeSeconds: Int = 0,
    val asked: Boolean = false,
) {
    companion object {
        fun file(projectDir: File) = File(File(projectDir, DetectImport.FOLDER), "poor-detection.json")

        fun read(projectDir: File): PoorDetectionRecord? = runCatching {
            file(projectDir).takeIf { it.isFile }?.let { DetectJson.mapper.readValue(it, PoorDetectionRecord::class.java) }
        }.getOrNull()

        fun write(projectDir: File, record: PoorDetectionRecord) {
            val file = file(projectDir).apply { parentFile.mkdirs() }
            JsonFileIO.writeAtomically(DetectJson.mapper, file.absolutePath, record)
        }
    }
}

/**
 * B-87: the one place where the app asks for the poor-detection window, for each moment: the run is added
 * ([detected]), and the review closes, finished or left ([reviewClosed]). At most once for each run, over all three
 * moments and over new starts of the app; never in label mode. When the window showed for a run, [asked] is true, and
 * the rating dialog does not open for that run.
 *
 * [open] asks for the window and returns true when it will show ([org.litvin.ui.feedback.PoorDetectionPrompt.ask]).
 * The app sets it at the start; the default (tests, tools) shows nothing and returns false.
 */
internal object PoorDetectionAsk {
    @Volatile
    var open: (PoorDetection.Facts) -> Boolean = { false }

    /**
     * The user clicked "Send a report" on the failed page: opens the window for the failure at once
     * ([org.litvin.ui.feedback.PoorDetectionPrompt.report]). The app sets it at the start, as [open].
     */
    @Volatile
    var report: (PoorDetection.Failure) -> Unit = {}

    /** The [PoorDetection.Failure.source] of the last failure whose report is on the server. */
    private var sent: Any? = null
    private val sentListeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    /** The server has the report of the failure with [source]. Not when the user only closed the window or the send failed. */
    fun sent(source: Any?) {
        if (source == null) return
        sent = source
        sentListeners.forEach { it() }
    }

    /** True when the server has a report of the failure of [source]: the same object, not an equal failure. */
    fun isSent(source: Any): Boolean = sent === source

    /** Runs [listener] after each [sent]. The result removes it. */
    fun onSent(listener: () -> Unit): () -> Unit {
        sentListeners += listener
        return { sentListeners -= listener }
    }

    /**
     * The first moment: the run of [importFile] is added with [points] points in [rangeSeconds]. Writes the record of
     * the run, and asks when the result is almost empty.
     */
    fun detected(projectDir: File, importFile: String, points: Int, rangeSeconds: Int, labelMode: Boolean) {
        if (labelMode) return
        val facts = PoorDetection.detected(points, rangeSeconds)
        val shown = facts != null && open(facts)
        PoorDetectionRecord.write(projectDir, PoorDetectionRecord(importFile = importFile, rangeSeconds = rangeSeconds, asked = shown))
    }

    /**
     * The review of the run of [importFile] closes. [finished]: the review is finished, else the user left it. [all]:
     * the counts of the whole review; [checked]: the counts of the checked part (only for a review that the user left).
     */
    fun reviewClosed(projectDir: File, importFile: String, finished: Boolean, all: ReviewTally, checked: () -> ReviewTally?, labelMode: Boolean) {
        if (labelMode) return
        val record = PoorDetectionRecord.read(projectDir)?.takeIf { it.importFile == importFile && !it.asked } ?: return
        val facts = if (finished) PoorDetection.reviewed(all, record.rangeSeconds)
        else checked()?.let { PoorDetection.leftEarly(it, all, record.rangeSeconds) }
        if (facts != null && open(facts)) PoorDetectionRecord.write(projectDir, record.copy(asked = true))
    }

    /** True when the window showed for the run of [importFile]: then the rating dialog does not open for it. */
    fun asked(projectDir: File, importFile: String?): Boolean =
        importFile != null && PoorDetectionRecord.read(projectDir)?.let { it.importFile == importFile && it.asked } == true
}
