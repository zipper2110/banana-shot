package org.litvin.autodetect.rough

import io.github.oshai.kotlinlogging.KotlinLogging
import java.io.File
import java.util.Locale
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * The serve step after the Rough rows (gap program "Server end and side into the app", E468, E470): for each row the
 * pictures of the seconds a - 1, a and a + 1 of its file (the pictures of the image stage, [RoughMedia.Probe.pictureOfSecond]),
 * the people ([RoughPose]), the server end and the serve side ([RoughServe]), then the same-side fault rule.
 * - The rule follows the format of the settings (the user, gap-program "Singles or doubles (user)"). The people also
 *   vote on the format (E493, [RoughServe.doublesShare]); the vote does not change the rule, it is only reported, so
 *   the app can show a mismatch (m1001, a doubles match run as singles: far side 4 of 19 right).
 * - Time (S5): ffmpeg reads the pictures of the next row while the pose of this row runs (one reader thread); the
 *   people are the same.
 * - Singles: the E468 rule with no court.
 * - Doubles: the E470 rule with the court of each row (E472, plan (b)): a [CourtDetect] at the start of each file (a
 *   file has its own camera position), then a [CourtTrack] fit on the picture of the row start. A row with no trusted
 *   court gets no serve (so the fault rule does not use it). A court of the project ([RoughCourt]) is only a start
 *   court for a file where the detection finds none.
 * - E496 part 2: a row with no sure serve gets a second pass ([RoughServeDense]: a picture each 0.1 s in -2..+5 s
 *   around its start, the pose on the 2 player boxes), before the fault rule. Doubles: only rows with a trusted court.
 *   One log line gives its rows, pictures and the times of the read, the detector and the pose ([secondPassLine]).
 * The rows do not change here: [Output.removed] names the rows that the fault rule takes out.
 */
