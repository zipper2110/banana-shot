package org.litvin.autodetect.rough

import com.fasterxml.jackson.databind.ObjectMapper
import org.litvin.ApplicationLayout
import java.io.File

/**
 * S5 lab check (E496 follow-up, serve coverage, 2026-12-20): the people at a high picture rate in a window around each
 * row start, as input for a dense serve read (the toss, the serve time, the end and the side).
 * Arguments: the video, the rows JSON ({"rows": [{"id": .., "t": <the window center, s>}]}), the output JSON, the
 * pictures each second (0: every frame; "key": the keyframes), the half window (s; a row with t0 and t1 has its own window), the mode, the model folder, the most rows (optional).
 * Modes:
 * - "full": the app pose ([RoughPose.persons]: the detector on the frame and the tiles, the pose on each box) on each
 *   picture;
 * - "crop": the app pose only on the anchor pictures (one each second); there the near and the far player of
 *   [RoughServe.nearFar]; on the other pictures the pose only on the 2 player boxes, linear between the anchors and
 *   [GROW] larger (as pose_dense.py of the lab), with no detector.
 * Output: for each row the pictures (time, people as in ServeLabMain: x1, y1, x2, y2, score, 17 x (x, y, conf); in
 * "crop" mode the near player first, then the far player, a missing one as an empty list) and the seconds of the
 * decode, the detector and the pose.
 * Speed switches (S5 deep search speed, stage 2, 2026-12-21; both off by default, so the base run does not change):
 * - -Ddense.prefetch=1: a reader thread decodes the pictures of the next row while the models work on this row (the same
 *   pictures and the same people; "waitS" = the time this row waited for its pictures);
 * - -Ddense.track=S (crop mode): the detector at the row start and then only each S seconds, or [RETRY_S] after a player
 *   was missing or lost (crop pose score under [LOST]); between, the box of each player is the box of the last detector
 *   picture, moved by the change of the keypoint center of the last crop pose. No interpolation to a later anchor.
 */
object ServeDenseLabMain {
    private const val GROW = 0.30
    private const val CHUNK = 30
    private const val RETRY_S = 3.0
    private const val LOST = 0.3f
    private const val KP_CONF = 0.3f

