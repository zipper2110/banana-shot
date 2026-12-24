package org.litvin.autodetect.rough

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * S5 lab measure (gap program, 2026-12-24, "Compare the deep search with a baseline that is not optimized"; plan in
 * docs/auto-analysis/s5-deep-baseline-plan.md). The app code is not changed: this tool calls it, and it has a copy of
 * the tracker of [RoughDeepSearch] (the same steps) that also logs each search and each player of each picture.
 *
 * The context JSON of a match: {"mid", "video", "doubles", "range": [a, b] (seconds of the file), "court": 8 values or
 * null (doubles), "rows": [{"start", "end", "near", "side"}]} = all rows of the deep search input of the app (the found
 * rows and the rows that the fault rule removed; "end" as RoughRows.Row.end) with their serve reads.
 *
 * Modes (args[0]):
 * - gaps <context> <out>: no models; the gaps of [RoughDeepSearch.gaps].
 * - track <natives> <context> <out> [most gaps]: part A; the trigger pass of the app on the gaps, with the copy of the
 *   tracker (the log).
 * - check <natives> <context> <out> <n>: the app ([RoughDeepSearch.runGaps]) and the copy on the first n gaps; the
 *   people of each trigger picture must be the same (exit code 3 when not).
 * - frag <natives> <jobs> <out folder>: part B; for each fragment of the jobs JSON ({"context", "frags": [{"id", "t0",
 *   "t1", "drop": [row indexes], "rate": 0 = each frame, else pictures each second}]}): (1) the baseline: all people
 *   ([RoughPose.persons]) on each picture, no tracking; (2) the app deep search on the gap of the fragment (the row
 *   indexes of "drop" are not in the input: "as if missed"), the gap cut at the fragment end; (3) the copy of the
 *   tracker on the same gap with 4 search plans ([PLANS]): the app (6 s, 3 s after a missing or lost player, which are
 *   7 and 4 keyframes), 6 and 3 keyframes as intended, a search at once after a missing or lost player, a search each
 *   3 keyframes. One JSON for each fragment.
 * natives = the folder with ffmpeg/bin and models (target/native/windows-x64).
 */
object DeepBaselineLabMain {
    private val mapper = ObjectMapper()

    /** A match context (see the class text). */
    class Ctx(val mid: String, val video: File, val doubles: Boolean, val range: ClosedFloatingPointRange<Double>,
              val court: DoubleArray?, val rows: List<RoughRows.Row>, val serves: List<RoughServe.Serve>)

    fun readCtx(f: File): Ctx {
        val j = mapper.readTree(f)
        val rows = j["rows"].toList()
        return Ctx(j["mid"].asText(), File(j["video"].asText()), j["doubles"].asBoolean(),
            j["range"][0].asDouble()..j["range"][1].asDouble(),
            j["court"]?.takeIf { it.isArray }?.map { it.asDouble() }?.toDoubleArray(),
            rows.map { RoughRows.Row(it["start"].asDouble(), it["end"].asDouble(), 0.0) },
            rows.map { RoughServe.Serve(it["near"]?.takeIf { n -> !n.isNull }?.asBoolean(), it["side"]?.takeIf { s -> !s.isNull }?.asText()) })
    }

    /** The deep search input of [c] with no rows of [drop]. */
    fun input(c: Ctx, file: RoughServeStage.FileRef, drop: Set<Int> = emptySet()): RoughDeepSearch.Input {
        val keep = c.rows.indices.filter { it !in drop }
        return RoughDeepSearch.Input(listOf(file), keep.map { c.rows[it] },
            RoughServeStage.Output(keep.map { c.serves[it] }, emptySet(), 0, keep.map { c.court }, doubles = c.doubles),
            emptyList(), c.doubles, c.range)
    }

    /**
     * A search plan: a search each [trackS] s, or [retryS] s after a player was missing or lost; a time counts when it is
     * at most [tol] s short. The app has a tolerance of 1e-6 s, so on keyframes 0.9998 s apart its 6 s and 3 s are 7 and
     * 4 keyframes; the other plans have half a keyframe distance (0.5 s), so their times are what their names say.
     */
    data class Plan(val name: String, val trackS: Double, val retryS: Double, val tol: Double = HALF_KEY)

