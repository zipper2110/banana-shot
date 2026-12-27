package org.litvin.media.mpv

import io.github.oshai.kotlinlogging.KotlinLogging
import org.litvin.ApplicationLayout
import org.litvin.export.SourceMix
import org.litvin.media.CachingSourceFileProbe
import org.litvin.media.SourceFileInfo
import org.litvin.media.SourceVideo
import java.io.File
import java.util.Locale

/**
 * The differences between the files of a source of several files, for the preview (B-100).
 *
 * mpv gives the frame rate of the first file for all files, so the frame steps get it here. For a file with no sound,
 * mpv plays the sound of the next file at once, and the picture then runs too fast or stops. So such a file gets a
 * silent sound track ([mpvPath]). A change of the sound format stops the picture for some tenths of a second, because
 * mpv opens the sound device again. So all files get one sound format ([audioFilter]).
 */
internal class JoinedPreview(private val source: SourceVideo, infos: List<SourceFileInfo?>) {
    private val mix = SourceMix.of(infos)

    /** The time of one frame of each file. Empty when all files have the same frame rate, because mpv knows that rate. */
    private val frames: List<Double?> =
        if (mix.frameRate == null) emptyList() else infos.map { info -> info?.picture?.averageFramesPerSecond?.let { 1000.0 / it } }

    /** The longest frame of all files, or null when the files have the same frame rate. */
    val longestFrameMs: Double? = frames.filterNotNull().maxOrNull()

    /** The value of the mpv option "af". It is empty when all files have the same sound. */
    val audioFilter: String get() = mix.sampleRate?.let { "format=srate=$it:channels=stereo" }.orEmpty()

    /** The time of one frame of the file that plays at [timeMs]. */
    fun frameMsAt(timeMs: Double): Double? = frames.getOrNull(partAt(timeMs))

    /** The time of the frame before the one at [timeMs]. It can be the last frame of the file before. */
    fun previousFrameMs(timeMs: Double): Double? {
        val part = partAt(timeMs)
        val target = timeMs - (frames.getOrNull(part) ?: return null)
        val fileStart = source.parts[part].offsetMs
        if (part == 0 || target >= fileStart - TOLERANCE_MS) return target
        return fileStart - (frames[part - 1] ?: return target)
    }

    private fun partAt(timeMs: Double): Int =
        source.parts.indexOfLast { it.offsetMs <= timeMs + TOLERANCE_MS }.coerceAtLeast(0)

    /**
     * The path that mpv plays. When only some files have no sound, it is an "edl://" path. In it, each file with no
     * sound is an EDL source of two streams: the video of the file, and [silence] one time after the other.
     */
    fun mpvPath(silence: () -> File?): String {
        if (mix.silentFiles.isEmpty()) return source.path
        val sound = silence() ?: return source.path
        return "edl://" + source.parts.joinToString(";") { part ->
            if (part.path in mix.silentFiles) {
                segment(silentEdl(part, sound), 0L, part.durationMs)
            } else {
                segment(part.path, part.startMs, part.durationMs)
            }
        }
    }

    private fun silentEdl(part: SourceVideo.Part, sound: File): String {
        val pieces = (0 until part.durationMs step SilenceFile.LENGTH_MS)
            .joinToString(";") { segment(sound.absolutePath, 0L, minOf(SilenceFile.LENGTH_MS, part.durationMs - it)) }
        return "edl://!new_stream;${segment(part.path, part.startMs, part.durationMs)};!new_stream;$pieces"
    }

    /** One EDL segment. The length of [path] in bytes comes first, so a comma or a semicolon in it does not end it. */
    private fun segment(path: String, startMs: Long, durationMs: Long): String =
        "%${path.toByteArray(Charsets.UTF_8).size}%$path,start=${seconds(startMs)},length=${seconds(durationMs)}"

    private fun seconds(ms: Long): String = String.format(Locale.US, "%.3f", ms / 1000.0)

    companion object {
        /** The time of a frame can be some parts of a millisecond before the start of its file. */
        private const val TOLERANCE_MS = 2.0

        /** The preview data of [path], or null for one video file. The first call for a source reads its files with ffprobe. */
        fun of(path: String): JoinedPreview? {
            val source = SourceVideo.of(path).takeIf { it.isJoined } ?: return null
            return JoinedPreview(source, CachingSourceFileProbe.SHARED.probeAll(source))
        }
    }
}

/** A short WAV file with silence, in the data folder of the app. */
internal object SilenceFile {
    const val LENGTH_MS = 60_000L
    private const val RATE = 8_000
    private const val HEADER_BYTES = 44
    private val logger = KotlinLogging.logger {}

    @Synchronized
    fun path(folder: File = File(ApplicationLayout.current().appDataDirectory, "preview")): File? = runCatching {
        val target = File(folder, "silence.wav")
        val samples = (RATE * LENGTH_MS / 1000).toInt()
        if (target.length() != (HEADER_BYTES + samples).toLong()) {
            folder.mkdirs()
            target.writeBytes(wav(samples))
        }
        target
    }.onFailure { logger.warn(it) { "Cannot write the silence file of the preview" } }.getOrNull()

    /** A WAV file with one channel and 8 bits. The value 128 is silence. */
    private fun wav(samples: Int): ByteArray {
        val buffer = java.nio.ByteBuffer.allocate(HEADER_BYTES + samples).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray()).putInt(HEADER_BYTES - 8 + samples).put("WAVEfmt ".toByteArray())
        buffer.putInt(16).putShort(1).putShort(1).putInt(RATE).putInt(RATE).putShort(1).putShort(8)
        buffer.put("data".toByteArray()).putInt(samples)
        repeat(samples) { buffer.put(128.toByte()) }
        return buffer.array()
    }
}
