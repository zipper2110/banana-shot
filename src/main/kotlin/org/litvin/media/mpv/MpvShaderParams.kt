package org.litvin.media.mpv

import org.litvin.FfmpegColorAdjustmentStrategy
import org.litvin.ToneRange
import org.litvin.adjustments.AdjustmentsV1
import org.litvin.adjustments.ColorTimeline
import org.litvin.adjustments.GeometryPlan
import org.litvin.adjustments.GeometryTimeline
import org.litvin.adjustments.CropRect
import org.litvin.media.ReplayView
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.roundToInt

/**
 * Source video facts that the preview shader needs. mpv reports them after the file loads.
 * [width] and [height] are the size of the turned picture, as the user sees it and as the export makes it.
 * [quarterTurns] is the rotation tag, in clockwise quarter turns from the stored picture to the turned one.
 */
internal data class MpvVideoInfo(
    val width: Int,
    val height: Int,
    val colorMatrix: String? = null,
    val colorLevels: String? = null,
    val quarterTurns: Int = 0,
) {
    companion object {
        /** The facts from the mpv `video-params` values: the size of the stored picture and `rotate`, in clockwise degrees. */
        fun of(storedWidth: Int, storedHeight: Int, rotate: Int, colorMatrix: String?, colorLevels: String?): MpvVideoInfo {
            val turns = Math.floorMod((rotate / 90.0).roundToInt(), 4)
            val sideways = turns % 2 == 1
            return MpvVideoInfo(
                width = if (sideways) storedHeight else storedWidth,
                height = if (sideways) storedWidth else storedHeight,
                colorMatrix, colorLevels, turns,
            )
        }
    }
}

/**
 * Maps [AdjustmentsV1] to the `glsl-shader-opts` value of `tr-adjust.hook`.
 *
 * The color values come from [FfmpegColorAdjustmentStrategy], which also builds the export filters.
 * The values are rounded to 4 decimals, as FFmpegCommandBuilder writes them into the export command.
 * The geometry comes from [GeometryPlan], which the export also uses.
 */
internal object MpvShaderParams {
    private const val EPSILON = 1e-6

