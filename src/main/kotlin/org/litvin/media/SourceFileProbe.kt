package org.litvin.media

import io.github.oshai.kotlinlogging.KotlinLogging
import org.litvin.ApplicationLayout
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * The picture of one video file (B-100): the first video stream that is not a cover picture.
 * [frameRate] is the nominal rate and [averageFrameRate] the average, in the ffprobe form, for example "30000/1001".
 * [sampleAspect] is "1:1" for square pixels. [rotation] is the rotation tag in degrees.
 */
data class SourcePicture(
    val codec: String,
    val width: Int,
    val height: Int,
    val frameRate: String = "",
    val pixelFormat: String = "",
    val sampleAspect: String = SQUARE_PIXELS,
    val rotation: Int = 0,
    val averageFrameRate: String = "",
) {
    /**
     * The frame rate of the file, in the ffprobe form. Some files report a time base such as 90000 as the nominal
     * rate. Then the average is the rate.
     */
    val rate: String get() = if ((perSecond(frameRate) ?: Double.MAX_VALUE) <= MAX_NOMINAL_FPS) frameRate else averageFrameRate

    /** The frames in one second, or null when the file does not tell it. */
    val framesPerSecond: Double? get() = perSecond(rate)

    /** The average of the frames in one second, as mpv uses it. */
    val averageFramesPerSecond: Double? get() = perSecond(averageFrameRate) ?: framesPerSecond

    override fun toString(): String = listOfNotNull(
        "video", codec, "${width}x$height", frameRate, pixelFormat,
        "pixels $sampleAspect".takeIf { sampleAspect != SQUARE_PIXELS },
        "rotation $rotation".takeIf { rotation != 0 },
    ).filter { it.isNotEmpty() }.joinToString(" ")

    companion object {
        const val SQUARE_PIXELS = "1:1"
        private const val MAX_NOMINAL_FPS = 240.0

        private fun perSecond(rate: String): Double? {
            val parts = rate.split('/')
            val numerator = parts[0].toDoubleOrNull() ?: return null
            val denominator = if (parts.size > 1) parts[1].toDoubleOrNull() ?: return null else 1.0
            return (numerator / denominator).takeIf { it.isFinite() && it > 0 }
        }
    }
}

/** The sound of one video file (B-100): the first audio stream. */
data class SourceSound(val codec: String, val sampleRate: Int?, val channels: Int?) {
    override fun toString(): String = "audio $codec ${sampleRate ?: "?"} Hz ${channels ?: "?"} ch"
}

/**
 * The times and the format of one video file of a match of several files (B-49). [picture] is null for a file with no
 * video stream, and [sound] is null for a file with no sound.
 */
data class SourceFileInfo(val file: SourceFile, val picture: SourcePicture?, val sound: SourceSound?)

/** Reads the times and the format of a video file. Returns null when the file cannot be read. */
fun interface SourceFileProbe {
    fun probe(path: String): SourceFileInfo?

    /**
     * The formats of all files of [source], in play order. Null for a file that the probe cannot read. The files are
     * read at the same time, because the user waits for the result.
     */
    fun probeAll(source: SourceVideo): List<SourceFileInfo?> =
        source.files.parallelStream()
            // The path stays as the source has it, because the export finds the files by it.
            .map { path -> java.util.Optional.ofNullable(probe(path)?.let { it.copy(file = it.file.copy(path = path)) }) }
            .toList().map { it.orElse(null) }
}

