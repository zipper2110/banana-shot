package org.litvin.autodetect.rough

import com.fasterxml.jackson.databind.ObjectMapper
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil

/**
 * S5 lab measure (gap program, 2026-12-25, the picture test of the deep search; plan in
 * docs/auto-analysis/s5-picture-test-plan.md, version 6: progress lines, the ON curve). The app code is not changed.
 *
 * For each piece (a time span of one video) the recognition steps of the deep search with more pictures, and no rule:
 * - the quick look (the trigger pass) at 1, 2 and 4 pictures each second: the keyframes, and for 2/s and 4/s the frames
 *   nearest to the key + j/q of the step to the next keyframe. A copy of the app tracker; the people search only at a
 *   keyframe with the app conditions (so 7 s / 4 s as the app); between, each picture moves the box by its own crop pose.
 *   1/s reads the keyframes as the app; 2/s and 4/s use one decode of all 4/s pictures.
 * - the groups of the triggers (less than [RoughDeepSearch.MERGE_S] apart), no edge filter;
 * - the close look of each group (once for all quick looks): the pictures of the 10/s grid of the app in the window; the
 *   4/s pictures (the app rule, [RoughDeepSearch.densePlan]) are a part of them, with the same anchors and boxes. The
 *   first toss ([RoughServeDense.toss], the app) and all toss episodes ([allTosses]) for 4/s and 10/s.
 * Times: the parts one after the other (no reader thread): reading, people search, poses.
 *
 * Modes:
 * - pics <natives> <jobs JSON {"video", "pieces": [{"id", "t0", "t1"}]}> <out folder> <quick looks "1" / "2,4"> [read2]:
 *   one JSON for each piece (an existing one is skipped). read2: also time a separate decode of the 2/s pictures.
 * - base <natives> <jobs> <out folder> <rate>: the baseline people of each piece ([base]).
 * - basetoss <jobs> <folder>: the baseline tosses from the saved people ([baseToss]), no model run.
 */
object DeepPictureLabMain {
    private val mapper = ObjectMapper()

    /** The measured times (ns) and counts of one part. */
    class Clock {
        var read = 0L
        var search = 0L
        var pose = 0L
        var searches = 0
        var poses = 0
        fun map() = linkedMapOf("readS" to read / 1e9, "searchS" to search / 1e9, "poseS" to pose / 1e9, "searches" to searches, "poses" to poses)
    }

    /** RoughDeepSearch.Tracker with the people search only at a keyframe, timed in [clock]. */
    class VarTracker(private val pose: RoughPose, private val w: Int, private val h: Int, private val clock: Clock) {
        private var lastDet = Double.NEGATIVE_INFINITY
        private val ref = arrayOfNulls<RoughPose.Person>(2)
        private val refC = arrayOfNulls<FloatArray>(2)
        private val lastC = arrayOfNulls<FloatArray>(2)
        private var retry = false

        fun picture(t: Double, key: Boolean, img: ByteArray): Pair<RoughPose.Person?, RoughPose.Person?> {
            if (key && (t - lastDet >= RoughDeepSearch.TRACK_S - 1e-6 || (retry && t - lastDet >= RoughDeepSearch.RETRY_S - 1e-6))) {
                val a = System.nanoTime()
                val (n, f) = pose.players(img, w, h)
                clock.search += System.nanoTime() - a
                clock.searches++
                ref[0] = n
                ref[1] = f
                for (s in 0..1) { refC[s] = null; lastC[s] = null }
                lastDet = t
            }
            val out = (0..1).map { s ->
                val r = ref[s] ?: return@map null
                val rc = refC[s]
                val lc = lastC[s]
                val dx = if (rc != null && lc != null) lc[0] - rc[0] else 0f
                val dy = if (rc != null && lc != null) lc[1] - rc[1] else 0f
                val a = System.nanoTime()
                val p = pose.poseBox(img, w, h, RoughDeepSearch.grown(r.x1 + dx, r.y1 + dy, r.x2 + dx, r.y2 + dy, w, h))
                clock.pose += System.nanoTime() - a
                clock.poses++
                p
            }
            retry = ref.any { it == null }
            for (s in 0..1) {
                val p = out[s] ?: continue
                if (p.score < RoughDeepSearch.LOST) { retry = true; continue }
                val cc = RoughDeepSearch.kpCenter(p) ?: continue
                if (refC[s] == null) refC[s] = cc
                lastC[s] = cc
            }
            return out[0] to out[1]
        }
    }

