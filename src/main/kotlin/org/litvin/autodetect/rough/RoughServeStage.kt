package org.litvin.autodetect.rough

import io.github.oshai.kotlinlogging.KotlinLogging
import java.io.File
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
 * - The court of each row (E472, plan (b)), for both formats: a [CourtDetect] at the start of each file (a file has
 *   its own camera position), then a [CourtTrack] fit on the picture of the row start. A court of the project
 *   ([RoughCourt]) is only a start court for a file where the detection finds none.
 * - Singles: the E468 rule. With a trusted court of the row, the far player is the person nearest to the doubles court
 *   ([RoughServe.nearFar], S5 T3, 2026-12-26: the rule of the middle took a seated spectator); with no trusted court,
 *   the rule of the middle.
 * - Doubles: the E470 rule with the court of the row. A row with no trusted court gets no serve (so the fault rule does
 *   not use it).
 * - E496 part 2: a row with no sure serve gets a second pass ([RoughServeDense]: 10 pictures each second in -2..+5 s
 *   around its start, the pose on the 2 player boxes), before the fault rule. Doubles: only rows with a trusted court.
 *   Singles: the far player of the second pass by the same court rule as the first pass.
 * The rows do not change here: [Output.removed] names the rows that the fault rule takes out.
 */
class RoughServeStage(
    private val ffmpeg: String,
    private val ffprobe: String,
    private val modelDir: File,
    private val threads: Int = Runtime.getRuntime().availableProcessors(),
) {
    /**
     * [serves]: one for each row; [removed]: the indexes of the rows that the fault rule takes out; [courts]: the court
     * of each row, singles and doubles (since 2026-12-26; before, doubles only), as the 4 service-line corners
     * ([CourtDetect.COURT4] order, pixels); null: no trusted court. Use [doubles], not "courts present", for the format.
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
     * each picture (file, picture index, people), for the lab checks; [dense] gets the 2 players of each picture of the
     * second pass (row index, picture time in the file, near, far), for the lab checks. [singlesCourt] false (the lab
     * check, S5 2026-12-26): singles get no court, so the far player is by the rule of the middle (as before the court
     * rule); doubles do not change.
     */
    fun run(
        rows: List<RoughRows.Row>,
        files: List<FileRef>,
        doubles: Boolean,
        court: RoughCourt?,
        progress: (Double) -> Unit = {},
        cancel: () -> Boolean = { false },
        people: (File, Int, List<RoughPose.Person>) -> Unit = { _, _, _ -> },
        dense: (Int, Double, RoughPose.Person?, RoughPose.Person?) -> Unit = { _, _, _, _ -> },
        singlesCourt: Boolean = true,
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
        // ffmpeg gives no frames for a select filter with many times (lab: 101 times fail, 41 work): parts of [DENSE_CHUNK]
        fun readDense(p: DensePlan): Future<List<ByteArray?>> = reader.submit<List<ByteArray?>> {
            p.times.toList().chunked(DENSE_CHUNK).flatMap { media.framesAt(p.f.video, p.f.probe, it.toDoubleArray(), false, p.start) }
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
                val t0 = System.nanoTime()
                // the court of the row; singles: a fault of the court code gives no court (the rule of the middle), so
                // the serve step keeps working as before the court rule
                val win = if (!doubles && !singlesCourt) null else try {
                    if (trackFile !== f) {
                        trackFile = f
                        track = null
                        val inFile = rows.filter { r -> (files.lastOrNull { it.startS <= r.start + 1e-6 } ?: files.first()) === f }
                            .map { r -> Math.round(r.start - f.startS).toInt() }
                        track = CourtTrack(CourtDetect(w, h), minOf(f.seconds, k.size)) { s -> picture(media, f, k, s, start) }
                            .also { it.startAt(inFile, court?.let { c -> startCorners(c) }) }
                    }
                    val pa = idx.distinct().sorted().indexOf(if (a in 0 until minOf(f.seconds, k.size)) k[a] else -1)
                    track?.rowAt(a, a + 1, if (pa >= 0) decoded[pa] else null)
                } catch (e: Exception) {
                    if (doubles || e is InterruptedException) throw e
                    logger.warn(e) { "Court of a singles row failed" }
                    null
                }
                courtNanos += System.nanoTime() - t0
                val ok = win != null && win.ok
                courts.add(if (ok) win!!.corners else null)
                if (doubles && !ok) return@mapIndexed RoughServe.Serve(null, null)
                // singles with no trusted court: the rule of the middle (toCourt null)
                val toCourt = if (ok) courtMap(win!!.corners) else null
                val found = HashMap<Int, List<RoughPose.Person>>()
                idx.distinct().sorted().forEachIndexed { j, pic ->
                    decoded[j]?.let { found[pic] = pose.persons(it, w, h).also { p -> people(f.video, pic, p) }; pictures++ }
                }
                val frames = seconds.mapIndexedNotNull { j, s -> found[idx[j]]?.let { RoughServe.Frame(s - a, it) } }
                rowStart[i] = frames.firstOrNull { it.ds == 0 }?.let { it.people to (w to h) }
                if (doubles) RoughServe.doubles(frames, toCourt!!) else RoughServe.singles(frames, w, h, toCourt)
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
                    val decoded = try { pending.get() } catch (e: ExecutionException) { throw e.cause ?: e }
                    if (j + 1 < todo.size) nextD = densePlan(todo[j + 1]).let { it to readDense(it) }
                    val (w, h) = RoughMedia.frameSize(dp.f.probe)
                    // singles: the far player by the court rule when the row has a trusted court; doubles: the rule of the middle
                    val farCourt = if (doubles) null else courts[dp.i]?.let { courtMap(it) }
                    val pics = densePictures(pose, dp.times, decoded, dp.a, w, h, cancel, farCourt)
                    pictures += pics.count { it.near != null || it.far != null }
                    pics.forEach { dense(dp.i, it.t + dp.a, it.near, it.far) }
                    val s = if (doubles) RoughServeDense.doubles(pics, courtMap(courts[dp.i]!!)) else RoughServeDense.singles(pics)
                    if (s.sure) { first[dp.i] = s; againRead++ }
                }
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
     * [toCourt]: the court rule of the far player ([RoughServe.nearFar]); null: the rule of the middle.
     */
    private fun densePictures(
        pose: RoughPose,
        times: DoubleArray,
        decoded: List<ByteArray?>,
        a: Double,
        w: Int,
        h: Int,
        cancel: () -> Boolean,
        toCourt: ((Double, Double) -> DoubleArray)? = null,
    ): List<RoughServeDense.Pic> {
        val near = HashMap<Int, RoughPose.Person>()
        val far = HashMap<Int, RoughPose.Person>()
        for (k in RoughServeDense.anchors(times)) {
            val img = decoded.getOrNull(k) ?: continue
            val (n, f) = RoughServe.nearFar(pose.persons(img, w, h), w, h, toCourt)
            if (n != null) near[k] = n
            if (f != null) far[k] = f
        }
        return times.indices.map { k ->
            if (cancel()) throw InterruptedException("stopped")
            val img = decoded.getOrNull(k)
            // a picture that is not read stays in the series with no people (the lab: it ends an episode)
            if (img == null) RoughServeDense.Pic(times[k] - a, null, null)
            else RoughServeDense.Pic(times[k] - a,
                RoughServeDense.boxAt(k, times, near, w, h)?.let { pose.poseBox(img, w, h, it) },
                RoughServeDense.boxAt(k, times, far, w, h)?.let { pose.poseBox(img, w, h, it) })
        }
    }

    companion object {
        private val logger = KotlinLogging.logger {}

        const val SERVE = "serve"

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