    private const val HALF_KEY = 0.5
    val APP = Plan("app", RoughDeepSearch.TRACK_S, RoughDeepSearch.RETRY_S, 1e-6)
    val PLANS = listOf(APP, Plan("app6-3", RoughDeepSearch.TRACK_S, RoughDeepSearch.RETRY_S), Plan("retry0", RoughDeepSearch.TRACK_S, 0.0),
        Plan("track3", 3.0, 3.0))

    fun person(p: RoughPose.Person?): List<Float> = if (p == null) emptyList() else listOf(p.x1, p.y1, p.x2, p.y2, p.score) + p.kp.toList()

    /**
     * The copy of RoughDeepSearch.Tracker with the plan [plan] (with [APP] the same steps as the app), with the log: each
     * search (time, reason, the near and the far player) in [searches].
     * Reasons: "start" (the gap start), "track" (the planned search after [Plan.trackS]), or the players that set the
     * retry at the picture before: "near:missing", "far:lost" and so on (a player missing in the search, or a crop pose
     * score under [RoughDeepSearch.LOST]).
     */
    class LogTracker(private val pose: RoughPose, private val w: Int, private val h: Int, private val plan: Plan) {
        private var lastDet = Double.NEGATIVE_INFINITY
        private val ref = arrayOfNulls<RoughPose.Person>(2)
        private val refC = arrayOfNulls<FloatArray>(2)
        private val lastC = arrayOfNulls<FloatArray>(2)
        private var retry = false
        private var why = ""
        var calls = 0
            private set
        val searches = ArrayList<Map<String, Any?>>()

        /** One picture: the crop poses, the crop boxes, the seconds since the search, and whether it searched. */
        class Out(val near: RoughPose.Person?, val far: RoughPose.Person?, val boxes: List<FloatArray?>, val since: Double, val searched: Boolean)

        fun picture(t: Double, img: ByteArray): Out {
            var searched = false
            if (t - lastDet >= plan.trackS - plan.tol || (retry && t - lastDet >= plan.retryS - plan.tol)) {
                val reason = when {
                    lastDet == Double.NEGATIVE_INFINITY -> "start"
                    t - lastDet >= plan.trackS - plan.tol -> "track"
                    else -> why
                }
                val people = pose.persons(img, w, h)
                val (n, f) = RoughServe.nearFar(people, w, h)
                calls++
                ref[0] = n
                ref[1] = f
                for (s in 0..1) { refC[s] = null; lastC[s] = null }
                lastDet = t
                searched = true
                searches.add(mapOf("t" to t, "reason" to reason, "people" to people.size, "near" to person(n), "far" to person(f)))
            }
            val boxes = arrayOfNulls<FloatArray>(2)
            val out = (0..1).map { s ->
                val r = ref[s] ?: return@map null
                val rc = refC[s]
                val lc = lastC[s]
                val dx = if (rc != null && lc != null) lc[0] - rc[0] else 0f
                val dy = if (rc != null && lc != null) lc[1] - rc[1] else 0f
                val b = RoughDeepSearch.grown(r.x1 + dx, r.y1 + dy, r.x2 + dx, r.y2 + dy, w, h)
                boxes[s] = b
                pose.poseBox(img, w, h, b)
            }
            retry = ref.any { it == null }
            val reasons = ArrayList<String>()
            for (s in 0..1) if (ref[s] == null) reasons.add("${SIDES[s]}:missing")
            for (s in 0..1) {
                val p = out[s] ?: continue
                if (p.score < RoughDeepSearch.LOST) { retry = true; reasons.add("${SIDES[s]}:lost"); continue }
                val cc = RoughDeepSearch.kpCenter(p) ?: continue
                if (refC[s] == null) refC[s] = cc
                lastC[s] = cc
            }
            why = reasons.joinToString("+")
            return Out(out[0], out[1], boxes.toList(), t - lastDet, searched)
        }
    }

    private val SIDES = listOf("near", "far")

    /** The video of a context, opened: the media, the probe, the start time, the frame size and the file of the input. */
    class Video(val media: RoughMedia, val video: File) {
        val probe = media.probe(video)
        val start = media.startTime(video)
        val size = RoughMedia.frameSize(probe)
        val file = RoughServeStage.FileRef(video, 0.0, probe.seconds, probe)
    }