    /** [RoughDeepSearch.densePlan] with the rate [rate] in place of [RoughDeepSearch.DENSE_RATE] (the same code). */
    internal fun densePlan(frames: DoubleArray, a: Double, b: Double, rate: Double): RoughDeepSearch.DensePlan {
        val w0 = a + RoughDeepSearch.TEN_FROM_S
        val w1 = b + RoughDeepSearch.TEN_TO_S
        val inWin = frames.filter { it >= w0 && it <= w1 }
        val ten = if (inWin.isEmpty()) DoubleArray(0)
        else generateSequence(w0) { it + 1.0 / RoughDeepSearch.TEN_RATE }.takeWhile { it <= w1 + 1e-9 }
            .map { t -> inWin.minBy { abs(it - t) } }.distinct().toList().toDoubleArray()
        val lo = a + RoughDeepSearch.DENSE_FROM_S
        val hi = b + RoughDeepSearch.DENSE_TO_S
        val inw = ten.indices.filter { ten[it] >= lo - 1e-6 && ten[it] <= hi + 1e-6 }
        val sub = if (inw.isEmpty()) emptyList() else {
            val n = ceil((hi + 1e-9 - lo) * rate).toInt()
            (0 until n).map { k -> val x = lo + k / rate; inw.minBy { abs(ten[it] - x) } }.distinct().sorted()
        }
        val anchors = ten.indices.groupBy { Math.round(ten[it]) }.values.map { g -> g.minBy { abs(ten[it] - Math.round(ten[it])) } }.sorted()
        val read = if (sub.isEmpty()) emptyList() else {
            val first = anchors.lastOrNull { it <= sub.first() } ?: anchors.first()
            val last = anchors.firstOrNull { it >= sub.last() } ?: anchors.last()
            (sub + anchors.filter { it in first..last }).distinct().sorted()
        }
        return RoughDeepSearch.DensePlan(ten, sub, anchors, read)
    }

    /** A toss episode: the time of its highest wrist, the end, the start. */
    data class Ep(val t: Double, val near: Boolean, val start: Double)

    /**
     * All toss episodes of [pics] (RoughServeDense.toss gives only the first): the same series (the far wrist only near
     * the median far player and from [RoughServe.FAR_MIN_PX]) and episodes ([RoughServeDense.ON], [RoughServeDense.OFF],
     * [RoughServeDense.MIN_PICTURES]); an episode with an episode of the other end that starts within
     * [RoughServeDense.BOTH_S] is not a toss.
     */
    fun allTosses(pics: List<RoughServeDense.Pic>, localS: Double? = null, on: Double = RoughServeDense.ON): List<Ep> {
        val eps = episodes(pics, localS, on)
        return eps.filter { e -> eps.none { it.near != e.near && abs(it.start - e.start) < RoughServeDense.BOTH_S } }.sortedBy { it.start }
    }

    /**
     * The values of the start limit ON for the curve of each source (version 6: 0.40 to 0.90 in steps of 0.02; the main
     * count uses [RoughServeDense.ON]); the key in the files is [onKey].
     */
    val ONS = (40..90 step 2).map { it / 100.0 }

    fun onKey(o: Double) = "%.2f".format(java.util.Locale.ROOT, o)

    /**
     * The first toss as [RoughServeDense.toss] (the same series and episodes), with the start limit [on]: the episode
     * with the first start; null when there is none, or when the other end has an episode that starts within
     * [RoughServeDense.BOTH_S]. With [RoughServeDense.ON] it must give the result of the app ([check] in [pics]).
     */
    fun firstToss(pics: List<RoughServeDense.Pic>, on: Double): Ep? {
        val eps = episodes(pics, null, on)
        val first = eps.minByOrNull { it.start } ?: return null
        return if (eps.any { it.near != first.near && abs(it.start - first.start) < RoughServeDense.BOTH_S }) null else first
    }