class RoughServeStage(
    private val ffmpeg: String,
    private val ffprobe: String,
    private val modelDir: File,
    private val threads: Int = Runtime.getRuntime().availableProcessors(),
) {
    /**
     * [serves]: one for each row; [removed]: the indexes of the rows that the fault rule takes out; [courts]: doubles
     * only, the court of each row (the 4 service-line corners as [CourtDetect.COURT4] in pixels; null: no trusted court).
     * E493: [doubles] = the rule that ran (the format of the settings); [doublesShare] and [voteRows]: the vote of the
     * people ([RoughServe.doublesShare]); [seen] = the format that the people show, or null (too few row starts).
     */
    class Output(
        val serves: List<RoughServe.Serve>,
        val removed: Set<Int>,
        val pictures: Int,
        val courts: List<DoubleArray?> = emptyList(),
        val courtSeconds: Double = 0.0,
        val doubles: Boolean = false,
        val doublesShare: Double = 0.0,
        val voteRows: Int = 0,
        /** E496 part 2: the rows of the second pass ([RoughServeDense]) and those of them that it gave a sure serve. */
        val secondPass: Int = 0,
        val secondRead: Int = 0,
    ) {
        val seen: String? get() = RoughServe.seenFormat(doublesShare, voteRows)
    }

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
        if (rows.isEmpty()) return Output(emptyList(), emptySet(), 0, doubles = doubles)
        val media = RoughMedia(ffmpeg, ffprobe)
        val starts = HashMap<File, Double>()
        var pictures = 0
        val courts = ArrayList<DoubleArray?>()
        var courtNanos = 0L
        var track: CourtTrack? = null
        var trackFile: FileRef? = null
        // E493: the people of the row start picture of each row (null: no picture), for the vote
        val rowStart = ArrayList<Pair<List<RoughPose.Person>, Pair<Int, Int>>?>()
        val keys = HashMap<FileRef, IntArray>()
        // the file, the row start second in it, its picture index of each second, the seconds, their pictures, the
        // times of the distinct pictures, the start time of the file
        class Plan(val f: FileRef, val a: Int, val k: IntArray, val seconds: List<Int>, val idx: List<Int>, val times: DoubleArray, val start: Double)
        fun plan(row: RoughRows.Row): Plan {
            val f = files.lastOrNull { it.startS <= row.start + 1e-6 } ?: files.first()
            val a = Math.round(row.start - f.startS).toInt()
            val k = keys.getOrPut(f) { f.probe.pictureOfSecond() }
            val seconds = RoughServe.WINDOW.map { a + it }.filter { it in 0 until minOf(f.seconds, k.size) }
            val idx = seconds.map { k[it] }
            val times = idx.distinct().sorted().map { f.probe.pictureTimes[it] }.toDoubleArray()
            val start = starts.getOrPut(f.video) { media.startTime(f.video) }
            return Plan(f, a, k, seconds, idx, times, start)
        }
        val reader = Executors.newSingleThreadExecutor { r -> Thread(r, "serve-pictures").apply { isDaemon = true } }
        fun read(p: Plan): Future<List<ByteArray?>> = reader.submit<List<ByteArray?>> { media.framesAt(p.f.video, p.f.probe, p.times, !p.f.probe.fps1, p.start) }
        // E496 part 2: the window of the second pass of row [i] (the file, the row start in it, the picture times)
        class DensePlan(val i: Int, val f: FileRef, val a: Double, val times: DoubleArray, val start: Double)
        fun densePlan(i: Int): DensePlan {
            val row = rows[i]
            val f = files.lastOrNull { it.startS <= row.start + 1e-6 } ?: files.first()
            val a = row.start - f.startS
            return DensePlan(i, f, a, RoughServeDense.times(f.probe.frameTimes, a), starts.getOrPut(f.video) { media.startTime(f.video) })
        }
        // the times of the second pass (ns): [0] read (reader thread), [1] wait for the read, [2] detector, [3] pose
        val passNanos = java.util.concurrent.atomic.AtomicLongArray(4)
        var passPictures = 0
        // ffmpeg gives no frames for a select filter with many times (lab: 101 times fail, 41 work): parts of [DENSE_CHUNK]
        fun readDense(p: DensePlan): Future<List<ByteArray?>> = reader.submit<List<ByteArray?>> {
            val t0 = System.nanoTime()
            p.times.toList().chunked(DENSE_CHUNK).flatMap { media.framesAt(p.f.video, p.f.probe, it.toDoubleArray(), false, p.start) }
                .also { passNanos.addAndGet(0, System.nanoTime() - t0) }
        }
        var again = 0
        var againRead = 0
        val serves = try { RoughPose(File(modelDir, RoughPose.DETECTOR_FILE), File(modelDir, RoughPose.POSE_FILE), threads, cancel = cancel).use { pose ->
            var next: Pair<Plan, Future<List<ByteArray?>>> = plan(rows[0]).let { it to read(it) }
            val first = rows.mapIndexed { i, _ ->
                rowStart.add(null)
                if (cancel()) throw InterruptedException("stopped")
                progress(FIRST_SHARE * i / rows.size)
                val (pl, pending) = next
                val decoded = try { pending.get() } catch (e: ExecutionException) { throw e.cause ?: e }
                if (i + 1 < rows.size) next = plan(rows[i + 1]).let { it to read(it) }
                val f = pl.f
                val a = pl.a
                val k = pl.k
                val seconds = pl.seconds
                val idx = pl.idx
                val start = pl.start
                val (w, h) = RoughMedia.frameSize(f.probe)
                var toCourt: ((Double, Double) -> DoubleArray)? = null
                if (doubles) {
                    val t0 = System.nanoTime()
                    if (trackFile !== f) {
                        trackFile = f
                        track = CourtTrack(CourtDetect(w, h), minOf(f.seconds, k.size)) { s -> picture(media, f, k, s, start) }
                        val inFile = rows.filter { r -> (files.lastOrNull { it.startS <= r.start + 1e-6 } ?: files.first()) === f }
                            .map { r -> Math.round(r.start - f.startS).toInt() }
                        track!!.startAt(inFile, court?.let { startCorners(it) })
                    }
                    val pa = idx.distinct().sorted().indexOf(if (a in 0 until minOf(f.seconds, k.size)) k[a] else -1)
                    val win = track!!.rowAt(a, a + 1, if (pa >= 0) decoded[pa] else null)
                    courtNanos += System.nanoTime() - t0
                    courts.add(if (win.ok) win.corners else null)
                    if (!win.ok) return@mapIndexed RoughServe.Serve(null, null)
                    toCourt = courtMap(win.corners)
                }
                val found = HashMap<Int, List<RoughPose.Person>>()
                idx.distinct().sorted().forEachIndexed { j, pic ->
                    decoded[j]?.let { found[pic] = pose.persons(it, w, h).also { p -> people(f.video, pic, p) }; pictures++ }
                }
                val frames = seconds.mapIndexedNotNull { j, s -> found[idx[j]]?.let { RoughServe.Frame(s - a, it) } }
                rowStart[i] = frames.firstOrNull { it.ds == 0 }?.let { it.people to (w to h) }
                if (doubles) RoughServe.doubles(frames, toCourt!!) else RoughServe.singles(frames, w, h)
            }.toMutableList()
            // E496 part 2: the second pass on the rows with no sure serve (doubles: only rows with a trusted court)
            val todo = first.indices.filter { !first[it].sure && (!doubles || courts[it] != null) }
            again = todo.size
            if (todo.isNotEmpty()) {
                var nextD: Pair<DensePlan, Future<List<ByteArray?>>> = densePlan(todo[0]).let { it to readDense(it) }
                todo.forEachIndexed { j, _ ->
                    if (cancel()) throw InterruptedException("stopped")
                    progress(FIRST_SHARE + (1 - FIRST_SHARE) * j / todo.size)
                    val (dp, pending) = nextD
                    val w0 = System.nanoTime()
                    val decoded = try { pending.get() } catch (e: ExecutionException) { throw e.cause ?: e }
                    passNanos.addAndGet(1, System.nanoTime() - w0)
                    passPictures += dp.times.size
                    if (j + 1 < todo.size) nextD = densePlan(todo[j + 1]).let { it to readDense(it) }
                    val (w, h) = RoughMedia.frameSize(dp.f.probe)
                    val pics = densePictures(pose, dp.times, decoded, dp.a, w, h, cancel, passNanos)
                    pictures += pics.count { it.near != null || it.far != null }
                    val s = if (doubles) RoughServeDense.doubles(pics, courtMap(courts[dp.i]!!)) else RoughServeDense.singles(pics)
                    if (s.sure) { first[dp.i] = s; againRead++ }
                }
                logger.info { secondPassLine(again, againRead, passPictures, RoughServeDense.stepS, passNanos) }
            }
            first
        } } finally {
            reader.shutdownNow()
        }
        // The fault rule stays on the whole-second ends: the end rule (RoughRows.END_SHIFT_S) does not change the removed rows
        val removed = RoughServe.faultRows(rows.map { it.start }.toDoubleArray(), rows.map { RoughRows.wholeEnd(it) }.toDoubleArray(), serves, doubles)
        progress(1.0)
        val used = rowStart.filterNotNull()
        return Output(serves, removed, pictures, courts, courtNanos / 1e9, doubles, RoughServe.doublesShare(used), used.size, again, againRead)
    }

    /** The picture of second [s] of the file [f] (BGR, the lab frame size), or null. */
    private fun picture(media: RoughMedia, f: FileRef, k: IntArray, s: Int, start: Double): ByteArray? {
        if (s !in k.indices) return null
        return media.framesAt(f.video, f.probe, doubleArrayOf(f.probe.pictureTimes[k[s]]), !f.probe.fps1, start).firstOrNull()
    }

    /**
     * The people of the second pass: the detector and [RoughServe.nearFar] on the anchor pictures
     * ([RoughServeDense.anchors]), the pose on the player boxes ([RoughServeDense.boxAt]) of each picture. [times] are
     * the picture times in the file, [decoded] their pictures (null: not read), [a] the row start in the file.
     */
    private fun densePictures(
        pose: RoughPose,
        times: DoubleArray,
        decoded: List<ByteArray?>,
        a: Double,
        w: Int,
        h: Int,
        cancel: () -> Boolean,
        nanos: java.util.concurrent.atomic.AtomicLongArray,
    ): List<RoughServeDense.Pic> {
        val near = HashMap<Int, RoughPose.Person>()
        val far = HashMap<Int, RoughPose.Person>()
        val d0 = System.nanoTime()
        for (k in RoughServeDense.anchors(times)) {
            val img = decoded.getOrNull(k) ?: continue
            val (n, f) = RoughServe.nearFar(pose.persons(img, w, h), w, h)
            if (n != null) near[k] = n
            if (f != null) far[k] = f
        }
        val p0 = System.nanoTime()
        nanos.addAndGet(2, p0 - d0)
        return times.indices.map { k ->
            if (cancel()) throw InterruptedException("stopped")
            val img = decoded.getOrNull(k)
            // a picture that is not read stays in the series with no people (the lab: it ends an episode)
            if (img == null) RoughServeDense.Pic(times[k] - a, null, null)
            else RoughServeDense.Pic(times[k] - a,
                RoughServeDense.boxAt(k, times, near, w, h)?.let { pose.poseBox(img, w, h, it) },
                RoughServeDense.boxAt(k, times, far, w, h)?.let { pose.poseBox(img, w, h, it) })
        }.also { nanos.addAndGet(3, System.nanoTime() - p0) }
    }

    companion object {
        const val SERVE = "serve"
        private val logger = KotlinLogging.logger {}

        /**
         * The log line of the second pass: its rows and those that got a sure serve, the pictures, the step, and the
         * times (s) of the read (reader thread, in parallel with the models), the wait for the read, the detector on the
         * anchor pictures (with the pose of its people), and the pose on the player boxes.
         */
        internal fun secondPassLine(rows: Int, sure: Int, pictures: Int, stepS: Double, ns: java.util.concurrent.atomic.AtomicLongArray): String =
            String.format(Locale.ROOT, "Serve second pass: %d rows (%d sure), %d pictures, step %.2f s, read %.1f s (wait %.1f s), " +
                "detector %.1f s, pose %.1f s", rows, sure, pictures, stepS, ns.get(0) / 1e9, ns.get(1) / 1e9, ns.get(2) / 1e9, ns.get(3) / 1e9)

        /** The progress share of the first pass (the time estimate: 0.105 of [OnnxRoughRunner.SERVE_SECONDS] 0.25). */
        private const val FIRST_SHARE = 0.4

        /** The second pass reads its pictures in parts of this many times (ffmpeg select). */
        internal const val DENSE_CHUNK = 30

        /** The map pixels to court m of the 4 service-line corners [c] ([CourtDetect.COURT4] order) of a row. */
        internal fun courtMap(c: DoubleArray): (Double, Double) -> DoubleArray = RoughServe.courtMap(
            listOf(doubleArrayOf(c[0], c[1]), doubleArrayOf(c[2], c[3]), doubleArrayOf(c[6], c[7]), doubleArrayOf(c[4], c[5])),
            RoughServe.SERVICE_CORNERS)

        /** The 4 service-line corners ([CourtDetect.COURT4] order, pixels) of a court of the project. */
        internal fun startCorners(court: RoughCourt): DoubleArray? = runCatching {
            val m = RoughServe.homography(court.metres, court.pixels)
            val out = DoubleArray(8)
            for (i in 0 until 4) {
                val x = CourtDetect.COURT4[2 * i]; val y = CourtDetect.COURT4[2 * i + 1]
                val w = m[6] * x + m[7] * y + 1.0
                out[2 * i] = (m[0] * x + m[1] * y + m[2]) / w
                out[2 * i + 1] = (m[3] * x + m[4] * y + m[5]) / w
            }
            out
        }.getOrNull()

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
