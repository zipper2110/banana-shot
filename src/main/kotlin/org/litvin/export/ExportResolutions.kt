package org.litvin.export

import org.litvin.media.SourceVideo
import org.litvin.ToneRange
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * The size of the source frames after the rotation tag, as the user sees them and as ffmpeg gives them to the filters.
 * [quarterTurns] is the tag, in clockwise quarter turns from the stored picture to the turned one.
 */
data class TurnedSource(val resolution: ExportResolution, val quarterTurns: Int)

object ExportResolutionProbe {
    /** The size after the rotation tag: a phone video of 3840x2160 with a tag of 90 degrees has 2160x3840. */
    fun probe(sourcePath: String, ffprobeExecutable: String): ExportResolution? =
        probeTurned(sourcePath, ffprobeExecutable)?.resolution

    fun probeTurned(sourcePath: String, ffprobeExecutable: String): TurnedSource? {
        return try {
            val process = ProcessBuilder(
                ffprobeExecutable, "-v", "error", "-select_streams", "v:0",
                "-show_entries", "stream=width,height,sample_aspect_ratio:stream_side_data=rotation", "-of", "csv=p=0", SourceVideo.of(sourcePath).firstFile,
            ).redirectErrorStream(true).start()
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return null
            }
            if (process.exitValue() != 0) return null
            parseTurned(process.inputStream.bufferedReader().use { it.readText() })
        } catch (_: Throwable) {
            null
        }
    }

    internal fun parse(output: String): ExportResolution? = parseTurned(output)?.resolution

    /**
     * Parses the `csv=p=0` output of ffprobe, for example `720,486,40:33`, or `3840,2160,1:1,-90` with a rotation tag.
     * ffprobe gives the rotation counterclockwise: -90 is one clockwise quarter turn.
     */
    internal fun parseTurned(output: String): TurnedSource? {
        val fields = output.lineSequence().firstOrNull()?.trim()?.split(',') ?: return null
        val width = fields.getOrNull(0)?.trim()?.toIntOrNull()?.takeIf { it > 0 } ?: return null
        val height = fields.getOrNull(1)?.trim()?.toIntOrNull()?.takeIf { it > 0 } ?: return null
        val rotation = fields.drop(3).firstNotNullOfOrNull { it.trim().toDoubleOrNull() }
        return turned(width, height, SampleAspect.parse(fields.getOrNull(2)), rotation)
    }

    /** The size of the frames after the turn of the rotation tag. [rotation] is the value of ffprobe, or null for no tag. */
    internal fun turned(width: Int, height: Int, aspect: SampleAspect, rotation: Double?): TurnedSource {
        val turns = Math.floorMod((-(rotation ?: 0.0) / 90.0).roundToInt(), 4)
        val resolution = if (turns % 2 == 1) {
            ExportResolution(ExportVideoOptions.resolutionLabel(height, width), height, width, SampleAspect(aspect.den, aspect.num))
        } else {
            ExportResolution(ExportVideoOptions.resolutionLabel(width, height), width, height, aspect)
        }
        return TurnedSource(resolution, turns)
    }
}

/**
 * Reads the luma range of the source video for the shadows/highlights curve.
 * A "pc" color range or a "yuvj" pixel format is full range. Anything else, and a failed probe, is limited range.
 */
object SourceToneRangeProbe {
    fun probe(sourcePath: String, ffprobeExecutable: String): ToneRange {
        return try {
            val process = ProcessBuilder(
                ffprobeExecutable, "-v", "error", "-select_streams", "v:0",
                "-show_entries", "stream=pix_fmt,color_range", "-of", "default=nw=1", SourceVideo.of(sourcePath).firstFile,
            ).redirectErrorStream(true).start()
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return ToneRange.LIMITED
            }
            if (process.exitValue() != 0) return ToneRange.LIMITED
            val output = process.inputStream.bufferedReader().use { it.readText() }
            parse(output)
        } catch (_: Throwable) {
            ToneRange.LIMITED
        }
    }

    /** Parses the `key=value` lines of the ffprobe output. */
    internal fun parse(output: String): ToneRange {
        val entries = output.lineSequence()
            .mapNotNull { line -> line.trim().split('=', limit = 2).takeIf { it.size == 2 } }
            .associate { (key, value) -> key to value }
        val full = entries["color_range"] == "pc" || entries["pix_fmt"].orEmpty().startsWith("yuvj")
        return if (full) ToneRange.FULL else ToneRange.LIMITED
    }
}

/**
 * Finds if the source has interlaced video. Many camcorders record each picture as two fields, one after the other.
 * Without a filter, motion then shows thin horizontal lines. A failed probe returns false.
 * A source of several files is interlaced when one of its files is: the filter changes only interlaced pictures.
 */
object SourceInterlaceProbe {
    private val FIELD_ORDERS = setOf("tt", "bb", "tb", "bt")

    fun probe(sourcePath: String, ffprobeExecutable: String): Boolean =
        SourceVideo.of(sourcePath).files.any { probeFile(it, ffprobeExecutable) }

    private fun probeFile(path: String, ffprobeExecutable: String): Boolean {
        return try {
            val process = ProcessBuilder(
                ffprobeExecutable, "-v", "error", "-select_streams", "v:0",
                "-show_entries", "stream=field_order", "-of", "csv=p=0", path,
            ).redirectErrorStream(true).start()
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return false
            }
            process.exitValue() == 0 && parse(process.inputStream.bufferedReader().use { it.readText() })
        } catch (_: Throwable) {
            false
        }
    }

    /** Parses the `csv=p=0` output of ffprobe. A transport stream can give the line two times, with a comma at the end. */
    internal fun parse(output: String): Boolean = output.lineSequence().any { it.trim().trimEnd(',') in FIELD_ORDERS }
}