    /** The toss episodes of each end, before the rule of the other end (see [allTosses]). */
    private fun episodes(pics: List<RoughServeDense.Pic>, localS: Double?, on0: Double): List<Ep> {
        val sorted = pics.sortedBy { it.t }
        val far = sorted.mapNotNull { it.far }
        val fx0 = if (far.isEmpty()) 0.0 else RoughServe.median(far.map { it.cx.toDouble() })
        // [localS]: the median far player of the pictures within localS s (the baseline on a whole window)
        val fxs = sorted.map { p ->
            if (localS == null) fx0 else sorted.filter { abs(it.t - p.t) <= localS }.mapNotNull { it.far }.map { it.cx.toDouble() }
                .let { if (it.isEmpty()) fx0 else RoughServe.median(it) }
        }
        val nu = sorted.map { p -> p.near?.let { RoughServe.wristUp(it) } ?: Double.NaN }
        val fu = sorted.mapIndexed { q, p ->
            val fx = fxs[q]
            p.far?.takeIf { abs(it.cx - fx) <= RoughServe.FAR_TRACK_PX && it.height >= RoughServe.FAR_MIN_PX }?.let { RoughServe.wristUp(it) } ?: Double.NaN
        }
        val eps = ArrayList<Ep>()
        for (near in listOf(true, false)) {
            val v = if (near) nu else fu
            var on = -1
            for (i in 0..sorted.size) {
                val x = if (i < sorted.size) v[i] else Double.NaN
                if (on < 0 && !x.isNaN() && x >= on0) on = i
                else if (on >= 0 && !(!x.isNaN() && x >= RoughServeDense.OFF)) {
                    if (i - on >= RoughServeDense.MIN_PICTURES) {
                        val peak = (on until i).maxBy { v[it] }
                        eps.add(Ep(sorted[peak].t, near, sorted[on].t))
                    }
                    on = -1
                }
            }
        }
        return eps
    }

    /** A progress line with the clock time (at least each [PROGRESS_N] pictures, so a long piece shows that it lives). */
    private fun progress(text: String) {
        println(java.time.LocalTime.now().withNano(0).toString() + " " + text)
        System.out.flush()
    }

    private const val PROGRESS_N = 500

    private fun up(p: RoughPose.Person?): Double = p?.let { RoughServe.wristUp(it) } ?: Double.NaN

    @JvmStatic
    fun main(args: Array<String>) {
        when (args[0]) {
            "pics" -> pics(args)
            "base" -> base(File(args[1]), mapper.readTree(File(args[2])), File(args[3]), args[4].toDouble())
            "basecourt" -> base(File(args[1]), mapper.readTree(File(args[2])), File(args[3]), args[4].toDouble(), court = true)
            "basetoss" -> baseToss(mapper.readTree(File(args[1])), File(args[2]))
            else -> error("mode ${args[0]}")
        }
    }

    /** The baseline far player: the median far player of the pictures within this many seconds. */
    private const val BASE_LOCAL_S = 5.0