    /**
     * The trigger pass of the app (RoughDeepSearch.runGaps, part 2) on [gaps] with a [LogTracker] of [plan]: the
     * keyframes of each gap in parts of [RoughDeepSearch.CHUNK], decoded by a reader thread one part ahead.
     * Out: for each gap {"t0", "t1", "searches", "calls", "seconds", "pics": [[t, since, searched, trigger, near crop
     * person, far crop person, near box, far box]]}.
     */
    fun trackGaps(v: Video, pose: RoughPose, gaps: List<RoughDeepSearch.Gap>, plan: Plan): List<Map<String, Any?>> {
        val (w, h) = v.size
        val reader = Executors.newSingleThreadExecutor { r -> Thread(r, "lab-pictures").apply { isDaemon = true } }
        try {
            class Part(val k: Int, val times: DoubleArray, val first: Boolean, val last: Boolean)
            val parts = gaps.indices.flatMap { k ->
                val times = v.probe.pictureTimes.filter { it >= gaps[k].t0 && it <= gaps[k].t1 }
                val c = times.chunked(RoughDeepSearch.CHUNK)
                c.mapIndexed { i, ts -> Part(k, ts.toDoubleArray(), i == 0, i == c.size - 1) }
            }
            fun read(p: Part): Future<List<ByteArray?>> = reader.submit<List<ByteArray?>> { v.media.framesAt(v.video, v.probe, p.times, !v.probe.fps1, v.start) }
            val out = gaps.map { g -> linkedMapOf<String, Any?>("t0" to g.t0, "t1" to g.t1, "pics" to ArrayList<List<Any?>>()) }
            var next = parts.firstOrNull()?.let { read(it) }
            var tr: LogTracker? = null
            var wall = 0L
            for ((i, p) in parts.withIndex()) {
                if (p.first) { tr = LogTracker(pose, w, h, plan); wall = System.nanoTime() }
                val decoded = next!!.get()
                next = parts.getOrNull(i + 1)?.let { read(it) }
                @Suppress("UNCHECKED_CAST") val pics = out[p.k]["pics"] as ArrayList<List<Any?>>
                for ((j, img) in decoded.withIndex()) {
                    if (img == null) continue
                    val o = tr!!.picture(p.times[j], img)
                    pics.add(listOf(p.times[j], o.since, o.searched, RoughDeepSearch.isTrigger(o.near, o.far), person(o.near), person(o.far),
                        o.boxes[0]?.toList() ?: emptyList<Float>(), o.boxes[1]?.toList() ?: emptyList<Float>()))
                }
                if (p.last) {
                    out[p.k]["searches"] = tr!!.searches
                    out[p.k]["calls"] = tr!!.calls
                    out[p.k]["seconds"] = (System.nanoTime() - wall) / 1e9
                }
            }
            return out
        } finally {
            reader.shutdownNow()
        }
    }

    /** The app deep search on [gaps] of [input]: the output and the people of each picture ("trigger", "dense"). */
    fun app(natives: File, input: RoughDeepSearch.Input, gaps: List<RoughDeepSearch.Gap>): Map<String, Any?> {
        val ffmpeg = File(natives, "ffmpeg/bin/ffmpeg.exe").absolutePath
        val ffprobe = File(natives, "ffmpeg/bin/ffprobe.exe").absolutePath
        val trigger = ArrayList<List<Any>>()
        val dense = ArrayList<List<Any>>()
        val threads = OnnxRoughRunner.poseThreads(Runtime.getRuntime().availableProcessors())
        val o = RoughDeepSearch(ffmpeg, ffprobe, File(natives, "models"), threads).runGaps(input, gaps,
            people = { part, _, t, n, f -> (if (part == "trigger") trigger else dense).add(listOf(t, person(n), person(f))) })
        return linkedMapOf("seconds" to o.seconds, "triggerS" to o.triggerSeconds, "denseS" to o.denseSeconds, "gaps" to o.gaps,
            "gapSeconds" to o.gapSeconds, "groups" to o.groups, "pictures" to o.pictures, "detectorCalls" to o.detectorCalls,
            "finds" to o.finds.map { mapOf("toss" to it.toss, "near" to it.near, "side" to it.side, "sure" to it.sure, "g0" to it.groupStart, "g1" to it.groupEnd) },
            "dropped" to o.dropped.map { mapOf("toss" to it.toss, "near" to it.near, "side" to it.side, "why" to it.why.name) },
            "trigger" to trigger, "dense" to dense)
    }

