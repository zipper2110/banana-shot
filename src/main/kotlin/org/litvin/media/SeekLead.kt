package org.litvin.media

/**
 * How much earlier a seek must start in a file with no index.
 *
 * An MPEG transport stream (the MTS and M2TS files of camcorders) has no list of its key frames. A seek of ffmpeg or
 * mpv then starts between two key frames, and the decoder can show a picture only from the next key frame. So a cut
 * lost its first pictures, up to almost one second, and the preview showed a later picture. With an earlier start, the
 * decoder has passed a key frame before the wanted time. The pictures before that time are not used.
 *
 * All other file types of the app have an index. Their seeks are exact and need no lead.
 */
object SeekLead {
    private const val LEAD_MS = 2000L
    private val NO_INDEX = setOf("mts", "m2ts")

    /** The lead in ms for the video file [path], or 0. */
    fun msFor(path: String): Long = if (path.substringAfterLast('.').lowercase() in NO_INDEX) LEAD_MS else 0L

    /** The largest lead of the files of [source]. */
    fun msFor(source: SourceVideo): Long = source.files.maxOf(::msFor)

    /** The option of the mpv command "loadfile" for [source], with a comma at the start, or "". */
    fun mpvOption(source: SourceVideo): String =
        msFor(source).let { if (it == 0L) "" else ",hr-seek-demuxer-offset=${it / 1000}" }
}