    /**
     * The baseline (no tracking): all people ([RoughPose.persons]) on each picture of each piece: the frame nearest each
     * step of 1 / [rate] from the piece start ([rate] 0: each frame). One JSON for each piece ({"pictures", "decodeS",
     * "modelS", "people": [[t, keyframe, [box: x1, y1, x2, y2], [read pose: box index, x1, y1, x2, y2, score, 17 x (x, y,
     * score)], near index, far index]]}; -1 = none; version 4: only the poses that the player rule reads); an existing
     * one is skipped, so a stop loses at most one piece.
     *
     * Mode basecourt ([court], T3): the far player of the court rule ([RoughServe.nearFar] with a court map). The court
     * of a picture = the court of the serve step for doubles (plan (b) of [CourtTrack]: [CourtTrack.startAt], then
     * [CourtTrack.rowAt] on one picture of each row, in time order), with a row each [COURT_ROW_S] s from each piece start
     * (the app has a row for each point); a picture takes the court of the last row before it; no trusted court: the rule
     * of the middle. Each piece JSON also has "court" [{t, ok, how, cost, corners, seconds}]; court.json has the start too.
     */
    private fun base(natives: File, jobs: com.fasterxml.jackson.databind.JsonNode, outDir: File, rate: Double, court: Boolean = false) {
        outDir.mkdirs()
        val media = RoughMedia(File(natives, "ffmpeg/bin/ffmpeg.exe").absolutePath, File(natives, "ffmpeg/bin/ffprobe.exe").absolutePath)
        val video = File(jobs["video"].asText())
        val probe = media.probe(video)
        val start = media.startTime(video)
        val (w, h) = RoughMedia.frameSize(probe)
        val courts = if (court) courtOfPieces(media, video, probe, start, w, h, jobs, outDir) else emptyMap()
        val threads = OnnxRoughRunner.poseThreads(Runtime.getRuntime().availableProcessors())
        RoughPose(File(natives, "models/" + RoughPose.DETECTOR_FILE), File(natives, "models/" + RoughPose.POSE_FILE), threads).use { pose ->
            for (pc in jobs["pieces"]) {
                val id = pc["id"].asText()
                val out = File(outDir, "$id.json")
                if (out.exists()) continue
                // T3: jobs "only" = the pieces that get pictures (the court rows use all pieces of the match)
                if (jobs.has("only") && jobs["only"].none { it.asText() == id }) continue
                val t0 = pc["t0"].asDouble()
                val t1 = pc["t1"].asDouble()
                val frames = probe.frameTimes.filter { it >= t0 && it <= t1 }
                if (frames.isEmpty()) continue
                val times = if (rate <= 0.0) frames else {
                    var i = 0
                    generateSequence(t0) { it + 1.0 / rate }.takeWhile { it <= t1 + 1e-9 }.map { x ->
                        while (i + 1 < frames.size && abs(frames[i + 1] - x) <= abs(frames[i] - x)) i++
                        frames[i]
                    }.distinct().toList()
                }
                val keys = probe.pictureTimes.filter { it >= t0 && it <= t1 }.toSet()
                val rowsOf = courts[id].orEmpty()
                val maps = rowsOf.map { r -> r.second.takeIf { it.ok }?.let { RoughServeStage.courtMap(it.corners) } }
                fun toCourt(t: Double) = rowsOf.indexOfLast { it.first <= t + 1e-6 }.let { if (it < 0) maps.firstOrNull() else maps[it] }
                var decodeN = 0L
                var modelN = 0L
                val people = ArrayList<List<Any>>()
                val tp = System.nanoTime()
                for (chunk in times.chunked(RoughServeStage.DENSE_CHUNK)) {
                    val a = System.nanoTime()
                    val imgs = media.framesAt(video, probe, chunk.toDoubleArray(), false, start)
                    decodeN += System.nanoTime() - a
                    for ((j, img) in imgs.withIndex()) {
                        if (img == null) { people.add(listOf(chunk[j], chunk[j] in keys, emptyList<Any>())); continue }
                        val b = System.nanoTime()
                        // version 4 (2026-12-25): the player rule with only the poses that it reads (RoughPose.players);
                        // saved: the boxes of all people, the poses that were read, the near and the far player
                        val boxes = pose.detect(img, w, h)
                        val read = LinkedHashMap<Int, RoughPose.Person>()
                        val (n, f) = RoughServe.nearFar(boxes, w, h, toCourt(chunk[j])) { i, next ->
                            pose.poseBox(img, w, h, boxes[i], if (next >= 0) RoughPose.Next(img, boxes[next]) else null).also { read[i] = it }
                        }
                        modelN += System.nanoTime() - b
                        fun index(p: RoughPose.Person?) = if (p == null) -1 else read.entries.first { it.value === p }.key
                        people.add(listOf(chunk[j], chunk[j] in keys, boxes.map { it.toList() }, read.map { (i, p) -> listOf<Any>(i) + DeepBaselineLabMain.person(p) },
                            index(n), index(f)))
                        if (people.size % PROGRESS_N == 0) progress("base $id: ${people.size} of ${times.size} pictures, %.0f s".format(java.util.Locale.ROOT, (System.nanoTime() - tp) / 1e9))
                    }
                }
                val tmp = File(outDir, "$id.json.tmp")
                mapper.writeValue(tmp, linkedMapOf("id" to id, "t0" to t0, "t1" to t1, "rate" to rate, "size" to listOf(w, h), "pictures" to people.size,
                    "decodeS" to decodeN / 1e9, "modelS" to modelN / 1e9, "people" to people) +
                    (if (court) mapOf("court" to rowsOf.map { courtJson(it) }) else emptyMap()))
                tmp.renameTo(out)
                progress("base $id: ${people.size} pictures, decode %.1f s, models %.1f s".format(java.util.Locale.ROOT, decodeN / 1e9, modelN / 1e9))
            }
        }
    }

