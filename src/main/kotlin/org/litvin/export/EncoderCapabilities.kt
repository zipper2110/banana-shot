package org.litvin.export

import org.litvin.FFmpegCapabilities
import org.litvin.i18n.tr

/** The H.264 encoders that the export can use. [jobLabel] is the value that FFmpegCommandBuilder reads. */
enum class ExportEncoder(
    val id: String,
    val title: String,
    val jobLabel: String,
    private val descriptionKey: String,
    val hardware: Boolean,
) {
    NVENC("h264_nvenc", "NVIDIA NVENC", "H.264 (NVENC)", "export.encoder.nvenc", hardware = true),
    AMF("h264_amf", "AMD AMF", "H.264 (AMF)", "export.encoder.amf", hardware = true),
    QSV("h264_qsv", "Intel Quick Sync", "H.264 (QSV)", "export.encoder.qsv", hardware = true),
    /** The media engine of Apple silicon (B-13). */
    VIDEOTOOLBOX("h264_videotoolbox", "Apple VideoToolbox", "H.264 (VideoToolbox)", "export.encoder.videotoolbox", hardware = true),
    SOFTWARE("libx264", "Software (x264)", "H.264 (libx264)", "export.encoder.software", hardware = false),
    ;

    val description: String get() = tr(descriptionKey)

    /**
     * True when this encoder can make a picture of [width] x [height]. The H.264 hardware encoders of NVIDIA and Intel
     * refuse a side of more than 4096 pixels, and NVIDIA also a very small picture (measured on 2027-01-01). AMD and
     * Apple get the same limits. Intel also refuses more than 172 frames per second at each size, for example the slow
     * motion video of a phone. The software encoder has no such limits.
     */
    fun supports(width: Int, height: Int, framesPerSecond: Double? = null): Boolean = when {
        !hardware -> true
        maxOf(width, height) > MAX_HARDWARE_SIDE || minOf(width, height) < MIN_HARDWARE_SIDE -> false
        else -> this != QSV || framesPerSecond == null || framesPerSecond <= MAX_QSV_FRAME_RATE
    }

    /** This encoder, or the software encoder when this one cannot make a video of [width] x [height] and this frame rate. */
    fun forVideo(width: Int, height: Int, framesPerSecond: Double? = null): ExportEncoder =
        if (supports(width, height, framesPerSecond)) this else SOFTWARE

    /** This encoder, or the software encoder when this one cannot make the video of [target] from [source]. */
    fun forTarget(target: ExportVideoTarget, source: ExportSourceInfo): ExportEncoder =
        forVideo(target.resolution.width, target.resolution.height, (target.frameRate ?: source.frameRate)?.framesPerSecond)

    companion object {
        private const val MAX_HARDWARE_SIDE = 4096
        private const val MIN_HARDWARE_SIDE = 160
        private const val MAX_QSV_FRAME_RATE = 172.0

        fun fromId(id: String?): ExportEncoder? = entries.firstOrNull { it.id == id }
    }
}

/**
 * Result of the encoder detection.
 * [availableIds] has only the encoders that passed a test encode on this computer.
 */
data class EncoderCapabilities(
    val availableIds: Set<String>,
    val preferredId: String?,
    val gpuNames: List<String> = emptyList(),
) {
    /** The encoders to show: the preferred one first, then the other hardware encoders, then software. */
    val options: List<ExportEncoder>
        get() {
            val hardware = ExportEncoder.entries.filter { it.hardware && it.id in availableIds }
            return hardware.sortedByDescending { it.id == preferredId } + ExportEncoder.SOFTWARE
        }

    /** The encoder that the export uses by default. Software encoding works everywhere. */
    val best: ExportEncoder
        get() = ExportEncoder.fromId(preferredId)?.takeIf { it in options } ?: ExportEncoder.SOFTWARE

    companion object {
        val NONE = EncoderCapabilities(emptySet(), null)

        /** Runs ffmpeg, and PowerShell on Windows. It takes some seconds, so do not call it on the UI thread. */
        fun production(): EncoderCapabilities {
            val listed = try {
                FFmpegCapabilities.h264Encoders()
            } catch (_: Throwable) {
                emptySet()
            }
            val working = listed.filter { id ->
                id == ExportEncoder.SOFTWARE.id || FFmpegCapabilities.canEncode(id)
            }.toSet()
            val gpuNames = try {
                FFmpegCapabilities.videoAdapters()
            } catch (_: Throwable) {
                emptyList()
            }
            val preferred = try {
                FFmpegCapabilities.preferredH264Encoder(working, gpuNames.joinToString("\n"))
            } catch (_: Throwable) {
                null
            }
            return EncoderCapabilities(working, preferred, gpuNames)
        }
    }
}
