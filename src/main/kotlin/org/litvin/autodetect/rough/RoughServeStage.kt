package org.litvin.autodetect.rough

import java.io.File

/**
 * The serve step after the Rough rows (gap program "Server end and side into the app", E468, E470): for each row the
 * pictures of the seconds a - 1, a and a + 1 of its file (the pictures of the image stage, [RoughMedia.Probe.pictureOfSecond]),
 * the people ([RoughPose]), the server end and the serve side ([RoughServe]), then the same-side fault rule.
 * - Singles: the E468 rule with no court.
 * - Doubles: the E470 rule; it needs the court ([RoughCourt]). With no court the rows of a doubles match get no serve,
 *   and the fault rule is off.
 * The rows do not change here: [Output.removed] names the rows that the fault rule takes out.
 */
class RoughServeStage(
    private val ffmpeg: String,
    private val ffprobe: String,
    private val modelDir: File,
    private val threads: Int = Runtime.getRuntime().availableProcessors(),
) {
    /** [serves]: one for each row; [removed]: the indexes of the rows that the fault rule takes out. */
    class Output(val serves: List<RoughServe.Serve>, val removed: Set<Int>, val pictures: Int)

    /** A file of the match: its start on the timeline, its count of seconds, its frame times. */
    class FileRef(val video: File, val startS: Double, val seconds: Int, val probe: RoughMedia.Probe)

    fun isAvailable(): Boolean = available(modelDir)

    /**
     * Runs the step on [rows] (timeline seconds) of the files [files]. [doubles]: the match format; [court]: see the
     * class comment. [progress] gets 0..1; [cancel] stops the step (InterruptedException); [people] gets the people of
     * each picture (file, picture index, people), for the lab checks.
     */
    fun run(
        rows: List<RoughRows.Row>,
        files: List<FileRef>,
        doubles: Boolean,
        court: RoughCourt?,
        progress: (Double) -> Unit = {},
        cancel: () -> Boolean = { false },
        people: (File, Int, List<RoughPose.Person>) -> Unit = { _, _, _ -> },
    ): Output {
        if (rows.isEmpty()) return Output(emptyList(), emptySet(), 0)
        if (doubles && court == null) return Output(rows.map { RoughServe.Serve(null, null) }, emptySet(), 0)
        val toCourt = court?.let { RoughServe.courtMap(it.pixels, it.metres) }
        val media = RoughMedia(ffmpeg, ffprobe)
        val starts = HashMap<File, Double>()
        var pictures = 0
        val serves = RoughPose(File(modelDir, RoughPose.DETECTOR_FILE), File(modelDir, RoughPose.POSE_FILE), threads).use { pose ->
            rows.mapIndexed { i, row ->
                if (cancel()) throw InterruptedException("stopped")
                progress(i.toDouble() / rows.size)
                val f = files.lastOrNull { it.startS <= row.start + 1e-6 } ?: files.first()
                val a = Math.round(row.start - f.startS).toInt()
                val k = f.probe.pictureOfSecond()
                val seconds = RoughServe.WINDOW.map { a + it }.filter { it in 0 until minOf(f.seconds, k.size) }
                val idx = seconds.map { k[it] }
                val times = idx.distinct().sorted().map { f.probe.pictureTimes[it] }.toDoubleArray()
                val start = starts.getOrPut(f.video) { media.startTime(f.video) }
                val decoded = media.framesAt(f.video, f.probe, times, !f.probe.fps1, start)
                val (w, h) = RoughMedia.frameSize(f.probe)
                val found = HashMap<Int, List<RoughPose.Person>>()
                idx.distinct().sorted().forEachIndexed { j, pic ->
                    decoded[j]?.let { found[pic] = pose.persons(it, w, h).also { p -> people(f.video, pic, p) }; pictures++ }
                }
                val frames = seconds.mapIndexedNotNull { j, s -> found[idx[j]]?.let { RoughServe.Frame(s - a, it) } }
                if (doubles) RoughServe.doubles(frames, toCourt!!) else RoughServe.singles(frames, w, h)
            }
        }
        val removed = RoughServe.faultRows(rows.map { it.start }.toDoubleArray(), rows.map { it.end }.toDoubleArray(), serves, doubles)
        progress(1.0)
        return Output(serves, removed, pictures)
    }

    companion object {
        const val SERVE = "serve"

        fun available(modelDir: File): Boolean =
            File(modelDir, RoughPose.DETECTOR_FILE).isFile && File(modelDir, RoughPose.POSE_FILE).isFile
    }
}

/**
 * What the serve step needs from the project: [doubles] = the match format (false: singles or not known), [court] = the
 * court of the project, or null when it has none.
 */
class RoughServeInput(val doubles: Boolean = false, val court: RoughCourt? = null)

/**
 * 4 points of the court: [pixels] in the pixels of the 1920 px frame (the frame of the video scaled to 1920 px wide),
 * and the same points on the court in m ([metres]: [RoughServe.SERVICE_CORNERS] or [RoughServe.DOUBLES_CORNERS]).
 */
class RoughCourt(val pixels: List<DoubleArray>, val metres: List<DoubleArray> = RoughServe.SERVICE_CORNERS)