    /**
     * T3: the court rows of each piece (id to [(second, window, seconds)]) as the serve step finds the court for doubles
     * ([RoughServeStage]): plan (b) of [CourtTrack], a row each [COURT_ROW_S] s from each piece start, the keyframe
     * picture of each second ([RoughMedia.Probe.pictureOfSecond]). Writes court.json: the start seconds, the step
     * seconds, and the rows of each piece with their seconds (picture read + fit).
     */
    private fun courtOfPieces(
        media: RoughMedia, video: File, probe: RoughMedia.Probe, start: Double, w: Int, h: Int,
        jobs: com.fasterxml.jackson.databind.JsonNode, outDir: File,
    ): Map<String, List<Triple<Int, CourtTrack.Window, Double>>> {
        val k = probe.pictureOfSecond()
        val n = minOf(probe.seconds, k.size)
        fun picture(s: Int): ByteArray? = if (s !in 0 until n) null
            else media.framesAt(video, probe, doubleArrayOf(probe.pictureTimes[k[s]]), !probe.fps1, start).firstOrNull()
        val track = CourtTrack(CourtDetect(w, h), n) { s -> picture(s) }
        val pieces = jobs["pieces"].sortedBy { it["t0"].asDouble() }
        val rows = pieces.map { pc ->
            val a = Math.round(pc["t0"].asDouble()).toInt()
            val b = pc["t1"].asDouble()
            generateSequence(a) { it + COURT_ROW_S }.takeWhile { it < b }.toList()
        }
        val t0 = System.nanoTime()
        val started = track.startAt(rows.map { it.first() })
        val startS = (System.nanoTime() - t0) / 1e9
        val out = LinkedHashMap<String, List<Triple<Int, CourtTrack.Window, Double>>>()
        for ((pc, rs) in pieces.zip(rows)) out[pc["id"].asText()] = rs.map { a ->
            val t = System.nanoTime()
            val win = track.rowAt(a, a + COURT_ROW_S, picture(a))
            Triple(a, win, (System.nanoTime() - t) / 1e9)
        }
        val all = out.values.flatten()
        mapper.writeValue(File(outDir, "court.json"), linkedMapOf("video" to video.path, "started" to started, "startS" to startS,
            "steps" to track.stepSeconds, "pieces" to out.map { (id, v) -> linkedMapOf("id" to id, "rows" to v.map { courtJson(it) }) }))
        progress("court: start %.1f s, ${all.count { it.second.ok }} of ${all.size} rows trusted, rows %.1f s".format(java.util.Locale.ROOT, startS, all.sumOf { it.third }))
        return out
    }

    /** T3: the court rows: one each this many seconds from each piece start. */
    private const val COURT_ROW_S = 60

    private fun courtJson(v: Triple<Int, CourtTrack.Window, Double>): Map<String, Any?> {
        val (t, win, seconds) = v
        return linkedMapOf("t" to t, "ok" to win.ok, "how" to win.how, "cost" to win.cost, "corners" to win.corners.toList(), "seconds" to seconds)
    }

    private fun personOf(v: com.fasterxml.jackson.databind.JsonNode, o: Int = 0): RoughPose.Person = RoughPose.Person(v[o].floatValue(), v[o + 1].floatValue(),
        v[o + 2].floatValue(), v[o + 3].floatValue(), v[o + 4].floatValue(), FloatArray(v.size() - 5 - o) { v[o + 5 + it].floatValue() })