/**
 * Finds if the source has an audio stream. A camera or a screen recorder can write a video with no audio.
 * A failed probe returns true, so the export uses the source audio as before.
 * A source of several files has audio when one of its files has audio ([SourceMix.silentFiles] has the others, B-100).
 */
object SourceAudioProbe {
    fun probe(sourcePath: String, ffprobeExecutable: String): Boolean =
        SourceVideo.of(sourcePath).files.any { probeFile(it, ffprobeExecutable) }

    private fun probeFile(path: String, ffprobeExecutable: String): Boolean {
        return try {
            val process = ProcessBuilder(
                ffprobeExecutable, "-v", "error", "-select_streams", "a",
                "-show_entries", "stream=codec_type", "-of", "csv=p=0", path,
            ).redirectErrorStream(true).start()
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return true
            }
            if (process.exitValue() != 0) return true
            parse(process.inputStream.bufferedReader().use { it.readText() })
        } catch (_: Throwable) {
            true
        }
    }

    /** Parses the `csv=p=0` output of ffprobe: one `audio` line for each audio stream. */
    internal fun parse(output: String): Boolean = output.lineSequence().any { it.trim() == "audio" }
}

/**
 * Finds the sample rate of the first audio stream of the source. The slow sound of a replay (B-50) changes the
 * rate and then converts back to it. A failed probe returns [DEFAULT_RATE].
 */
object SourceSampleRateProbe {
    const val DEFAULT_RATE = 48000

    fun probe(sourcePath: String, ffprobeExecutable: String): Int {
        return try {
            val process = ProcessBuilder(
                ffprobeExecutable, "-v", "error", "-select_streams", "a:0",
                "-show_entries", "stream=sample_rate", "-of", "csv=p=0", SourceVideo.of(sourcePath).firstFile,
            ).redirectErrorStream(true).start()
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return DEFAULT_RATE
            }
            if (process.exitValue() != 0) return DEFAULT_RATE
            parse(process.inputStream.bufferedReader().use { it.readText() })
        } catch (_: Throwable) {
            DEFAULT_RATE
        }
    }

    /** Parses the `csv=p=0` output of ffprobe: the sample rate on the first line. */
    internal fun parse(output: String): Int =
        output.lineSequence().firstNotNullOfOrNull { it.trim().trimEnd(',').toIntOrNull()?.takeIf { rate -> rate > 0 } }
            ?: DEFAULT_RATE
}

/**
 * Finds the end of the first video stream of the source, in milliseconds from the start of the file.
 *
 * The statistics card freezes the last frame of the video. The audio stream of a file can be longer than the video
 * stream (many phones and cameras write such files). Then the end of the file is not the end of the video, and a
 * window at the end of the file has no video frame. A failed probe returns null.
 */
object SourceVideoEndProbe {
    fun probe(sourcePath: String, ffprobeExecutable: String): Long? {
        // A source of several files (B-49) ends with its last file.
        val source = SourceVideo.of(sourcePath)
        val lastPart = source.parts.lastOrNull() ?: return probeFile(sourcePath, ffprobeExecutable)
        return probeFile(lastPart.path, ffprobeExecutable)?.let { lastPart.offsetMs + it }
    }

    private fun probeFile(sourcePath: String, ffprobeExecutable: String): Long? {
        return try {
            val process = ProcessBuilder(
                ffprobeExecutable, "-v", "error", "-select_streams", "v:0",
                "-show_entries", "stream=start_time,duration:format=start_time", "-of", "default=nw=1", sourcePath,
            ).redirectErrorStream(true).start()
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return null
            }
            if (process.exitValue() != 0) return null
            parse(process.inputStream.bufferedReader().use { it.readText() })
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Parses the `key=value` lines of the ffprobe output. The stream lines come before the format line.
     * An input seek of ffmpeg counts from the start time of the file, so the result does too.
     * A missing stream duration (for example in some MKV files) gives null.
     */
    internal fun parse(output: String): Long? {
        val values = output.lineSequence()
            .mapNotNull { line -> line.trim().split('=', limit = 2).takeIf { it.size == 2 } }
            .map { (key, value) -> key to value.toDoubleOrNull()?.takeIf { it.isFinite() } }
            .toList()
        val duration = values.firstOrNull { it.first == "duration" }?.second?.takeIf { it > 0.0 } ?: return null
        // The first start_time is the one of the stream, the second is the one of the file. "N/A" counts as 0.
        val starts = values.filter { it.first == "start_time" }.map { it.second ?: 0.0 }
        val streamStart = starts.getOrNull(0) ?: 0.0
        val fileStart = starts.getOrNull(1) ?: 0.0
        return ((streamStart + duration - fileStart) * 1000.0).toLong().takeIf { it > 0L }
    }

    /**
     * The source time after the still frame of a statistics card. [requestedMs] is the end of the trim, or null for
     * the end of the source. The result is never after [videoEndMs]. With no [videoEndMs], it is [requestedMs].
     */
    fun stillFrameAtMs(requestedMs: Long?, videoEndMs: Long?): Long? = when {
        videoEndMs == null -> requestedMs
        requestedMs == null -> videoEndMs
        else -> minOf(requestedMs, videoEndMs)
    }
}