    /** The mean (x, y) of the keypoints with a score of [KP_CONF] or more; null with fewer than 4. */
    private fun kpCenter(p: RoughPose.Person): FloatArray? {
        var sx = 0f; var sy = 0f; var n = 0
        for (k in 0 until p.kp.size / 3) if (p.kp[3 * k + 2] >= KP_CONF) { sx += p.kp[3 * k]; sy += p.kp[3 * k + 1]; n++ }
        return if (n < 4) null else floatArrayOf(sx / n, sy / n)
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val video = File(args[0])
        val mapper = ObjectMapper()
        val rows = mapper.readTree(File(args[1]))["rows"].toList()
        val out = File(args[2])
        // "key": the keyframes only (the pictures of the probe, a cheap decode)
        val key = args[3] == "key"
        val rate = if (key) 1.0 else args[3].toDouble()
        // crop mode: the full detector on one anchor picture each [anchorS] seconds
        val anchorS = System.getProperty("dense.anchorS", "1").toDouble()
        val half = args[4].toDouble()
        val crop = args[5] == "crop"
        val models = File(args[6])
        val most = args.getOrNull(7)?.toInt() ?: Int.MAX_VALUE
        val layout = ApplicationLayout.current()
        val media = RoughMedia(layout.ffmpegExecutable, layout.ffprobeExecutable)
        val probe = media.probe(video)
        val start = media.startTime(video)
        val (w, h) = RoughMedia.frameSize(probe)
        val ft = probe.frameTimes
        val threads = OnnxRoughRunner.poseThreads(Runtime.getRuntime().availableProcessors())
        val prefetch = System.getProperty("dense.prefetch", "0") == "1"
        val track = System.getProperty("dense.track", "0").toDouble()
        val result = ArrayList<Map<String, Any?>>()
        // the frame times of each row: every frame, or the frame nearest to each step of 1 / rate;
        // a row with t0 and t1 gives its own window (a gap); else c - half .. c + half
        val plans = rows.take(most).mapNotNull { row ->
            val c = row["t"].asDouble()
            val w0 = row["t0"]?.asDouble() ?: (c - half)
            val w1 = row["t1"]?.asDouble() ?: (c + half)
            val inWin = (if (key) probe.pictureTimes.toList() else ft.toList()).filter { it >= w0 && it <= w1 }
            val times = if (rate <= 0 || key) inWin else {
                val step = 1.0 / rate
                generateSequence(w0) { it + step }.takeWhile { it <= w1 + 1e-9 }
                    .mapNotNull { t -> inWin.minByOrNull { Math.abs(it - t) } }.distinct().toList()
            }
            if (times.isEmpty()) null else row to times
        }
        // ffmpeg gives no frames for a select filter with many times: read in parts of [CHUNK] times
        fun decode(times: List<Double>): Pair<List<ByteArray?>, Double> {
            val a = System.nanoTime()
            val pics = times.chunked(CHUNK).flatMap { media.framesAt(video, probe, it.toDoubleArray(), key && !probe.fps1, start) }
            return pics to (System.nanoTime() - a) / 1e9
        }
        val reader = if (prefetch) java.util.concurrent.Executors.newSingleThreadExecutor() else null
        var next = reader?.takeIf { plans.isNotEmpty() }?.submit<Pair<List<ByteArray?>, Double>> { decode(plans[0].second) }
        var detN = 0
        val wallStart = System.nanoTime()
        RoughPose(File(models, RoughPose.DETECTOR_FILE), File(models, RoughPose.POSE_FILE), threads).use { pose ->
            val poseOne = RoughPose::class.java.getDeclaredMethod("pose", ByteArray::class.java, Int::class.java, Int::class.java, FloatArray::class.java)
                .apply { isAccessible = true }
            fun onBox(bgr: ByteArray, b: FloatArray): RoughPose.Person = poseOne.invoke(pose, bgr, w, h, b) as RoughPose.Person
            fun grown(x1: Float, y1: Float, x2: Float, y2: Float): FloatArray {
                val gx = (x2 - x1) * GROW.toFloat() / 2; val gy = (y2 - y1) * GROW.toFloat() / 2
                return floatArrayOf(maxOf(0f, x1 - gx), maxOf(0f, y1 - gy), minOf(w - 1f, x2 + gx), minOf(h - 1f, y2 + gy))
            }
            for ((k, plan) in plans.withIndex()) {
                val (row, times) = plan
                val c = row["t"].asDouble()
                val rowStart = System.nanoTime()
                val (pics, decodeS) = if (reader == null) decode(times) else {
                    val mine = next!!
                    next = if (k + 1 < plans.size) reader.submit<Pair<List<ByteArray?>, Double>> { decode(plans[k + 1].second) } else null
                    mine.get()
                }
                val waitS = (System.nanoTime() - rowStart) / 1e9
                var detS = 0.0
                var poseS = 0.0
                val detBefore = detN
                val people = ArrayList<List<List<Float>>>()
                fun personRow(p: RoughPose.Person?): List<Float> = if (p == null) emptyList() else listOf(p.x1, p.y1, p.x2, p.y2, p.score) + p.kp.toList()
                if (!crop) {
                    for (img in pics) {
                        val a = System.nanoTime()
                        people.add(if (img == null) emptyList() else pose.persons(img, w, h).map { personRow(it) })
                        poseS += (System.nanoTime() - a) / 1e9
                    }
                } else if (track > 0) {
                    // box tracking: the detector box of each player (near, far), moved by the keypoint center change
                    var lastDet = Double.NEGATIVE_INFINITY
                    val ref = arrayOfNulls<RoughPose.Person>(2)
                    val refC = arrayOfNulls<FloatArray>(2)
                    val lastC = arrayOfNulls<FloatArray>(2)
                    var retry = false
                    for ((i, img) in pics.withIndex()) {
                        if (img == null) { people.add(listOf(emptyList(), emptyList())); continue }
                        val t = times[i]
                        if (t - lastDet >= track - 1e-6 || (retry && t - lastDet >= RETRY_S - 1e-6)) {
                            val a = System.nanoTime()
                            val (n, f) = RoughServe.nearFar(pose.persons(img, w, h), w, h)
                            detS += (System.nanoTime() - a) / 1e9
                            detN++
                            ref[0] = n; ref[1] = f
                            for (s in 0..1) { refC[s] = null; lastC[s] = null }
                            lastDet = t
                        }
                        val a = System.nanoTime()
                        val out = (0..1).map { s ->
                            val r = ref[s] ?: return@map null
                            val rc = refC[s]; val lc = lastC[s]
                            val dx = if (rc != null && lc != null) lc[0] - rc[0] else 0f
                            val dy = if (rc != null && lc != null) lc[1] - rc[1] else 0f
                            onBox(img, grown(r.x1 + dx, r.y1 + dy, r.x2 + dx, r.y2 + dy))
                        }
                        poseS += (System.nanoTime() - a) / 1e9
                        retry = ref.any { it == null }
                        for (s in 0..1) {
                            val p = out[s] ?: continue
                            if (p.score < LOST) { retry = true; continue }
                            val cc = kpCenter(p) ?: continue
                            if (refC[s] == null) refC[s] = cc
                            lastC[s] = cc
                        }
                        people.add(listOf(personRow(out[0]), personRow(out[1])))
                    }
                } else {
                    // the anchors: the picture nearest to each whole second of the window
                    val anchors = times.indices.groupBy { Math.round(times[it] / anchorS) }.values.map { g -> g.minByOrNull { Math.abs(times[it] / anchorS - Math.round(times[it] / anchorS)) }!! }
                    val found = HashMap<Int, Pair<RoughPose.Person?, RoughPose.Person?>>()
                    for (i in anchors) {
                        val img = pics[i] ?: continue
                        val a = System.nanoTime()
                        found[i] = RoughServe.nearFar(pose.persons(img, w, h), w, h)
                        detS += (System.nanoTime() - a) / 1e9
                        detN++
                    }
                    fun boxAt(i: Int, near: Boolean): FloatArray? {
                        val ks = found.keys.sorted().filter { k -> (if (near) found[k]!!.first else found[k]!!.second) != null }
                        if (ks.isEmpty()) return null
                        val lo = ks.lastOrNull { it <= i } ?: ks.first()
                        val hi = ks.firstOrNull { it >= i } ?: ks.last()
                        val pl = if (near) found[lo]!!.first!! else found[lo]!!.second!!
                        val ph = if (near) found[hi]!!.first!! else found[hi]!!.second!!
                        val f = if (hi == lo) 0.0 else (times[i] - times[lo]) / (times[hi] - times[lo])
                        fun mix(a: Float, b: Float) = (a + (b - a) * f).toFloat()
                        return grown(mix(pl.x1, ph.x1), mix(pl.y1, ph.y1), mix(pl.x2, ph.x2), mix(pl.y2, ph.y2))
                    }
                    for ((i, img) in pics.withIndex()) {
                        if (img == null) { people.add(listOf(emptyList(), emptyList())); continue }
                        val a = System.nanoTime()
                        val n = boxAt(i, true)?.let { onBox(img, it) }
                        val f = boxAt(i, false)?.let { onBox(img, it) }
                        poseS += (System.nanoTime() - a) / 1e9
                        people.add(listOf(personRow(n), personRow(f)))
                    }
                }
                val rowS = (System.nanoTime() - rowStart) / 1e9
                result.add(mapOf("id" to row["id"].asText(), "t" to c, "times" to times, "people" to people,
                    "decodeS" to decodeS, "detectS" to detS, "poseS" to poseS, "waitS" to waitS, "rowS" to rowS, "detN" to detN - detBefore))
                println("row ${row["id"].asText()} at %.1f: %d pictures (%d not read), decode %.1f s (wait %.1f s), detect %.1f s (%d), pose %.1f s, row %.1f s".format(
                    java.util.Locale.ROOT, c, times.size, pics.count { it == null }, decodeS, waitS, detS, detN - detBefore, poseS, rowS))
            }
        }
        reader?.shutdownNow()
        val wallS = (System.nanoTime() - wallStart) / 1e9
        mapper.writeValue(out, mapOf("video" to video.absolutePath, "rate" to rate, "half" to half, "mode" to args[5], "w" to w, "h" to h,
            "threads" to threads, "prefetch" to prefetch, "track" to track, "anchorS" to anchorS, "wallS" to wallS, "detN" to detN, "rows" to result))
        println("rows ${result.size}")
        println("wall %.1f s, detector calls %d".format(java.util.Locale.ROOT, wallS, detN))
        // a step with no person in any picture is a fault (no frames read, wrong arguments): exit code 3
        @Suppress("UNCHECKED_CAST")
        val seen = result.sumOf { r -> (r["people"] as List<List<List<Float>>>).count { p -> p.any { it.isNotEmpty() } } }
        println("pictures with a person $seen")
        if (seen == 0) kotlin.system.exitProcess(3)
    }
}