    /**
     * The baseline tosses of the saved people of [base] (no model run): the near and the far player of each picture
     * ([RoughServe.nearFar]), then all toss episodes ([allTosses], the far player near the median of the pictures within
     * [BASE_LOCAL_S] s). Out: <id>_toss.json {"tosses": [[t, near, start]], "players": [[t, near up, far up, near box5,
     * far box5]]}.
     */
    private fun baseToss(jobs: com.fasterxml.jackson.databind.JsonNode, dir: File) {
        for (pc in jobs["pieces"]) {
            val id = pc["id"].asText()
            val f = File(dir, "$id.json")
            if (!f.exists()) continue
            val j = mapper.readTree(f)
            val w = j["size"][0].asInt()
            val h = j["size"][1].asInt()
            val pics = j["people"].map { p ->
                if (p.size() > 3) {
                    // version 4: the saved players
                    val read = p[3].associate { it[0].asInt() to personOf(it, 1) }
                    RoughServeDense.Pic(p[0].asDouble(), read[p[4].asInt()], read[p[5].asInt()])
                } else {
                    val (n, fa) = RoughServe.nearFar(p[2].map { personOf(it) }, w, h)
                    RoughServeDense.Pic(p[0].asDouble(), n, fa)
                }
            }
            fun box(p: RoughPose.Person?) = if (p == null) emptyList() else listOf(p.x1, p.y1, p.x2, p.y2, p.score)
            val eps = allTosses(pics, BASE_LOCAL_S)
            mapper.writeValue(File(dir, "${id}_toss.json"), linkedMapOf("id" to id, "tosses" to eps.map { listOf(it.t, it.near, it.start) },
                "tossesOn" to ONS.associate { o -> onKey(o) to allTosses(pics, BASE_LOCAL_S, o).map { listOf(it.t, it.near, it.start) } },
                "players" to pics.map { listOf(it.t, up(it.near), up(it.far), box(it.near), box(it.far)) }))
            println("basetoss $id: ${pics.size} pictures, ${eps.size} tosses")
        }
    }

