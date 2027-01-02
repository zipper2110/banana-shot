package org.litvin.export

import org.litvin.media.SourceVideo
import java.util.concurrent.TimeUnit

/** Video properties of the source file. A null field means that ffprobe did not report it. */
data class ExportSourceInfo(
    val resolution: ExportResolution? = null,
    val frameRate: ExportFrameRate? = null,
    val bitrate: ExportSourceBitrate? = null,
    val durationMs: Long? = null,
    /** Frames divided by duration. It differs from [frameRate] when the frame rate of the source changes. */
    val averageFrameRate: ExportFrameRate? = null,
) {
    /**
     * True when the source has a variable frame rate. Phones do this: for example, they record
     * at 60 fps and change to 30 fps when the light gets low or the phone gets hot.
     */
    val variableFrameRate: Boolean
        get() {
            val nominal = frameRate?.framesPerSecond ?: return false
            val average = averageFrameRate?.framesPerSecond ?: return false
            return kotlin.math.abs(nominal - average) / nominal > 0.01
        }

    companion object {
        val UNKNOWN = ExportSourceInfo()
    }
}

object ExportSourceProbe {
    /** Reads the size, pixel shape, frame rate, bitrate and duration of the source with one ffprobe call. */
    fun probe(sourcePath: String, ffprobeExecutable: String): ExportSourceInfo {
        val source = SourceVideo.of(sourcePath)
        if (!source.isJoined) return probeFile(sourcePath, ffprobeExecutable)
        // The files are read at the same time, because the user waits for the result.
        val files = source.files.parallelStream().map { probeFile(it, ffprobeExecutable) }.toList()
        return combine(files).copy(durationMs = source.durationMs)
    }

    /**
     * The properties of a source of several files (B-49): the ones of its first file. With different frame rates
     * (B-100), the frame rate and the bitrate are the highest of all files, so that the first file does not limit
     * the export.
     */
    internal fun combine(files: List<ExportSourceInfo>): ExportSourceInfo {
        val first = files.first()
        val rates = files.mapNotNull { it.frameRate?.framesPerSecond }.distinct()
        if (rates.isEmpty() || rates == listOf(first.frameRate?.framesPerSecond)) return first
        val fastest = files.maxBy { it.frameRate?.framesPerSecond ?: 0.0 }
        return first.copy(
            frameRate = fastest.frameRate,
            averageFrameRate = fastest.averageFrameRate,
            bitrate = files.mapNotNull { it.bitrate }.maxByOrNull { it.bitsPerSecond },
        )
    }

    private fun probeFile(sourcePath: String, ffprobeExecutable: String): ExportSourceInfo {
        return try {
            val process = ProcessBuilder(
                ffprobeExecutable,
                "-v", "error",
                "-select_streams", "v:0",
                "-show_entries", "stream=width,height,sample_aspect_ratio,avg_frame_rate,r_frame_rate,bit_rate:stream_side_data=rotation:format=duration,bit_rate",
                "-of", "flat",
                sourcePath,
            ).redirectErrorStream(true).start()
            // The output has only a few short lines, so it cannot fill the pipe before the process ends.
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return ExportSourceInfo.UNKNOWN
            }
            if (process.exitValue() != 0) return ExportSourceInfo.UNKNOWN
            parseFlat(process.inputStream.bufferedReader().use { it.readText() })
        } catch (_: Throwable) {
            ExportSourceInfo.UNKNOWN
        }
    }

    /** Parses the `-of flat` output of ffprobe, for example `streams.stream.0.width=1920`. */
    fun parseFlat(output: String): ExportSourceInfo {
        val values = output.lineSequence()
            .mapNotNull { line ->
                val separator = line.indexOf('=')
                if (separator <= 0) return@mapNotNull null
                line.substring(0, separator).trim() to line.substring(separator + 1).trim().removeSurrounding("\"")
            }
            .toMap()
        fun stream(key: String) = values["streams.stream.0.$key"]

        val width = stream("width")?.toIntOrNull()?.takeIf { it > 0 }
        val height = stream("height")?.toIntOrNull()?.takeIf { it > 0 }
        // FFmpeg turns the frames of a phone video with a rotation tag, so the size is the turned size. With the stored
        // size, an upright 4K video had a picture of 3840x6826, and no hardware encoder can make that.
        val rotation = values.entries.firstOrNull { ".side_data" in it.key && it.key.endsWith(".rotation") }?.value
        val resolution = if (width != null && height != null) {
            ExportResolutionProbe.turned(width, height, SampleAspect.parse(stream("sample_aspect_ratio")), rotation?.toDoubleOrNull()).resolution
        } else {
            null
        }
        // r_frame_rate is the nominal rate, for example 60 for a phone video that changes between 60 and 30 fps.
        // The average of such a video (for example 36.9) is not a real rate, and an export at that
        // constant rate would drop and repeat frames. Some files report a time base such as 90000
        // as r_frame_rate, so the average replaces values that are too high to be a real rate.
        val averageFrameRate = stream("avg_frame_rate")?.let(ExportFrameRates::parse)
        val frameRate = stream("r_frame_rate")?.let(ExportFrameRates::parse)
            ?.takeIf { it.framesPerSecond <= MAX_NOMINAL_FPS }
            ?.let { realRate(it, averageFrameRate) }
            ?: averageFrameRate
        // Matroska and some other containers record only the container bitrate.
        val bitrate = ExportSourceBitrates.parse(stream("bit_rate"))
            ?: ExportSourceBitrates.parse(values["format.bit_rate"])
        val durationMs = values["format.duration"]?.toDoubleOrNull()
            ?.takeIf { it.isFinite() && it > 0 }
            ?.let { (it * 1000).toLong() }
        return ExportSourceInfo(resolution, frameRate, bitrate, durationMs, averageFrameRate)
    }

    /**
     * The nominal rate, or a lower one when the video has far fewer frames. An iPhone 4 video with 24.3 frames per second
     * reports 120 (2027-01-03). An export at 120 fps takes some times longer and adds no picture. A phone video that
     * changes between 60 and 30 fps keeps 60.
     */
    private fun realRate(nominal: ExportFrameRate, average: ExportFrameRate?): ExportFrameRate {
        if (average == null || nominal.framesPerSecond <= 60.0 || nominal.framesPerSecond <= average.framesPerSecond * MAX_RATE_CHANGE) return nominal
        return COMMON_RATES.mapNotNull(ExportFrameRates::parse).firstOrNull { it.framesPerSecond >= average.framesPerSecond } ?: nominal
    }

    private const val MAX_NOMINAL_FPS = 240.0
    private const val MAX_RATE_CHANGE = 2.1
    private val COMMON_RATES = listOf("30/1", "60/1", "120/1")
}