    /** The same people: the same times, the same players, scores and boxes within [tol]. */
    fun samePeople(a: List<Pair<Double, List<List<Float>>>>, b: List<Pair<Double, List<List<Float>>>>, tol: Float = 1e-3f): Int {
        if (a.size != b.size) return -1
        var bad = 0
        for (i in a.indices) {
            val (ta, pa) = a[i]
            val (tb, pb) = b[i]
            val ok = kotlin.math.abs(ta - tb) < 1e-6 && pa.size == pb.size && pa.indices.all { s ->
                pa[s].size == pb[s].size && pa[s].indices.all { q -> kotlin.math.abs(pa[s][q] - pb[s][q]) <= tol * maxOf(1f, kotlin.math.abs(pa[s][q])) }
            }
            if (!ok) bad++
        }
        return bad
    }

    private fun models(natives: File): RoughPose {
        val threads = OnnxRoughRunner.poseThreads(Runtime.getRuntime().availableProcessors())
        return RoughPose(File(natives, "models/" + RoughPose.DETECTOR_FILE), File(natives, "models/" + RoughPose.POSE_FILE), threads)
    }

    private fun media(natives: File) = RoughMedia(File(natives, "ffmpeg/bin/ffmpeg.exe").absolutePath, File(natives, "ffmpeg/bin/ffprobe.exe").absolutePath)

    @JvmStatic
    fun main(args: Array<String>) {
        when (args[0]) {
            "gaps" -> {
                val c = readCtx(File(args[1]))
                val probe = RoughMedia.Probe(DoubleArray(0), false, 100000, DoubleArray(0))
                val gaps = RoughDeepSearch.gaps(input(c, RoughServeStage.FileRef(c.video, 0.0, 100000, probe)))
                mapper.writeValue(File(args[2]), mapOf("mid" to c.mid, "gaps" to gaps.map { listOf(it.t0, it.t1) }))
                println("${c.mid}: ${gaps.size} gaps, %.1f s".format(java.util.Locale.ROOT, gaps.sumOf { it.t1 - it.t0 }))
            }
            "track", "check" -> {
                val natives = File(args[1])
                val c = readCtx(File(args[2]))
                val v = Video(media(natives), c.video)
                val gaps = RoughDeepSearch.gaps(input(c, v.file)).take(if (args[0] == "check") args[4].toInt() else args.getOrNull(4)?.toInt() ?: Int.MAX_VALUE)
                val wall = System.nanoTime()
                val log = models(natives).use { trackGaps(v, it, gaps, APP) }
                val copyS = (System.nanoTime() - wall) / 1e9
                val res = linkedMapOf<String, Any?>("mid" to c.mid, "video" to c.video.absolutePath, "gaps" to log, "seconds" to copyS)
                if (args[0] == "check") {
                    val a = app(natives, input(c, v.file), gaps)
                    @Suppress("UNCHECKED_CAST")
                    val appPics = (a["trigger"] as List<List<Any>>).map { (it[0] as Double) to listOf(it[1] as List<Float>, it[2] as List<Float>) }
                    @Suppress("UNCHECKED_CAST")
                    val copyPics = log.flatMap { g -> (g["pics"] as List<List<Any?>>).map { (it[0] as Double) to listOf(it[4] as List<Float>, it[5] as List<Float>) } }
                    val bad = samePeople(appPics, copyPics)
                    res["check"] = mapOf("appPictures" to appPics.size, "copyPictures" to copyPics.size, "different" to bad, "appSeconds" to a["seconds"])
                    println("check ${c.mid}: ${gaps.size} gaps, app ${appPics.size} pictures, copy ${copyPics.size}, different $bad")
                    mapper.writeValue(File(args[3]), res)
                    if (bad != 0) System.exit(3)
                } else {
                    mapper.writeValue(File(args[3]), res)
                    println("track ${c.mid}: ${gaps.size} gaps, %.0f s of gaps, %.1f s".format(java.util.Locale.ROOT, gaps.sumOf { it.t1 - it.t0 }, copyS))
                }
            }
            "frag" -> frag(File(args[1]), mapper.readTree(File(args[2])), File(args[3]))
            else -> error("mode ${args[0]}")
        }
    }