    /**
     * [cropEditing] true keeps the full rotated frame (no crop), for the Crop/Rotate editor. With a rotation, the
     * editor also shows the corners of the rotated frame around the frame ([GeometryPlan.editorView]).
     * [timeMs] is the source time of the frame. It selects the geometry and the colors of the change points (B-47).
     * [replay] is the zoom frame and the dip of a replay (B-50), or null for the normal picture.
     */
    fun build(
        adjustments: AdjustmentsV1,
        video: MpvVideoInfo?,
        cropEditing: Boolean = false,
        timeMs: Long = 0L,
        replay: ReplayView? = null,
    ): String {
        val fullRange = video?.colorLevels.equals("full", ignoreCase = true)
        val colors = ColorTimeline.at(adjustments, timeMs)
        val color = FfmpegColorAdjustmentStrategy.map(colors, if (fullRange) ToneRange.FULL else ToneRange.LIMITED)
        val contrast = if (color.hasEqualizerAdjustments) round4(color.contrast) else 1.0
        val saturation = if (color.hasEqualizerAdjustments) round4(color.saturation) else 1.0
        val brightnessLift = if (color.hasToneAdjustments) round4(color.brightnessLift) else 0.0
        val shadowsLift = if (color.hasToneAdjustments) round4(color.shadowsLift) else 0.0
        val highlightsLift = if (color.hasToneAdjustments) round4(color.highlightsLift) else 0.0
        val cbShift = if (color.hasTemperatureAdjustments) round4(color.cbShift) else 0.0
        val crShift = if (color.hasTemperatureAdjustments) round4(color.crShift) else 0.0

        val plan = GeometryTimeline.planAt(adjustments, timeMs, video?.width ?: 0, video?.height ?: 0)
        val rotation = plan.rotationDeg
        val crop = when {
            !cropEditing -> plan.crop
            video == null -> GeometryPlan.FULL_FRAME
            else -> GeometryPlan.editorView(rotation, video.width, video.height)
        }
        val background = adjustments.backgroundRgb
        val geometryActive = plan.hasRotation || crop != GeometryPlan.FULL_FRAME
        val colorActive = color.hasEqualizerAdjustments || color.hasToneAdjustments || color.hasTemperatureAdjustments
        val (kr, kb) = matrixCoefficients(video?.colorMatrix)
        // The crop editor shows the full frame, so a replay zoom does not apply there.
        val view = replay?.takeIf { !cropEditing && !it.isNormal }
        val zoomWidth = view?.zoomWidth?.coerceIn(0.01, 1.0) ?: 1.0
        val zoomX = view?.zoomX?.coerceIn(0.0, 1.0 - zoomWidth) ?: 0.0
        val zoomY = view?.zoomY?.coerceIn(0.0, 1.0 - zoomWidth) ?: 0.0
        val dip = view?.dip?.coerceIn(0.0, 1.0) ?: 0.0

        val values = linkedMapOf(
            "tr_active" to if (geometryActive || colorActive || view != null) "1" else "0",
            "tr_contrast" to fmt(contrast),
            "tr_saturation" to fmt(saturation),
            "tr_brightness_lift" to fmt(brightnessLift),
            "tr_shadows_lift" to fmt(shadowsLift),
            "tr_highlights_lift" to fmt(highlightsLift),
            "tr_cb_shift" to fmt(cbShift),
            "tr_cr_shift" to fmt(crShift),
            "tr_rotation_deg" to fmt(rotation),
            "tr_crop_x" to fmt(crop.x),
            "tr_crop_y" to fmt(crop.y),
            "tr_crop_w" to fmt(crop.width),
            "tr_crop_h" to fmt(crop.height),
            "tr_bg_r" to fmt(((background shr 16) and 0xFF) / 255.0),
            "tr_bg_g" to fmt(((background shr 8) and 0xFF) / 255.0),
            "tr_bg_b" to fmt((background and 0xFF) / 255.0),
            "tr_kr" to fmt(kr),
            "tr_kb" to fmt(kb),
            "tr_full_range" to if (fullRange) "1" else "0",
            "tr_zoom_x" to fmt(zoomX),
            "tr_zoom_y" to fmt(zoomY),
            "tr_zoom_w" to fmt(zoomWidth),
            "tr_dip" to fmt(dip),
            "tr_dip_white" to if (view?.dipWhite == true) "1" else "0",
            "tr_turn" to (video?.quarterTurns ?: 0).toString(),
        )
        return values.entries.joinToString(",") { "${it.key}=${it.value}" }
    }

    /** Returns the crop rectangle as fractions of the frame, in the space of the rotated frame. */
    internal fun cropRect(adjustments: AdjustmentsV1, rotationDeg: Double, video: MpvVideoInfo): CropRect =
        GeometryPlan.of(adjustments.copy(rotationDeg = rotationDeg.toFloat()), video.width, video.height).crop

    /** Kr and Kb of the Y'CbCr matrix, from the mpv `video-params/colormatrix` names. */
    internal fun matrixCoefficients(colorMatrix: String?): Pair<Double, Double> = when {
        colorMatrix == null -> 0.2126 to 0.0722
        colorMatrix.startsWith("bt.2020") -> 0.2627 to 0.0593
        colorMatrix == "bt.601" -> 0.299 to 0.114
        colorMatrix == "smpte-240m" -> 0.212 to 0.087
        colorMatrix == "fcc" -> 0.30 to 0.11
        else -> 0.2126 to 0.0722
    }

    private fun round4(value: Double): Double = round(value * 10_000.0) / 10_000.0

    private fun fmt(value: Double): String {
        val clean = if (abs(value) < EPSILON) 0.0 else value
        return String.format(Locale.US, "%.6f", clean)
    }
}