/** Reads the times and the format with one ffprobe call. */
class FfprobeSourceFileProbe(
    private val ffprobeExecutable: () -> String = { ApplicationLayout.current().ffprobeExecutable },
) : SourceFileProbe {
    override fun probe(path: String): SourceFileInfo? {
        return try {
            val process = ProcessBuilder(
                ffprobeExecutable(),
                "-v", "error",
                "-show_entries",
                "format=start_time,duration:stream=codec_type,codec_name,width,height,sample_aspect_ratio,r_frame_rate," +
                    "avg_frame_rate,pix_fmt,sample_rate,channels:stream_disposition=attached_pic:stream_side_data=rotation",
                "-of", "flat",
                File(path).absolutePath,
            ).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            if (!process.waitFor(10, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return null
            }
            if (process.exitValue() != 0) {
                logger.warn { "ffprobe cannot read $path: ${output.trim()}" }
                return null
            }
            parse(File(path).absolutePath, output)
        } catch (e: Exception) {
            logger.warn(e) { "Cannot probe $path" }
            null
        }
    }

    companion object {
        private val logger = KotlinLogging.logger {}
        private val STREAM = Regex("""streams\.stream\.(\d+)\.""")

        /**
         * Parses the `-of flat` output of ffprobe, for example `format.duration="21.021016"`.
         * Other streams than video and audio (for example the data streams of action cameras) are not in the format.
         * The cover picture of a file is a video stream with "attached_pic". It is not in the format too (B-100).
         */
        internal fun parse(path: String, output: String): SourceFileInfo? {
            val values = output.lineSequence()
                .mapNotNull { line -> line.trim().split('=', limit = 2).takeIf { it.size == 2 } }
                .associate { (key, value) -> key to value.trim().removeSurrounding("\"") }
            val duration = values["format.duration"]?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 } ?: return null
            val start = values["format.start_time"]?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 0.0
            val streams = values.keys.mapNotNull { STREAM.find(it)?.groupValues?.get(1)?.toInt() }.distinct().sorted()
            fun value(index: Int, key: String) = values["streams.stream.$index.$key"].orEmpty()
            val picture = streams
                .firstOrNull { value(it, "codec_type") == "video" && value(it, "disposition.attached_pic") != "1" }
                ?.let { index ->
                    val rotation = values.entries
                        .firstOrNull { it.key.startsWith("streams.stream.$index.side_data_list.") && it.key.endsWith(".rotation") }
                        ?.value?.toDoubleOrNull() ?: 0.0
                    SourcePicture(
                        codec = value(index, "codec_name"),
                        width = value(index, "width").toIntOrNull() ?: 0,
                        height = value(index, "height").toIntOrNull() ?: 0,
                        frameRate = value(index, "r_frame_rate"),
                        pixelFormat = value(index, "pix_fmt"),
                        // ffprobe writes "0:1" or "N/A" when the file has no value. Then the pixels are square.
                        sampleAspect = value(index, "sample_aspect_ratio")
                            .takeIf { it.matches(Regex("""[1-9]\d*:[1-9]\d*""")) } ?: SourcePicture.SQUARE_PIXELS,
                        rotation = Math.floorMod(Math.round(rotation).toInt(), 360),
                        averageFrameRate = value(index, "avg_frame_rate"),
                    )
                }
            val sound = streams.firstOrNull { value(it, "codec_type") == "audio" }?.let { index ->
                SourceSound(
                    value(index, "codec_name"),
                    value(index, "sample_rate").toIntOrNull()?.takeIf { it > 0 },
                    value(index, "channels").toIntOrNull()?.takeIf { it > 0 },
                )
            }
            return SourceFileInfo(SourceFile(path, Math.round(start * 1000), Math.round(duration * 1000)), picture, sound)
        }
    }
}

/** Keeps the result of [probe] for each file, until the file changes. The preview reads the same files many times. */
class CachingSourceFileProbe(private val probe: SourceFileProbe) : SourceFileProbe {
    private val cache = ConcurrentHashMap<String, SourceFileInfo>()

    override fun probe(path: String): SourceFileInfo? {
        val file = File(path)
        val key = "$path|${file.length()}|${file.lastModified()}"
        return cache[key] ?: probe.probe(path)?.also { cache[key] = it }
    }

    companion object {
        /** The probe of the app, with ffprobe. */
        val SHARED = CachingSourceFileProbe(FfprobeSourceFileProbe())
    }
}

/** The formats of the files of a match of several files that the app cannot join (B-49, B-100). */
object SourceFormats {
    /** The properties of the picture that all files must share. */
    enum class Property { SIZE, PIXEL_SHAPE, ROTATION, PIXEL_FORMAT, CODEC }

    /** The [property] with more than one value, and the names of the files with each value. */
    data class Difference(val property: Property, val values: List<Value>)

    /** The files [fileNames] have the value [text]. [most] is true for the value of the most files. */
    data class Value(val text: String, val fileNames: List<String>, val most: Boolean = false)

    /**
     * The differences that the app does not support. A different frame rate, a different sound and a file with no sound
     * are supported, so they are not here (B-100). Empty when the files join correctly.
     */
    fun differences(files: List<SourceFileInfo>): List<Difference> = Property.entries.mapNotNull { property ->
        val groups = files.filter { it.picture != null }
            .groupBy({ valueOf(property, it.picture!!) }, { File(it.file.path).name })
        if (groups.size < 2) return@mapNotNull null
        val largest = groups.values.maxOf { it.size }
        // With two groups of the same size, no value is the value of the most files. Then all files have their names.
        val hasMost = largest > 1 && groups.values.count { it.size == largest } == 1
        Difference(property, groups.map { (text, names) -> Value(text, names, hasMost && names.size == largest) }.sortedBy { it.most })
    }

    private fun valueOf(property: Property, picture: SourcePicture): String = when (property) {
        Property.SIZE -> "${picture.width}×${picture.height}"
        Property.PIXEL_SHAPE -> picture.sampleAspect
        Property.ROTATION -> "${picture.rotation}°"
        Property.PIXEL_FORMAT -> picture.pixelFormat
        Property.CODEC -> picture.codec
    }

    /** A text for a feedback report: the format of each file. */
    fun report(files: List<SourceFileInfo>): String = files.joinToString("\n") { info ->
        "${File(info.file.path).name}: ${info.picture ?: "no video"}; ${info.sound ?: "no audio"}"
    }
}