    /** Part B (mode frag): see the class text. */
    private fun frag(natives: File, jobs: JsonNode, outDir: File) {
        val c = readCtx(File(jobs["context"].asText()))
        val v = Video(media(natives), c.video)
        val (w, h) = v.size
        outDir.mkdirs()
        // the load of the models (the app deep search loads them in each run): measured once, apart from the work
        val load = System.nanoTime()
        models(natives).close()
        File(outDir, "load_${c.mid}.txt").writeText("%.2f\n".format(java.util.Locale.ROOT, (System.nanoTime() - load) / 1e9))
        models(natives).use { pose ->
            for (fr in jobs["frags"]) {
                val id = fr["id"].asText()
                val out = File(outDir, "$id.json")
                if (out.exists()) continue
                val t0 = fr["t0"].asDouble()
                val t1 = fr["t1"].asDouble()
                val rate = fr["rate"].asDouble()
                val drop = fr["drop"].map { it.asInt() }.toSet()
                // (1) the baseline: each frame, or the frame nearest each step of 1 / rate and the keyframes
                val frames = v.probe.frameTimes.filter { it >= t0 && it <= t1 }
                val times = if (rate <= 0.0) frames else {
                    val grid = generateSequence(t0) { it + 1.0 / rate }.takeWhile { it <= t1 + 1e-9 }.map { x -> frames.minBy { kotlin.math.abs(it - x) } }
                    (grid + v.probe.pictureTimes.filter { it >= t0 && it <= t1 }).distinct().sorted().toList()
                }
                val keys = v.probe.pictureTimes.filter { it >= t0 && it <= t1 }.toSet()
                var decodeN = 0L
                var modelN = 0L
                val people = ArrayList<List<Any>>()
                for (chunk in times.chunked(RoughServeStage.DENSE_CHUNK)) {
                    val a = System.nanoTime()
                    val imgs = v.media.framesAt(v.video, v.probe, chunk.toDoubleArray(), false, v.start)
                    decodeN += System.nanoTime() - a
                    for ((j, img) in imgs.withIndex()) {
                        if (img == null) { people.add(listOf(chunk[j], chunk[j] in keys, emptyList<Any>())); continue }
                        val b = System.nanoTime()
                        val ps = pose.persons(img, w, h)
                        modelN += System.nanoTime() - b
                        people.add(listOf(chunk[j], chunk[j] in keys, ps.map { person(it) }))
                    }
                }
                // (2) the app on the gap of the fragment, cut at the fragment end
                val input = input(c, v.file, drop)
                val gap = RoughDeepSearch.gaps(input).filter { minOf(it.t1, t1) > maxOf(it.t0, t0) }.maxByOrNull { minOf(it.t1, t1) - maxOf(it.t0, t0) }
                val run = gap?.let { RoughDeepSearch.Gap(it.file, it.t0, minOf(it.t1, t1)) }
                val app = run?.let { app(natives, input, listOf(it)) }
                // (3) the copy of the tracker with each plan on the same gap
                val plans = run?.let { r -> PLANS.associate { p -> p.name to trackGaps(v, pose, listOf(r), p).single() } }
                mapper.writeValue(out, linkedMapOf("id" to id, "mid" to c.mid, "t0" to t0, "t1" to t1, "rate" to rate, "drop" to drop.toList(),
                    "size" to listOf(w, h), "baseline" to mapOf("pictures" to people.size, "decodeS" to decodeN / 1e9, "modelS" to modelN / 1e9, "people" to people),
                    "gap" to gap?.let { listOf(it.t0, it.t1) }, "run" to run?.let { listOf(it.t0, it.t1) }, "app" to app, "plans" to plans))
                println("frag $id: ${people.size} pictures (decode %.1f s, models %.1f s), gap %s, app %s s, finds %s".format(java.util.Locale.ROOT,
                    decodeN / 1e9, modelN / 1e9, run?.let { "%.1f-%.1f".format(java.util.Locale.ROOT, it.t0, it.t1) }, app?.get("seconds"),
                    (app?.get("finds") as? List<*>)?.size))
            }
        }
    }
}