    /** Mode pics (see the class text): args natives, jobs, out folder, the quick looks ("1", "2,4" or "1,2,4"), [read2]. */
    private fun pics(args: Array<String>) {
        val natives = File(args[1])
        val jobs = mapper.readTree(File(args[2]))
        val outDir = File(args[3]).apply { mkdirs() }
        val QS = args[4].split(",").map { it.toInt() }
        val read2 = args.getOrNull(5) == "read2"
        val media = RoughMedia(File(natives, "ffmpeg/bin/ffmpeg.exe").absolutePath, File(natives, "ffmpeg/bin/ffprobe.exe").absolutePath)
        val video = File(jobs["video"].asText())
        val probe = media.probe(video)
        val start = media.startTime(video)
        val (w, h) = RoughMedia.frameSize(probe)
        val frames = probe.frameTimes
        fun nearestFrame(x: Double): Double {
            var i = java.util.Arrays.binarySearch(frames, x)
            if (i >= 0) return frames[i]
            i = -i - 1
            return listOfNotNull(frames.getOrNull(i - 1), frames.getOrNull(i)).minBy { abs(it - x) }
        }
        val threads = OnnxRoughRunner.poseThreads(Runtime.getRuntime().availableProcessors())
        RoughPose(File(natives, "models/" + RoughPose.DETECTOR_FILE), File(natives, "models/" + RoughPose.POSE_FILE), threads).use { pose ->
            for (pc in jobs["pieces"]) {
                val id = pc["id"].asText()
                val out = File(outDir, "$id.json")
                if (out.exists()) continue
                val t0 = pc["t0"].asDouble()
                val t1 = pc["t1"].asDouble()
                val keys = probe.pictureTimes.filter { it >= t0 && it <= t1 }
                val nextKey = probe.pictureTimes.firstOrNull { it > t1 }
                // the pictures of each quick look: (time, keyframe)
                val qTimes = QS.associateWith { q ->
                    keys.indices.flatMap { i ->
                        val k = keys[i]
                        val k2 = keys.getOrNull(i + 1) ?: nextKey
                        listOf(k) + (if (k2 == null) emptyList() else (1 until q).map { j -> nearestFrame(k + j * (k2 - k) / q) }.filter { it <= t1 && it > k })
                    }.distinct()
                }
                val keySet = keys.toSet()
                val clocks = QS.associateWith { Clock() }
                val trackers = QS.associateWith { VarTracker(pose, w, h, clocks[it]!!) }
                val pics = QS.associateWith { ArrayList<List<Any?>>() }
                val trig = QS.associateWith { ArrayList<Double>() }
                var read2N = 0L
                val tp = System.nanoTime()
                val qAll = QS.sumOf { qTimes[it]!!.size }
                var qDone = 0
                for (part in keys.chunked(8)) {
                    val p0 = part.first()
                    val p1 = keys.getOrNull(keys.indexOf(part.last()) + 1) ?: (t1 + 1e-6)
                    val inPart = { t: Double -> t >= p0 - 1e-9 && t < p1 - 1e-9 }
                    var a = System.nanoTime()
                    val keyImgs = if (1 in QS) media.framesAt(video, probe, part.toDoubleArray(), !probe.fps1, start) else emptyList()
                    clocks[1]?.let { it.read += System.nanoTime() - a }
                    val full = (qTimes[4] ?: qTimes[QS.max()]!!).filter(inPart)
                    a = System.nanoTime()
                    val fullImgs = if (QS.any { it > 1 }) media.framesAt(video, probe, full.toDoubleArray(), false, start) else emptyList()
                    val fullN = System.nanoTime() - a
                    clocks[2]?.let { it.read += fullN }
                    clocks[4]?.let { it.read += fullN }
                    if (read2 && 2 in QS) {
                        a = System.nanoTime()
                        media.framesAt(video, probe, qTimes[2]!!.filter(inPart).toDoubleArray(), false, start)
                        read2N += System.nanoTime() - a
                    }
                    val img = HashMap<Double, ByteArray?>()
                    full.forEachIndexed { j, t -> img[t] = fullImgs.getOrNull(j) }
                    for (q in QS) {
                        val ts = if (q == 1) part else qTimes[q]!!.filter(inPart)
                        for ((j, t) in ts.withIndex()) {
                            val im = (if (q == 1) keyImgs.getOrNull(j) else img[t]) ?: continue
                            val (n, f) = trackers[q]!!.picture(t, t in keySet, im)
                            val tr = RoughDeepSearch.isTrigger(n, f)
                            if (tr) trig[q]!!.add(t)
                            pics[q]!!.add(listOf(t, t in keySet, up(n), up(f), f?.height, tr, n != null, f != null))
                            if (++qDone % PROGRESS_N == 0) progress("$id: quick looks ${qDone} of $qAll pictures, %.0f s".format(java.util.Locale.ROOT, (System.nanoTime() - tp) / 1e9))
                        }
                    }
                }
                // the groups of each quick look; the close look of each group once
                val groups = QS.associateWith { q ->
                    val gs = ArrayList<DoubleArray>()
                    for (t in trig[q]!!) { val last = gs.lastOrNull(); if (last != null && t - last[1] < RoughDeepSearch.MERGE_S) last[1] = t else gs.add(doubleArrayOf(t, t)) }
                    gs.map { it[0] to it[1] }
                }
                val dense = LinkedHashMap<Pair<Double, Double>, Map<String, Any?>>()
                val allGroups = groups.values.flatten().distinct().sortedBy { it.first }
                var closeN = 0
                for (g in allGroups) {
                    val p4 = RoughDeepSearch.densePlan(frames, g.first, g.second)
                    val p10 = densePlan(frames, g.first, g.second, 10.0)
                    check(p4.ten.contentEquals(p10.ten) && p4.anchors == p10.anchors && p10.sub.containsAll(p4.sub)) { "dense plans differ at $g" }
                    val c4 = Clock()
                    val c10 = Clock()
                    val readIdx = (p10.read + p4.read).distinct().sorted()
                    var a = System.nanoTime()
                    val dec = readIdx.map { p10.ten[it] }.chunked(RoughServeStage.DENSE_CHUNK).flatMap { media.framesAt(video, probe, it.toDoubleArray(), false, start) }
                    val readN = System.nanoTime() - a
                    c4.read = readN
                    c10.read = readN
                    val img = HashMap<Int, ByteArray?>()
                    readIdx.forEachIndexed { q, i -> img[i] = dec.getOrNull(q) }
                    val det = HashMap<Int, Pair<RoughPose.Person?, RoughPose.Person?>?>()
                    var cur = c4
                    fun players(i: Int) = det.getOrPut(i) {
                        val pic = if (img.containsKey(i)) img[i] else {
                            val b = System.nanoTime()
                            media.framesAt(video, probe, doubleArrayOf(p10.ten[i]), false, start).firstOrNull().also { img[i] = it; c4.read += System.nanoTime() - b; c10.read += System.nanoTime() - b }
                        }
                        pic?.let {
                            val b = System.nanoTime()
                            val r = pose.players(it, w, h)
                            cur.search += System.nanoTime() - b
                            cur.searches++
                            r
                        }
                    }
                    fun player(i: Int, near: Boolean) = players(i)?.let { if (near) it.first else it.second }
                    fun boxAt(i: Int, near: Boolean): FloatArray? {
                        val lo = p10.anchors.filter { it <= i }.asReversed().firstOrNull { player(it, near) != null }
                        val hi = p10.anchors.filter { it >= i }.firstOrNull { player(it, near) != null }
                        val x = lo ?: hi ?: return null
                        val y = hi ?: lo!!
                        val pl = player(x, near)!!
                        val ph = player(y, near)!!
                        val f = if (x == y) 0.0 else (p10.ten[i] - p10.ten[x]) / (p10.ten[y] - p10.ten[x])
                        fun mix(u: Float, v: Float) = (u + (v - u) * f).toFloat()
                        return RoughDeepSearch.grown(mix(pl.x1, ph.x1), mix(pl.y1, ph.y1), mix(pl.x2, ph.x2), mix(pl.y2, ph.y2), w, h)
                    }
                    val got = HashMap<Int, RoughServeDense.Pic>()
                    fun read(i: Int) {
                        val pic = img[i]
                        got[i] = if (pic == null) RoughServeDense.Pic(p10.ten[i], null, null) else {
                            val bn = boxAt(i, true)
                            val bf = boxAt(i, false)
                            val b = System.nanoTime()
                            val r = RoughServeDense.Pic(p10.ten[i], bn?.let { pose.poseBox(pic, w, h, it) }, bf?.let { pose.poseBox(pic, w, h, it) })
                            cur.pose += System.nanoTime() - b
                            cur.poses += listOfNotNull(bn, bf).size
                            r
                        }
                    }
                    p4.sub.forEach { read(it) }
                    cur = c10
                    p10.sub.filter { it !in got }.forEach { read(it) }
                    // the 10/s times: the 4/s part and the rest
                    c10.search += c4.search; c10.searches += c4.searches; c10.pose += c4.pose; c10.poses += c4.poses
                    val l4 = p4.sub.map { got[it]!! }
                    val l10 = p10.sub.map { got[it]!! }
                    fun ep(e: Ep) = listOf(e.t, e.near, e.start)
                    fun first(l: List<RoughServeDense.Pic>) = RoughServeDense.toss(l)?.let { listOf(it.t, it.near) }
                    // version 5: the lab copy of the first toss must give the app result at the app limit
                    for (l in listOf(l4, l10)) check(firstToss(l, RoughServeDense.ON)?.let { listOf(it.t, it.near) } == first(l)) { "firstToss differs from the app at $g" }
                    dense[g] = linkedMapOf("a" to g.first, "b" to g.second, "clock4" to c4.map(), "clock10" to c10.map(),
                        "first4" to first(l4), "first10" to first(l10), "all4" to allTosses(l4).map { ep(it) }, "all10" to allTosses(l10).map { ep(it) },
                        "pics10" to p10.sub.map { i -> val p = got[i]!!; listOf(p.t, i in p4.sub, up(p.near), up(p.far), p.far?.height) },
                        // version 5, the exploration of the start limit ON (the main count uses first4/10 and all4/10)
                        "on" to ONS.associate { o -> onKey(o) to linkedMapOf("first4" to firstToss(l4, o)?.let { listOf(it.t, it.near) },
                            "first10" to firstToss(l10, o)?.let { listOf(it.t, it.near) }, "all4" to allTosses(l4, null, o).map { ep(it) },
                            "all10" to allTosses(l10, null, o).map { ep(it) }) })
                    if (++closeN % 25 == 0) progress("$id: close looks $closeN of ${allGroups.size}, %.0f s".format(java.util.Locale.ROOT, (System.nanoTime() - tp) / 1e9))
                }
                mapper.writeValue(out, linkedMapOf("id" to id, "t0" to t0, "t1" to t1, "size" to listOf(w, h),
                    "quick" to QS.associate { q -> q.toString() to linkedMapOf("clock" to clocks[q]!!.map(), "pictures" to pics[q]!!.size,
                        "groups" to groups[q]!!.map { listOf(it.first, it.second) }, "pics" to pics[q]) },
                    "read2S" to if (read2) read2N / 1e9 else null, "dense" to dense.values.toList()))
                progress("$id: ${keys.size} keyframes; groups " + QS.joinToString(" ") { "$it/s ${groups[it]!!.size}" } + "; close looks ${dense.size}")
            }
        }
    }
}
