package org.litvin.ui.tabs.points.detect

import org.litvin.adjustments.GeometryPlan
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectOverlayData
import java.io.File

/**
 * The ball and its bounces on the video of the release review (the user, 2026-12-30: "also bring the ball/bounce
 * overlays in"). The data is the overlay file that the run of the imported result saved (overlay-<stamp>.json, next to
 * result-<stamp>.json). [DetectOverlay] draws it with only the layers of the ball: the ball with its trail, the
 * calculated landings, and the seen bounces. The court lines, the poses, the other ball candidates and the shot panel
 * stay out.
 */
internal object ReviewBallData {
    /** The layers of the release review. */
    val LAYERS = setOf(OverlayLayer.BALL, OverlayLayer.LANDINGS, OverlayLayer.EVENTS)

    /** The overlay file of the result [resultFile] (a name in the detection folder of [projectDir]), or null: none. */
    fun fileOf(projectDir: File, resultFile: String): File? {
        val folder = File(projectDir, DetectImport.FOLDER)
        if (!resultFile.startsWith("result-")) return null
        return File(folder, resultFile.replaceFirst("result-", "overlay-")).takeIf { it.isFile }
    }

    /**
     * Reads [file] and keeps only the parts that the release review draws: the ball rows, the flights with no path, and
     * the events. The file of a match can have 10 MB or more, so the caller reads it in the background.
     */
    fun read(file: File): DetectOverlayData {
        val data = DetectOverlayData.read(file)
        return data.copy(court = emptyList(), ballOther = emptyList(), serves = emptyList(), poses = emptyList(), flights = data.flights.map { it.copy(curve = null) })
    }

    /** The overlay of [data] for the release review: the ball, the landings and the bounces only, with no texts. */
    fun overlayOf(data: DetectOverlayData, plan: () -> GeometryPlan?): DetectOverlay = DetectOverlay(data, plan).apply {
        layers = LAYERS
        eventKinds = setOf("bounce")
    }
}
