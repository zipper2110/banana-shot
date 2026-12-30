package org.litvin.autodetect

import java.io.File

// A197: the overlay data of the lab script (overlay.json; lab only).

/** The court lines of a part of the video. Each line is x1, y1, x2, y2 in px of the overlay frame. */
data class OverlayCourt(val t0: Double = 0.0, val t1: Double = 0.0, val lines: List<List<Double>> = emptyList(), val net: List<Double> = emptyList())

/** A fitted ball flight: its time range, its landing point in the image, and the speed at its start. */
data class OverlayFlight(
    val t0: Double = 0.0,
    val t1: Double = 0.0,
    val landT: Double? = null,
    val land: List<Double>? = null,
    val speedKmh: Double = 0.0,
    val good: Boolean = false,
    /** True when the ball goes to the far end. */
    val toFar: Boolean? = null,
    /** The start point of the flight on the court: x across, y along (0 at the net), z up, in m. */
    val start: List<Double>? = null,
    /** The landing point on the court: x, y in m. */
    val landM: List<Double>? = null,
    /** The height of the ball over the net line, in m. */
    val netZ: Double? = null,
    /**
     * The path of the fit in the image: rows of time (s), x, y (px). It goes from the start of the flight to its
     * bounce or its landing. The part after [curveObsEnd] (the time of the last detection) is a prediction.
     */
    val curve: List<List<Double>>? = null,
    val curveObsEnd: Double? = null,
    /** True when the shot chain uses this flight. Null in an older file. */
    val used: Boolean? = null,
    /** The index in [DetectOverlayData.events] of the seen bounce at the landing of this flight, or null: not seen. */
    val bounceEv: Int? = null,
    /** The index in [DetectOverlayData.events] of the event that ends the track of this flight, or null. */
    val ev1: Int? = null,
)

/**
 * An event of the ball: "bounce" (the ball touches the court), "hit" (a player hits it), "net" (the ball stops at the
 * net), "cord" (the ball touches the net and goes over), "end" (the track ends). [px] is the place in the image,
 * [court] the place on the court in m (x across, y along, 0 at the net). [conf] is 0 to 1. [src] names the evidence.
 */
data class OverlayEvent(
    val t: Double = 0.0,
    val kind: String = "",
    val px: List<Double>? = null,
    val court: List<Double>? = null,
    val conf: Double? = null,
    val src: String? = null,
    val toFar: Boolean? = null,
)

data class OverlayServe(val t: Double = 0.0, val near: Boolean = false, val kind: String? = null, val speedKmh: Double = 0.0)

/**
 * The data that the app draws on the preview (`overlay.json` of the lab script). The image points are px of a
 * [width] x [height] frame, the source frame of the video with no rotation and no crop. [ball] has one row for each
 * frame with a detection: time in seconds, x, y. The rows are in time order. [poses] has one row for each person on
 * each picture of the pose stage (one picture each second): time in seconds, then x, y of the 17 COCO body points.
 * A point that the pose model did not see is -1, -1. The rows are in time order.
 */
data class DetectOverlayData(
    val version: Int = 1,
    val width: Int = 1920,
    val height: Int = 1080,
    val court: List<OverlayCourt> = emptyList(),
    val ball: List<List<Double>> = emptyList(),
    /** The candidates of the ball detector that are not the ball of a flight: rows of time (s), x, y (px), peak. */
    val ballOther: List<List<Double>> = emptyList(),
    val flights: List<OverlayFlight> = emptyList(),
    val serves: List<OverlayServe> = emptyList(),
    val poses: List<List<Double>> = emptyList(),
    val events: List<OverlayEvent> = emptyList(),
) {
    companion object {
        fun read(file: File): DetectOverlayData = DetectJson.mapper.readValue(file, DetectOverlayData::class.java)
    }
}
