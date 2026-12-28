package org.litvin.media.mpv

import org.litvin.FFmpegCommandBuilder
import org.litvin.ExportPreset
import org.litvin.adjustments.AdjustmentsV1
import org.litvin.adjustments.WhiteBalanceV1
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MpvShaderParamsTest {
    private val video = MpvVideoInfo(3840, 2160, "bt.709", "limited")

    private fun parse(opts: String): Map<String, String> =
        opts.split(",").associate { it.substringBefore("=") to it.substringAfter("=") }

    @Test
    fun `the fill color goes to the shader as R'G'B' fractions`() {
        val values = parse(MpvShaderParams.build(AdjustmentsV1(rotationDeg = 5.0f, backgroundColor = "#FF8000"), video))

        assertEquals("1.000000", values["tr_bg_r"])
        assertEquals(String.format(java.util.Locale.US, "%.6f", 128 / 255.0), values["tr_bg_g"])
        assertEquals("0.000000", values["tr_bg_b"])
    }

    @Test
    fun `the editor shows the corners of the rotated frame around the frame`() {
        val straight = parse(MpvShaderParams.build(AdjustmentsV1(zoom = 1.5f), video, cropEditing = true))
        val rotated = parse(MpvShaderParams.build(AdjustmentsV1(rotationDeg = 90.0f), video, cropEditing = true))

        assertEquals("0.000000", straight["tr_crop_x"])
        assertEquals("1.000000", straight["tr_crop_w"])
        // At 90°, the 16:9 frame stands upright, so the editor shows 16/9 of the frame height.
        assertEquals(16.0 / 9.0, rotated.getValue("tr_crop_h").toDouble(), 1e-6)
        assertEquals((1.0 - 16.0 / 9.0) / 2.0, rotated.getValue("tr_crop_y").toDouble(), 1e-6)
    }

    @Test
    fun `the rotation tag of the video goes to the shader as quarter turns, with the size of the turned picture`() {
        fun info(rotate: Int) = MpvVideoInfo.of(3840, 2160, rotate, "bt.709", "limited")

        assertEquals(video, info(0))
        assertEquals(MpvVideoInfo(3840, 2160, "bt.709", "limited", quarterTurns = 2), info(180))
        assertEquals(info(180), info(-180))
        assertEquals(MpvVideoInfo(2160, 3840, "bt.709", "limited", quarterTurns = 1), info(90))
        assertEquals(MpvVideoInfo(2160, 3840, "bt.709", "limited", quarterTurns = 3), info(270))

        val zoom = AdjustmentsV1(zoom = 2.0f, panX = 0.5f)
        val straight = parse(MpvShaderParams.build(zoom, info(0)))
        val turned = parse(MpvShaderParams.build(zoom, info(180)))
        assertEquals("0", straight["tr_turn"])
        assertEquals("2", turned["tr_turn"])
        assertEquals(straight - "tr_turn", turned - "tr_turn")
        // The tag alone needs no shader pass: mpv turns the picture.
        assertEquals("0", parse(MpvShaderParams.build(AdjustmentsV1(), info(180)))["tr_active"])
    }

    @Test
    fun `identity adjustments disable the shader pass`() {
        val values = parse(MpvShaderParams.build(AdjustmentsV1(), video))

        assertEquals("0", values["tr_active"])
        assertEquals("1.000000", values["tr_contrast"])
        assertEquals("0.000000", values["tr_brightness_lift"])
        assertEquals("0.000000", values["tr_cb_shift"])
        assertEquals("1.000000", values["tr_crop_w"])
    }

    @Test
    fun `color values are the same values that the export eq and lutyuv filters receive`() {
        val adjustments = AdjustmentsV1(
            brightness = 1.3f,
            contrast = 1.45f,
            saturation = 1.2f,
            shadows = 0.4f,
            highlights = -0.6f,
            whiteBalance = WhiteBalanceV1(temperature = 0.1f),
        )
        val values = parse(MpvShaderParams.build(adjustments, video))
        val export = FFmpegCommandBuilder.build(
            FFmpegCommandBuilder.BuildParams(
                sourcePath = "in.mp4",
                outputPath = "out.mp4",
                preset = ExportPreset(id = "balanced", label = "Balanced"),
                outWidth = 1920,
                outHeight = 1080,
                idleTrim = false,
                adjustments = adjustments,
            )
        ).args
        val vf = export[export.indexOf("-vf") + 1]
        val eq = Regex("eq=contrast=([-0-9.]+):saturation=([-0-9.]+)").find(vf)!!.groupValues
        val lut = Regex("""lutyuv=y='round\(val\+([-0-9.]+)\+([-0-9.]+)\*.*\+([-0-9.]+)\*.*':u='round\(val\+([-0-9.]+)\)':v='round\(val\+([-0-9.]+)\)'""")
            .find(vf)!!.groupValues

        assertEquals("1", values["tr_active"])
        assertEquals(eq[1].toDouble(), values.getValue("tr_contrast").toDouble(), 1e-9)
        assertEquals(eq[2].toDouble(), values.getValue("tr_saturation").toDouble(), 1e-9)
        assertEquals(lut[1].toDouble(), values.getValue("tr_brightness_lift").toDouble(), 1e-9)
        assertEquals(lut[2].toDouble(), values.getValue("tr_shadows_lift").toDouble(), 1e-9)
        assertEquals(lut[3].toDouble(), values.getValue("tr_highlights_lift").toDouble(), 1e-9)
        assertEquals(lut[4].toDouble(), values.getValue("tr_cb_shift").toDouble(), 1e-9)
        assertEquals(lut[5].toDouble(), values.getValue("tr_cr_shift").toDouble(), 1e-9)
    }

    @Test
    fun `rotation alone activates the pass and keeps the full frame`() {
        val values = parse(MpvShaderParams.build(AdjustmentsV1(rotationDeg = 5.0f), video))

        assertEquals("1", values["tr_active"])
        assertEquals("0.000000", values["tr_crop_x"])
        assertEquals("1.000000", values["tr_crop_w"])
    }

    @Test
    fun `rotation of an older project keeps the full inscribed crop`() {
        val values = parse(MpvShaderParams.build(AdjustmentsV1(rotationDeg = 5.0f, version = 1), video))

        assertEquals("1", values["tr_active"])
        assertEquals(5.0, values.getValue("tr_rotation_deg").toDouble(), 1e-9)
        // The crop is the largest centered 16:9 rectangle inside the rotated frame (3334 px wide at 5 degrees).
        assertEquals(3334.0 / 3840.0, values.getValue("tr_crop_w").toDouble(), 0.001)
        val x = values.getValue("tr_crop_x").toDouble()
        // Centered within 2 source pixels (the crop snaps to even pixels).
        assertEquals((1.0 - values.getValue("tr_crop_w").toDouble()) / 2.0, x, 2.0 / 3840.0)
    }

    @Test
    fun `zoom and pan give an off-center crop rectangle`() {
        val adjustments = AdjustmentsV1(zoom = 2.0f, panX = 1.0f, panY = 1.0f)
        val crop = MpvShaderParams.cropRect(adjustments, 0.0, video)

        assertEquals(0.5, crop.width, 1e-9)
        assertEquals(0.5, crop.height, 1e-9)
        assertEquals(0.5, crop.x, 1e-9) // pan right
        assertEquals(0.0, crop.y, 1e-9) // pan up
    }

    @Test
    fun `geometry waits for the video size`() {
        val values = parse(MpvShaderParams.build(AdjustmentsV1(zoom = 2.0f), null))

        assertEquals("1.000000", values["tr_crop_w"])
        assertEquals("0", values["tr_active"])
    }

    @Test
    fun `matrix coefficients follow the mpv color matrix name`() {
        assertEquals(0.2126 to 0.0722, MpvShaderParams.matrixCoefficients("bt.709"))
        assertEquals(0.2627 to 0.0593, MpvShaderParams.matrixCoefficients("bt.2020-ncl"))
        assertEquals(0.299 to 0.114, MpvShaderParams.matrixCoefficients("bt.601"))
        val full = parse(MpvShaderParams.build(AdjustmentsV1(), video.copy(colorLevels = "full")))
        assertTrue(full["tr_full_range"] == "1")
    }

    @Test
    fun `a replay view turns the shader on with the zoom frame and the dip`() {
        val view = org.litvin.media.ReplayView(zoomX = 0.25, zoomY = 0.2, zoomWidth = 0.5, dip = 0.4, dipWhite = true)
        val values = parse(MpvShaderParams.build(AdjustmentsV1(), video, replay = view))

        assertEquals("1", values["tr_active"])
        assertEquals("0.250000", values["tr_zoom_x"])
        assertEquals("0.200000", values["tr_zoom_y"])
        assertEquals("0.500000", values["tr_zoom_w"])
        assertEquals("0.400000", values["tr_dip"])
        assertEquals("1", values["tr_dip_white"])

        // The crop editor shows the full frame without the replay.
        val editing = parse(MpvShaderParams.build(AdjustmentsV1(), video, cropEditing = true, replay = view))
        assertEquals("1.000000", editing["tr_zoom_w"])
        assertEquals("0.000000", editing["tr_dip"])
    }
}
