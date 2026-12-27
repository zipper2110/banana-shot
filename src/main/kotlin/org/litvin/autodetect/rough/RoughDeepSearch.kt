package org.litvin.autodetect.rough

import io.github.oshai.kotlinlogging.KotlinLogging
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.ceil

/**
 * The deep search (B-83; S5, gap program, 2026-12-22): it reads the gaps between the rows and looks for a serve. It
 * gives possible points for the review; it adds no point itself. No UI and no setting here (S2 connects it).
 *
 * The method is the lab method of the deep search speed night (ws/s5/a_cov, "ps6" = trk6 with prefetch; the lab
 * scripts labtrig.py, trk.py, labeval.py and bwd.py are the reference):
 * 1. Gaps: the stretches of the match range with no row (found rows and removed rows), [MIN_GAP_S] or longer (cut at
 *    the file ends). The R1 rows are read (B-83 R1, 2026-12-22): a toss there gives its serve to the R1 row.
 * 2. Trigger pass: 4 pictures each second of each gap (the user, 2026-12-26: the keyframes and the frames nearest to
 *    the quarters between them, [QUICK_RATE], one decode; before: the keyframes only). The full detector
 *    ([RoughServe.nearFar]) at the gap start, then each [TRACK_S], or [RETRY_S] after a player is missing or lost (crop
 *    pose score under [LOST]), and at once when a player of the last picture is lost (fix 1); between,
 *    the box of each player is the box of the last detector picture, moved by the change of the keypoint center of its
 *    last crop pose. The pose on the 2 player boxes ([GROW] larger). A trigger: the near wrist, or the wrist of a far
 *    player of [FAR_MIN_PX] or more, is [TRIGGER] or more ([RoughServe.wristUp]). Triggers less than [MERGE_S] apart
 *    are one group.
 *    Singles (2026-12-27): the far player of each detector picture is the person nearest to the serve map, the line of the
 *    far servers of the sure rows ([RoughServeMap.farDistance]; before: nearest to the court); with fewer than 5 of them,
 *    the rule of the middle. Doubles: the rule of the middle.
 * 3. A group that starts within [EDGE_AFTER_END_S] after the end of a found or removed row is not read (it belongs to
 *    the row).
 * 4. Dense read of each group: the pictures of the lab 10/s grid ([TEN_FROM_S]..[TEN_TO_S] around the group) nearest to
 *    each step of 1 / [DENSE_RATE] from the first trigger + [DENSE_FROM_S] to the last trigger + [DENSE_TO_S]; the
 *    detector on the grid picture nearest each whole second, the pose on the 2 player boxes, linear between these
 *    pictures (as [RoughServeDense.boxAt]). The toss by [RoughServeDense.toss]; the side: singles the diagonal rule
 *    ([RoughServeDense.singles]), doubles the court rule ([RoughServeDense.doubles] with the trusted row court
 *    nearest in time). Singles: the far player of the detector pictures by the rule of step 2. Singles, the
 *    two-arm rule (the user, 2026-12-27): an event of two arms ([RoughServeDense.twoArms]) comes before a toss of one
 *    arm ([firstServe]).
 * 5. Filters: no toss less than [EDGE_BEFORE_START_S] before the start of a found or removed row, and no toss inside
 *    such a row. Singles, the place rule (the user, 2026-12-26): no toss of a player who surely does not stand where a
 *    server can stand ([RoughServePlace]); the next toss of the group takes its place ([firstServe]). The court is that
 *    of the picture of the toss (the user, 2026-12-27; [CourtTrack.scan], from the court of the nearest clip). When this
 *    scan is not trusted, not clear, or far from the courts of the clips around the toss, these courts must agree
 *    ([RoughServePlace.withScan]). The servers of the sure rows before and after the toss must also say that the place is
 *    wrong ([RoughServeMap.outside]), so a wrong court alone drops no toss (2026-12-27). These tosses are
 *    no serves, so they take no part in the rules of step 6.
 * 6. Fault rules (bwd.py, the backward variant 5-12 s, row start): forward, the next row read of the same end and
 *    side [FAULT_FROM_S]..[FAULT_TO_S] s later, or a later toss of the same end and side more than [SECOND_TO_S] and up
 *    to [FAULT_TO_S] s later before the next row; backward, the read of the row before (its start) or an earlier toss
 *    of the same end and side [FAULT_FROM_S]..[SECOND_TO_S] s before. An event of two arms only ([Toss.armsOnly]) drops no
 *    toss of one arm.
 * 7. Near-row rule (B-83, 2026-12-22): a toss [EDGE_BEFORE_START_S]..[NEAR_ROW_S] s before a row start is the first serve
 *    of that row when the toss has no side, or when the row read is sure and shows the other end ([Drop.NEAR_ROW]).
 * Time: while the models work on a part, a reader thread decodes the pictures of the next part (the same pictures).
 * Lab only (S5, 2026-12-26): the quick look at more pictures each second, all tosses of a group, and the close look at
 * 10/s ([Quick]); the default is the method above.
 * Lab (m1220 and the 5 lab matches, 2026-12-22): 18 of 18 known finds, -43 % of the trigger pass against no tracking.
 * Known limit: in doubles the tracked box can stay on the wrong far player up to [TRACK_S].
 */
class RoughDeepSearch(
    private val ffmpeg: String,
    private val ffprobe: String,
    private val modelDir: File,
    private val threads: Int = Runtime.getRuntime().availableProcessors(),
) {
    /**
     * The input of a run.
     * - [files]: the files of the match on the timeline (as for [RoughServeStage]).
     * - [rows]: all rows of the serve step input (found rows and the rows that the fault rule removed), timeline s.
     * - [serve]: the output of [RoughServeStage.run] on [rows] (the serve reads, and for doubles
     *   [RoughServeStage.Output.courts]); null when the serve step did not run (then no row read).
     * - [r1]: the R1 rows (curve candidates, [org.litvin.autodetect.WarningCandidates.curveCandidates]), timeline s. The
     *   gaps include them; they only name the R1 row of a find ([Find.r1]).
     * - [doubles]: the match format (false: singles or not known).
     * - [range]: the match range on the timeline (s); null: all files.
     */
    class Input(
        val files: List<RoughServeStage.FileRef>,
        val rows: List<RoughRows.Row>,
        val serve: RoughServeStage.Output?,
        val r1: List<ClosedFloatingPointRange<Double>>,
        val doubles: Boolean,
        val range: ClosedFloatingPointRange<Double>? = null,
    )

    /**
     * A serve in a gap: [toss] = the time of the toss (timeline s, the highest wrist of the toss); [near] = the server
     * end (true: near); [side] = "deuce", "ad" or null (not known); [sure] = end and side known. [r1] = the index in
     * [Input.r1] of the R1 row that starts less than [EDGE_BEFORE_START_S] after the toss, or holds it (the toss is its
     * start evidence), or null. Two finds can name the same R1 row: the review gives the serve of the first to the R1
     * row and shows no row for the second ([org.litvin.autodetect.DeepFinds.joined]). [groupStart] and [groupEnd] = the first and the last trigger of its group (timeline s).
     * The start time of a possible point is not decided here (open for the user): use [toss].
     */
    data class Find(
        val toss: Double,
        val near: Boolean,
        val side: String?,
        val sure: Boolean,
        val r1: Int?,
        val groupStart: Double,
        val groupEnd: Double,
    )

    /**
     * Why a toss is not a find: the fault rule forward, the second-serve rule backward, an edge filter, the near-row
     * rule (the first serve of the next row), or the place rule ([RoughServePlace]).
     */
    enum class Drop { FAULT, SECOND_SERVE, EDGE, NEAR_ROW, PLACE }

    /**
     * A toss that is not a find, with the reason (for the log). A group that is not read ([Drop.EDGE] before the dense
     * read) has [toss] = its first trigger and [near] = null.
     */
    data class Dropped(val toss: Double, val near: Boolean?, val side: String?, val why: Drop)

    /**
     * The result: [finds] in time order; [dropped]; the counts of the run: [gaps] and [gapSeconds] (the read gaps),
     * [groups] (trigger groups), [pictures] (with a person), [detectorCalls]; [seconds] = wall time of the run, of it
     * [triggerSeconds] in the trigger pass and [denseSeconds] in the dense read (of this run, not of saved parts);
     * [lostCalls]: the detector calls at once after a lost player (fix 1), also counted in [detectorCalls].
     */
    class Output(
        val finds: List<Find>,
        val dropped: List<Dropped>,
        val gaps: Int,
        val gapSeconds: Double,
        val groups: Int,
        val pictures: Int,
        val detectorCalls: Int,
        val seconds: Double,
        val triggerSeconds: Double = 0.0,
        val denseSeconds: Double = 0.0,
        /** The lab ([Quick.variants]): the finds of each close look and toss rule ([Quick.name]). Empty by default. */
        val variants: Map<String, List<Find>> = emptyMap(),
        /** The lab: the pictures that the close look read at 4/s and at 10/s (each with the poses of the 2 players). */
        val dense4: Int = 0,
        val dense10: Int = 0,
        val lostCalls: Int = 0,
    )

    /**
     * The switches of the quick look (the user, 2026-12-26). The default is the app method: [rate] [QUICK_RATE] (the user
     * chose 4 pictures each second), the first toss, the close look [CLOSE_4Q] (the manager, 2026-12-26: on the saved
     * data of the 4 lab matches it loses no point of [CLOSE_4] and keeps the toss that a grid shift loses, with no new
     * model run). The other values are lab switches:
     * - [rate]: the pictures each second of the trigger pass. 1 = the keyframes; r = the keyframes and, between each 2
     *   keyframes, the frames nearest to the places 1/r .. (r-1)/r (one decode of all frames, one [Tracker]).
     * - [allTosses]: each toss of a group is a serve ([RoughServeDense.serves]); false: only the first (today).
     * - [close]: the close look. [CLOSE_4] = 4/s on the lab grid (the method before 2026-12-26); [CLOSE_10] = all pictures of the 10/s grid;
     *   [CLOSE_4Q] = the 4/s pictures and the trigger-pass pictures in the same window (so that a shift of the grid
     *   cannot lose the 2 pictures of a toss; at most 4 + [rate] pictures each second).
     * - [variants]: the close look reads the 10/s grid, and the run gives the finds of all 3 close looks with both toss
     *   rules ([Output.variants]); the 4/s result is the part of the 10/s pictures on the 4/s grid (the same boxes).
     * A run with a switch that is not the default saves no part for "Continue the run".
     */
    data class Quick(val rate: Int = QUICK_RATE, val allTosses: Boolean = false, val close: String = CLOSE_4Q, val variants: Boolean = false) {
        init {
            require(rate >= 1 && close in listOf(CLOSE_4, CLOSE_10, CLOSE_4Q)) { "quick: $rate $close" }
        }

        companion object {
            const val CLOSE_4 = "close4"
            const val CLOSE_10 = "close10"
            const val CLOSE_4Q = "close4q"

            /** The name of a variant, for example "close4 first" or "close10 all". */
            fun name(close: String, all: Boolean) = close + if (all) " all" else " first"
        }
    }

    /** A gap of the file [file] (index in [Input.files]) from [t0] to [t1] (seconds of the file). */
    data class Gap(val file: Int, val t0: Double, val t1: Double)

    /** The people of one picture, for the lab checks: [part] "trigger" or "dense", the file, the picture time in the file. */
    fun interface Pictures {
        fun picture(part: String, file: Int, t: Double, near: RoughPose.Person?, far: RoughPose.Person?)
    }

    fun isAvailable(): Boolean = RoughServeStage.available(modelDir)

    /**
     * Runs the deep search. [progress] gets 0..1; [cancel] stops it (InterruptedException, as the serve step).
     * [resume]: a folder for the saved parts (each done gap of the trigger pass and each done group of the dense read),
     * so that "Continue the run" does not read them again; [key]: the identity of the run (for example the video
     * identity and the model file names). A saved part with another key, or of other input, is not used. Null: no save.
     */
    fun run(
        input: Input,
        progress: (Double) -> Unit = {},
        cancel: () -> Boolean = { false },
        resume: File? = null,
        key: String = "",
    ): Output = runGaps(input, gaps(input), progress, cancel, resume, key)

    /** [run] on the given [gaps] (the lab checks give the gaps of the lab). [people] gets the people of each picture. */
    internal fun runGaps(
        input: Input,
        gaps: List<Gap>,
        progress: (Double) -> Unit = {},
        cancel: () -> Boolean = { false },
        resume: File? = null,
        key: String = "",
        people: Pictures? = null,
        quick: Quick = Quick(),
    ): Output {
        val wall = System.nanoTime()
        val files = input.files
        val lab = quick != Quick()
        val store = if (lab) null else resume?.let { RoughDeepStore(it, storeKey(key, input, gaps)) }
        val media = RoughMedia(ffmpeg, ffprobe)
        val starts = HashMap<Int, Double>()
        fun startOf(j: Int) = starts.getOrPut(j) { media.startTime(files[j].video) }
        val gapSeconds = gaps.sumOf { it.t1 - it.t0 }
        var pictures = 0
        var calls = 0
        val reader = Executors.newSingleThreadExecutor { r -> Thread(r, "deep-search-pictures").apply { isDaemon = true } }
        try {
            return RoughPose(File(modelDir, RoughPose.DETECTOR_FILE), File(modelDir, RoughPose.POSE_FILE), threads, cancel = cancel).use { pose ->
                // the trusted row courts of each file: doubles for the side rule, singles for the place rule. Always the court
                // nearest in time: the camera can move
                val courts = courtsOf(input)
                val servers = serversOf(input)
                fun middle(g: Gap) = (g.t0 + g.t1) / 2 + files[g.file].startS
                val gapCourt = gaps.map { g -> RoughServePlace.nearest(courts[g.file], middle(g)) }
                // one serve map for a gap: the close look mixes its pictures with those of the trigger pass, so both must choose
                // the far player with the same map
                val gapFar = gaps.map { g -> RoughServeMap.farDistance(servers[g.file], middle(g)) }
                fun gapOf(gr: Group): Int? {
                    val t = gr.start - files[gr.file].startS
                    return gaps.indices.firstOrNull { gaps[it].file == gr.file && t >= gaps[it].t0 - 1e-6 && t <= gaps[it].t1 + 1e-6 }
                }
                // the place rule and the two-arm rule are for singles: not when the match, or the people of the serve step, show
                // doubles (no doubles match with marked serves checked them)
                val singles = !input.doubles && input.serve?.seen != "doubles"
                // 2. the trigger pass, gap by gap, in parts of [CHUNK] keyframes; the reader decodes the next part
                val triggers = arrayOfNulls<DoubleArray>(gaps.size)
                // the trigger-pass people of each file in the windows that a close look can use ([keptQuick]), for the
                // close look [Quick.CLOSE_4Q] (file seconds); a saved gap gives its saved people, so that a continued run
                // has the same pictures as a run with no stop
                val quickPics = if (quick.variants || quick.close == Quick.CLOSE_4Q) HashMap<Int, ArrayList<RoughServeDense.Pic>>() else null
                var lost = 0
                for ((k, g) in gaps.withIndex()) store?.triggers(k)?.let {
                    triggers[k] = it.times; pictures += it.pictures; calls += it.detectorCalls; lost += it.lostCalls
                    quickPics?.getOrPut(g.file) { ArrayList() }?.addAll(it.quick)
                }
                class Part(val k: Int, val times: DoubleArray, val first: Boolean, val last: Boolean)
                val parts = gaps.indices.filter { triggers[it] == null }.flatMap { k ->
                    val g = gaps[k]
                    val p = files[g.file].probe
                    val key0 = p.pictureTimes.filter { it >= g.t0 && it <= g.t1 }
                    val times = if (quick.rate == 1) key0
                    else (key0 + moreTimes(key0.sorted(), p.frameTimes.filter { it >= g.t0 && it <= g.t1 }.sorted(), quick.rate).toList()).sorted()
                    if (times.isEmpty()) {
                        triggers[k] = DoubleArray(0)
                        emptyList()
                    } else {
                        val c = times.chunked(CHUNK)
                        c.mapIndexed { i, ts -> Part(k, ts.toDoubleArray(), i == 0, i == c.size - 1) }
                    }
                }
                fun readPart(p: Part): Future<List<ByteArray?>> {
                    val f = files[gaps[p.k].file]
                    val start = startOf(gaps[p.k].file)
                    return reader.submit<List<ByteArray?>> { media.framesAt(f.video, f.probe, p.times, !f.probe.fps1 && quick.rate == 1, start) }
                }
                var done = gapSeconds - parts.map { it.k }.distinct().sumOf { gaps[it].t1 - gaps[it].t0 }
                var next = parts.firstOrNull()?.let { readPart(it) }
                var tracker: Tracker? = null
                var gapQuick = ArrayList<RoughServeDense.Pic>()
                var found = ArrayList<Double>()
                var gapPictures = 0
                var gapCalls = 0
                for ((i, p) in parts.withIndex()) {
                    if (cancel()) throw InterruptedException("stopped")
                    progress(TRIGGER_SHARE * done / maxOf(gapSeconds, 1e-9))
                    val decoded = get(next!!)
                    next = parts.getOrNull(i + 1)?.let { readPart(it) }
                    val g = gaps[p.k]
                    val f = files[g.file]
                    val (w, h) = RoughMedia.frameSize(f.probe)
                    if (p.first) { tracker = Tracker(pose, w, h, gapFar[p.k]); found = ArrayList(); gapPictures = 0; gapCalls = 0; gapQuick = ArrayList() }
                    for ((j, img) in decoded.withIndex()) {
                        if (cancel()) throw InterruptedException("stopped")
                        val t = p.times[j]
                        if (img == null) continue
                        val (n, fa) = tracker!!.picture(t, img)
                        if (n != null || fa != null) gapPictures++
                        val keyframe = quick.rate == 1 || f.probe.pictureTimes.binarySearch(t) >= 0
                        people?.picture(if (keyframe) "trigger" else "trigger${quick.rate}", g.file, t, n, fa)
                        if (quickPics != null) gapQuick.add(RoughServeDense.Pic(t, n, fa))
                        if (isTrigger(n, fa)) found.add(t + f.startS)
                    }
                    if (p.last) {
                        gapCalls = tracker!!.calls
                        val gapLost = tracker!!.lostCalls
                        triggers[p.k] = found.toDoubleArray()
                        val kept = if (quickPics == null) emptyList()
                        else keptQuick(gapQuick, found.map { it - f.startS }, g.t0, g.t1).also { quickPics.getOrPut(g.file) { ArrayList() }.addAll(it) }
                        store?.saveTriggers(p.k, RoughDeepStore.Triggers(triggers[p.k]!!, gapPictures, gapCalls, gapLost, kept))
                        pictures += gapPictures
                        calls += gapCalls
                        lost += gapLost
                        done += g.t1 - g.t0
                    }
                }
                val triggerS = (System.nanoTime() - wall) / 1e9
                // the groups: the triggers of all gaps in time order, less than [MERGE_S] apart, in one file
                val groups = groupsOf(gaps.indices.flatMap { k -> triggers[k]!!.map { it to gaps[k].file } })
                // 3. a group just after a row end belongs to the row: not read
                val rowSpans = input.rows.map { it.start to RoughRows.wholeEnd(it) }.sortedBy { it.first }
                val dropped = ArrayList<Dropped>()
                val read = groups.withIndex().filter { (_, gr) ->
                    val end = rowSpans.filter { it.second <= gr.start }.maxOfOrNull { it.second }
                    val edge = end != null && gr.start - end <= EDGE_AFTER_END_S
                    if (edge) dropped.add(Dropped(gr.start, null, null, Drop.EDGE))
                    !edge
                }
                val denseStart = System.nanoTime()
                // 4. the dense read of each group; the reader decodes the pictures of the next group
                val tosses = arrayOfNulls<RoughDeepStore.Toss>(groups.size)
                val todo = read.filter { (k, _) ->
                    val saved = store?.dense(k) ?: return@filter true
                    tosses[k] = saved.toss; pictures += saved.pictures; calls += saved.detectorCalls
                    false
                }
                // the lab reads the 10/s grid when a variant needs it; the 4/s pictures are a part of them
                val ten = quick.variants || quick.close == Quick.CLOSE_10
                fun densePlan4(k: Int): DensePlan {
                    val gr = groups[k]
                    val f = files[gr.file]
                    return densePlan(f.probe.frameTimes, gr.start - f.startS, gr.end - f.startS)
                }
                fun densePlan(k: Int): DensePlan {
                    val p4 = densePlan4(k)
                    if (!ten) return p4
                    val gr = groups[k]
                    val f = files[gr.file]
                    val p10 = densePlan(f.probe.frameTimes, gr.start - f.startS, gr.end - f.startS, TEN_RATE)
                    return DensePlan(p10.ten, (p10.sub + p4.sub).distinct().sorted(), p10.anchors, (p10.read + p4.read).distinct().sorted())
                }
                val groupTosses = HashMap<Int, Map<String, List<Toss>>>()
                var dense4 = 0
                var dense10 = 0
                // the court scans of the place rule: group and picture -> the trusted court (empty: not trusted)
                val scanned = HashMap<Pair<Int, Int>, List<CourtTrack.Scan>>()
                val scanChanged = HashSet<Pair<Int, Double>>()
                var scanNanos = 0L
                fun readDense(k: Int, plan: DensePlan): Future<List<ByteArray?>> {
                    val j = groups[k].file
                    val f = files[j]
                    val start = startOf(j)
                    return reader.submit<List<ByteArray?>> {
                        plan.read.map { plan.ten[it] }.chunked(RoughServeStage.DENSE_CHUNK).flatMap { media.framesAt(f.video, f.probe, it.toDoubleArray(), false, start) }
                    }
                }
                var nextD = todo.firstOrNull()?.let { (k, _) -> densePlan(k).let { it to readDense(k, it) } }
                for ((i, kv) in todo.withIndex()) {
                    if (cancel()) throw InterruptedException("stopped")
                    progress(TRIGGER_SHARE + (1 - TRIGGER_SHARE) * i / todo.size)
                    val (k, gr) = kv
                    val (plan, pending) = nextD!!
                    val decoded = get(pending)
                    nextD = todo.getOrNull(i + 1)?.let { (k2, _) -> densePlan(k2).let { it to readDense(k2, it) } }
                    val f = files[gr.file]
                    val (w, h) = RoughMedia.frameSize(f.probe)
                    val img = HashMap<Int, ByteArray?>()
                    plan.read.forEachIndexed { q, idx -> img[idx] = decoded.getOrNull(q) }
                    val r = denseRead(pose, plan, img, w, h, cancel, gapOf(gr)?.let { gapFar[it] }) { idx ->
                        media.framesAt(f.video, f.probe, doubleArrayOf(plan.ten[idx]), false, startOf(gr.file)).firstOrNull()
                    }
                    val p4 = if (ten) densePlan4(k) else plan
                    val at4 = p4.sub.map { plan.ten[it] }.toHashSet()
                    val pics4 = if (ten) r.pics.filter { it.t in at4 } else r.pics
                    r.pics.forEach { people?.picture(if (it.t in at4) "dense" else "dense10", gr.file, it.t, it.near, it.far) }
                    val court = gapOf(gr)?.let { gapCourt[it] }
                    fun rule(ps: List<RoughServeDense.Pic>, toss: RoughServeDense.Toss): RoughServe.Serve =
                        if (input.doubles) court?.let { RoughServeDense.doubles(ps, RoughServeStage.courtMap(it), toss) } ?: RoughServe.Serve(toss.near, null)
                        else RoughServeDense.singles(ps, toss)
                    fun picsOf(close: String): List<RoughServeDense.Pic> = when (close) {
                        Quick.CLOSE_10 -> r.pics
                        Quick.CLOSE_4Q -> closeQ(pics4, quickPics?.get(gr.file).orEmpty(), gr.start - f.startS, gr.end - f.startS)
                        else -> pics4
                    }
                    // the court of the decoded picture nearest to [t] (seconds of the file), from the court of the nearest clip
                    fun scanAt(t: Double): CourtTrack.Scan? {
                        val idx = scanPicture(img.keys.filter { img[it] != null }.associateWith { plan.ten[it] }, t) ?: return null
                        val from = RoughServePlace.nearest(courts[gr.file], t + f.startS) ?: return null
                        return scanned.getOrPut(k to idx) {
                            val t0 = System.nanoTime()
                            try {
                                CourtTrack(CourtDetect(w, h), 0) { null }.scan(img[idx]!!, from)
                            } catch (e: Exception) {
                                if (e is InterruptedException) throw e
                                logger.warn(e) { "The court scan of a toss failed" }
                                null
                            }.also { scanNanos += System.nanoTime() - t0 }.let { listOfNotNull(it) }
                        }.firstOrNull()
                    }
                    // the place rule: the player of the toss at [t] (seconds of the file) does not stand where a server can stand
                    fun outside(ps: List<RoughServeDense.Pic>, near: Boolean, t: Double): Boolean {
                        if (!singles) return false
                        fun on(scan: CourtTrack.Scan?) = RoughServePlace.outside(ps, near, t, h, RoughServePlace.withScan(courts[gr.file], t + f.startS, near, w, scan))
                        // the servers judge first, and most tosses then need no scan. A toss that the edge rule drops gets a scan
                        // too: the answer decides if the group gives another toss
                        return RoughServeMap.outside(servers[gr.file], t + f.startS, near, RoughServePlace.feetBefore(ps, near, t, h)) {
                            val clips = on(null)
                            scanAt(t)?.let { on(it) }?.also { if (it != clips) scanChanged.add(k to t) } ?: clips
                        }
                    }
                    // the toss, the end and the side of the app: on the pictures of the close look [Quick.close]
                    fun first(ps: List<RoughServeDense.Pic>): Toss? {
                        val out = firstServe(ps, ::rule, singles) { near, t -> outside(ps, near, t) } ?: return null
                        return out.copy(t = out.t + f.startS, groupStart = gr.start, groupEnd = gr.end)
                    }
                    tosses[k] = first(picsOf(quick.close))?.let { RoughDeepStore.Toss(it.t, it.near, it.side, it.outside, it.armsOnly) }
                    if (lab) {
                        fun all(ps: List<RoughServeDense.Pic>): List<Toss> =
                            RoughServeDense.serves(ps, tossRule(::rule)).map { (tt, sv) -> Toss(tt.t + f.startS, tt.near, sv.side, gr.start, gr.end, outside(ps, tt.near, tt.t)) }
                        val names = if (quick.variants) listOf(Quick.CLOSE_4, Quick.CLOSE_10, Quick.CLOSE_4Q).flatMap { c -> listOf(c to false, c to true) }
                        else listOf(quick.close to quick.allTosses)
                        groupTosses[k] = names.associate { (c, a) -> Quick.name(c, a) to picsOf(c).let { if (a) all(it) else listOfNotNull(first(it)) } }
                        dense4 += pics4.size
                        dense10 += if (ten) r.pics.size else 0
                    }
                    val pics = r.pics.count { it.near != null || it.far != null }
                    store?.saveDense(k, RoughDeepStore.Dense(tosses[k], pics, r.calls))
                    pictures += pics
                    calls += r.calls
                }
                val denseS = (System.nanoTime() - denseStart) / 1e9
                if (scanned.isNotEmpty()) logger.info { String.format(Locale.ROOT, "Deep search: %d court scans, %d trusted, %d clear, %d answers changed, %.1f s",
                    scanned.size, scanned.values.count { it.isNotEmpty() }, scanned.values.count { v -> v.any { it.clear } }, scanChanged.size, scanNanos / 1e9) }
                // 5. and 6. the filters and the fault rules
                val reads = input.rows.indices.map { input.serve?.serves?.getOrNull(it) }
                val rowReads = input.rows.mapIndexed { i, r -> RowRead(r.start, RoughRows.wholeEnd(r), reads[i]) }.sortedBy { it.start }
                fun tossesOf(name: String) = read.flatMap { (k, _) -> groupTosses[k]?.get(name).orEmpty() }
                val readTosses = read.mapNotNull { (k, gr) -> tosses[k]?.let { Toss(it.t, it.near, it.side, gr.start, gr.end, it.outside, it.armsOnly) } }
                val doubtful = RoughServePlace.doubtful(readTosses.map { it.outside })
                if (doubtful) logger.warn { "Deep search: ${readTosses.count { it.outside }} of ${readTosses.size} tosses are outside the serve place, so the place rule is not used" }
                val (finds, gone) = if (!lab) decide(if (doubtful) readTosses.map { it.copy(outside = false) } else readTosses, rowReads, input.r1)
                else decide(tossesOf(Quick.name(quick.close, quick.allTosses)), rowReads, input.r1)
                val variants = if (!quick.variants) emptyMap() else listOf(Quick.CLOSE_4, Quick.CLOSE_10, Quick.CLOSE_4Q)
                    .flatMap { c -> listOf(Quick.name(c, false), Quick.name(c, true)) }.associateWith { decide(tossesOf(it), rowReads, input.r1).first }
                progress(1.0)
                Output(finds, dropped + gone, gaps.size, gapSeconds, groups.size, pictures, calls, (System.nanoTime() - wall) / 1e9, triggerS, denseS,
                    variants, dense4, dense10, lost)
                    .also { logger.info { summary(it) } }
            }
        } finally {
            // the models are closed (use); a decode that the reader runs ends by itself (one part) or by the stop of
            // the run (RoughMedia.stopAll); run() returns only after it, so no ffmpeg of this run stays
            reader.shutdownNow()
            try {
                reader.awaitTermination(READER_WAIT_S, TimeUnit.SECONDS)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    /** A trigger group: the file and the first and the last trigger (timeline s). */
    internal class Group(val file: Int, val start: Double, var end: Double)

    /** The two model steps of the [Tracker] (a lab or test reader can replace the models). */
    internal interface PoseReader {
        /** The near and the far player of a picture ([RoughPose.players]; [farDistance]: the rule of the far player). */
        fun players(img: ByteArray, w: Int, h: Int, farDistance: ((Double, Double) -> Double)?): Pair<RoughPose.Person?, RoughPose.Person?>

        /** The pose on [box] ([RoughPose.poseBox]). */
        fun poseBox(img: ByteArray, w: Int, h: Int, box: FloatArray, next: RoughPose.Next?): RoughPose.Person
    }

    /** The models. */
    private class ModelReader(private val pose: RoughPose) : PoseReader {
        override fun players(img: ByteArray, w: Int, h: Int, farDistance: ((Double, Double) -> Double)?) = pose.players(img, w, h, farDistance)
        override fun poseBox(img: ByteArray, w: Int, h: Int, box: FloatArray, next: RoughPose.Next?) = pose.poseBox(img, w, h, box, next)
    }

    /**
     * The trigger-pass people of one gap (box tracking): the detector at the gap start, then each [TRACK_S] s, or
     * [RETRY_S] s after a player was missing or lost; between, the detector box moved by the keypoint center change.
     * Since quick-look fix 1 (S5, 2026-12-26): when the crop pose of a player that the last picture had falls under
     * [LOST], the detector runs again on the same picture, and the poses of that picture come from the new boxes
     * (Yana's match, point 28: the near player walked out of the box 2 s before the toss, and the box stayed on an
     * empty place for 3 s). Still missing after it: the next detector after [RETRY_S], as before.
     * [farDistance]: the rule of the far player of each detector call, also of the call at once after a lost player
     * ([RoughServe.nearFar]); null: the rule of the middle.
     */
    internal class Tracker(
        private val pose: PoseReader,
        private val w: Int,
        private val h: Int,
        private val farDistance: ((Double, Double) -> Double)? = null,
    ) {
        constructor(pose: RoughPose, w: Int, h: Int, farDistance: ((Double, Double) -> Double)? = null) : this(ModelReader(pose), w, h, farDistance)

        private var lastDet = Double.NEGATIVE_INFINITY
        private val ref = arrayOfNulls<RoughPose.Person>(2)
        private val refC = arrayOfNulls<FloatArray>(2)
        private val lastC = arrayOfNulls<FloatArray>(2)
        /** The player of each slot had a crop pose of [LOST] or more in the last picture. */
        private val had = BooleanArray(2)
        private var retry = false
        var calls = 0
            private set
        /** The detector calls at once after a lost player (fix 1), also counted in [calls]. */
        var lostCalls = 0
            private set

        private fun detect(t: Double, img: ByteArray) {
            val (n, f) = pose.players(img, w, h, farDistance)
            calls++
            ref[0] = n
            ref[1] = f
            for (s in 0..1) { refC[s] = null; lastC[s] = null }
            lastDet = t
        }

        private fun read(img: ByteArray): List<RoughPose.Person?> {
            val boxes = (0..1).map { s ->
                val r = ref[s] ?: return@map null
                val rc = refC[s]
                val lc = lastC[s]
                val dx = if (rc != null && lc != null) lc[0] - rc[0] else 0f
                val dy = if (rc != null && lc != null) lc[1] - rc[1] else 0f
                grown(r.x1 + dx, r.y1 + dy, r.x2 + dx, r.y2 + dy, w, h)
            }
            // the far box is known before the near pose: its input can be made during the near run (speed-up 1)
            return boxes.mapIndexed { s, b -> b?.let { pose.poseBox(img, w, h, it, if (s == 0) boxes[1]?.let { f -> RoughPose.Next(img, f) } else null) } }
        }

        fun picture(t: Double, img: ByteArray): Pair<RoughPose.Person?, RoughPose.Person?> {
            var detected = false
            if (t - lastDet >= TRACK_S - 1e-6 || (retry && t - lastDet >= RETRY_S - 1e-6)) {
                detect(t, img)
                detected = true
            }
            var out = read(img)
            if (!detected && (0..1).any { s -> had[s] && out[s].let { it == null || it.score < LOST } }) {
                detect(t, img)
                lostCalls++
                out = read(img)
            }
            retry = ref.any { it == null }
            for (s in 0..1) {
                val p = out[s]
                had[s] = p != null && p.score >= LOST
                if (p == null) continue
                if (p.score < LOST) { retry = true; continue }
                val cc = kpCenter(p) ?: continue
                if (refC[s] == null) refC[s] = cc
                lastC[s] = cc
            }
            return out[0] to out[1]
        }
    }

    /**
     * The pictures of the dense read of a group from [a] to [b] (seconds of the file): [ten] = the lab 10/s grid
     * pictures, [sub] = the indexes in [ten] of the read pictures, [anchors] = the indexes of the detector pictures (one
     * each whole second), [read] = the indexes to decode first (the read pictures and the anchors around them).
     */
    internal class DensePlan(val ten: DoubleArray, val sub: List<Int>, val anchors: List<Int>, val read: List<Int>)

    /** The pictures of a dense read and the detector calls. */
    private class DenseRead(val pics: List<RoughServeDense.Pic>, val calls: Int)

    /**
     * The dense read: the detector ([RoughServe.nearFar]) on the anchors that the boxes need (from the read pictures out,
     * until the player is found), the pose on the 2 player boxes of each read picture. [img] has the decoded pictures
     * (index in [DensePlan.ten]); [more] decodes a picture that is not in it. [farDistance]: the rule of the far
     * player ([RoughServe.nearFar]); null: the rule of the middle.
     */
    private fun denseRead(pose: RoughPose, plan: DensePlan, img: HashMap<Int, ByteArray?>, w: Int, h: Int, cancel: () -> Boolean,
                          farDistance: ((Double, Double) -> Double)?, more: (Int) -> ByteArray?): DenseRead {
        var calls = 0
        val det = HashMap<Int, Pair<RoughPose.Person?, RoughPose.Person?>?>()
        fun players(a: Int): Pair<RoughPose.Person?, RoughPose.Person?>? = det.getOrPut(a) {
            val pic = if (img.containsKey(a)) img[a] else more(a).also { img[a] = it }
            pic?.let { calls++; pose.players(it, w, h, farDistance) }
        }
        fun player(a: Int, near: Boolean): RoughPose.Person? = players(a)?.let { if (near) it.first else it.second }
        // true when boxAt(i, near) needs no new detector run (the anchors that it reads are done)
        fun ready(i: Int, near: Boolean): Boolean {
            fun walk(order: List<Int>): Boolean {
                for (a in order) {
                    if (a !in det) return false
                    val p = det[a] ?: continue
                    if ((if (near) p.first else p.second) != null) return true
                }
                return true
            }
            return walk(plan.anchors.filter { it <= i }.asReversed()) && walk(plan.anchors.filter { it >= i })
        }
        fun boxAt(i: Int, near: Boolean): FloatArray? {
            val lo = plan.anchors.filter { it <= i }.asReversed().firstOrNull { player(it, near) != null }
            val hi = plan.anchors.filter { it >= i }.firstOrNull { player(it, near) != null }
            val a = lo ?: hi ?: return null
            val b = hi ?: lo!!
            val pl = player(a, near)!!
            val ph = player(b, near)!!
            val t = plan.ten
            val f = if (a == b) 0.0 else (t[i] - t[a]) / (t[b] - t[a])
            fun mix(x: Float, y: Float) = (x + (y - x) * f).toFloat()
            return grown(mix(pl.x1, ph.x1), mix(pl.y1, ph.y1), mix(pl.x2, ph.x2), mix(pl.y2, ph.y2), w, h)
        }
        // speed-up 1: a box whose anchors are done is known early; its input is made during the run before it. The order of
        // the detector and pose runs stays the same.
        val nearBox = HashMap<Int, FloatArray?>()
        fun near(i: Int): FloatArray? = nearBox.getOrPut(i) { boxAt(i, true) }
        val pics = plan.sub.mapIndexed { q, i ->
            if (cancel()) throw InterruptedException("stopped")
            val pic = img[i]
            if (pic == null) RoughServeDense.Pic(plan.ten[i], null, null)
            else {
                // the near box of the next read picture, when it needs no detector run
                fun after(): RoughPose.Next? {
                    val j = plan.sub.getOrNull(q + 1) ?: return null
                    val next = img[j] ?: return null
                    return if (ready(j, true)) near(j)?.let { RoughPose.Next(next, it) } else null
                }
                val nb = near(i)
                val early = ready(i, false)
                val farEarly = if (early) boxAt(i, false) else null
                val np = nb?.let { pose.poseBox(pic, w, h, it, farEarly?.let { f -> RoughPose.Next(pic, f) } ?: if (early) after() else null) }
                val fb = if (early) farEarly else boxAt(i, false)
                val fp = fb?.let { pose.poseBox(pic, w, h, it, after()) }
                RoughServeDense.Pic(plan.ten[i], np, fp)
            }
        }
        return DenseRead(pics, calls)
    }

    /** A toss of a group (timeline s) and its group. [outside]: the player surely does not stand where a server can stand ([RoughServePlace]). [armsOnly]: a two-arm event
     * with no toss of one arm near it ([firstServe]); in the fault rules it does not drop a toss of one arm ([decide]). */
    internal data class Toss(val t: Double, val near: Boolean, val side: String?, val groupStart: Double, val groupEnd: Double, val outside: Boolean = false, val armsOnly: Boolean = false)

    /** A row (timeline s; [end] = the whole-second end) and its serve read (null: none). */
    internal data class RowRead(val start: Double, val end: Double, val read: RoughServe.Serve?)

    companion object {
        private val logger = KotlinLogging.logger {}

        /** One line of the times and the counts of a run (the app log; the runner writes the same values to run.log). */
        fun summary(o: Output): String = String.format(Locale.ROOT,
            "Deep search: %d gaps (%.0f s), keyframe pass %.1f s, dense read %.1f s, all %.1f s, %d groups, %d pictures, " +
                "%d detector calls (%d after a lost player), %d finds (%d sure), %d dropped",
            o.gaps, o.gapSeconds, o.triggerSeconds, o.denseSeconds, o.seconds, o.groups, o.pictures, o.detectorCalls, o.lostCalls,
            o.finds.size, o.finds.count { it.sure }, o.dropped.size)

        const val STAGE = "deepSearch"
        const val MIN_GAP_S = 4.0
        const val TRACK_S = 6.0
        const val RETRY_S = 3.0
        const val LOST = 0.3f
        const val TRIGGER = 0.3
        const val FAR_MIN_PX = 60f
        const val MERGE_S = 4.0
        const val DENSE_RATE = 4.0
        const val DENSE_FROM_S = -1.0
        const val DENSE_TO_S = 2.0
        const val EDGE_AFTER_END_S = 3.0
        const val EDGE_BEFORE_START_S = 5.0
        const val FAULT_FROM_S = 5.0
        const val FAULT_TO_S = 30.0
        const val SECOND_TO_S = 12.0

        /**
         * The near-row rule ([decide]): the end of its window before a row start (s). The first serve (a fault) of a point
         * comes 5-12 s before the row of the second serve. A next point less than 15 s after a point start always had the
         * same server end and the other side (the truth points of 10 matches), so "other end" is never the next point.
         * Chosen and checked on the same matches (S5 q2_rules.py, 2026-12-22: the app runs m1016 and m1220, the lab
         * tosses of m1001, m1015, m1016, m1021 and m1030): the finds 48 to 34, not a point 23 to 12, 18 of 18 known
         * finds kept. A rule with no exception lost m1001 #25, m1015 #3, m1016 #46, m1220 #12 and #100. Mostly doubles:
         * the singles matches did not change. A 15 s window was not taken (2 more finds on m1016, more risk).
         */
        const val NEAR_ROW_S = 12.0

        /** The lab grid of the dense read: 10 pictures each second from the first trigger - 3 s to the last + 4 s. */
        internal const val TEN_RATE = 10.0
        internal const val TEN_FROM_S = -3.0
        internal const val TEN_TO_S = 4.0

        /** The box of a player for the crop pose is this much larger (as [RoughServeDense.GROW]). */
        internal const val GROW = RoughServeDense.GROW

        /** A keypoint counts for the center with this score or more. */
        private const val KP_CONF = 0.3f

        /** The longest wait (s) for the reader thread at the end of a run (one decode of [CHUNK] pictures). */
        private const val READER_WAIT_S = 60L

        /** The keyframes of one decode. */
        internal const val CHUNK = 30

        /** The progress share of the trigger pass (the lab: about 0.8 of the time). */
        private const val TRIGGER_SHARE = 0.8

        /**
         * The pictures each second of the trigger pass of the app (the user, 2026-12-26). The small part of Yana's match
         * (3 gaps, 84 s): 4/s found the far serve of point 104 that 1/s did not (its far wrist 0.22 at the keyframes,
         * 1.05 between them); the time of that part went from 23 s to 42 s.
         */
        const val QUICK_RATE = 4

        /** The place rule scans the court on the decoded picture nearest to the toss, at most this far (s) from it. */
        const val SCAN_NEAR_S = 0.3

        /** A toss of one arm this near (s) to a two-arm event, at the same end, confirms it ([Toss.armsOnly]). */
        const val ARMS_TOSS_S = 1.5

        /** The version of the method: a change of the method must change this text (the saved parts). */
        const val METHOD = "deep-v7:key+q4-track6-retry3-lostnow-trig0.3-far60-merge4_ten-3+4-4ps-1+2_close4q_edge3-5_fault5-30-12_r1read_nearrow5-12_farmap-gap_place1.5-3-1_map2x5_armsfirst0.3-0.5-1-2.5-1.5_scan0.3"

        /** The value of a decode, with the cause of an [ExecutionException]. */
        private fun get(f: Future<List<ByteArray?>>): List<ByteArray?> = try { f.get() } catch (e: ExecutionException) { throw e.cause ?: e }

        internal fun grown(x1: Float, y1: Float, x2: Float, y2: Float, w: Int, h: Int): FloatArray {
            val gx = (x2 - x1) * GROW.toFloat() / 2
            val gy = (y2 - y1) * GROW.toFloat() / 2
            return floatArrayOf(maxOf(0f, x1 - gx), maxOf(0f, y1 - gy), minOf(w - 1f, x2 + gx), minOf(h - 1f, y2 + gy))
        }

        /** The mean (x, y) of the keypoints with a score of [KP_CONF] or more; null with fewer than 4. */
        internal fun kpCenter(p: RoughPose.Person): FloatArray? {
            var sx = 0f
            var sy = 0f
            var n = 0
            for (k in 0 until p.kp.size / 3) if (p.kp[3 * k + 2] >= KP_CONF) { sx += p.kp[3 * k]; sy += p.kp[3 * k + 1]; n++ }
            return if (n < 4) null else floatArrayOf(sx / n, sy / n)
        }

        /** A trigger: the near wrist, or the wrist of a far player of [FAR_MIN_PX] or more, is [TRIGGER] or more. */
        internal fun isTrigger(near: RoughPose.Person?, far: RoughPose.Person?): Boolean {
            val n = near?.let { RoughServe.wristUp(it) } ?: Double.NaN
            val f = far?.takeIf { it.height >= FAR_MIN_PX }?.let { RoughServe.wristUp(it) } ?: Double.NaN
            return (!n.isNaN() && n >= TRIGGER) || (!f.isNaN() && f >= TRIGGER)
        }

        /** Two pictures less than this apart (s) are the same picture ([Quick.CLOSE_4Q]). */
        internal const val SAME_PICTURE_S = 0.02

        /**
         * The serve of a group with the pictures [ps], with the side of [rule]. The first of these with a player who is not
         * [outside] the serve place:
         * 1. With [arms] (singles): the two-arm events ([RoughServeDense.twoArms]; the user, 2026-12-27). Two arms are a better sign of a serve than
         *    one raised arm, which can come before the serve in the same group.
         * 2. The first toss of one arm ([RoughServeDense.toss]), then the other tosses of the group.
         * When there is none, the first toss (or event) with [Toss.outside]. The times are those of [ps].
         *
         * On the saved poses of the 170 marked serves, at the pictures of the app, this order sees 159 serves (tosses only:
         * 149); without the match that made the limits, 121 of 126 (119). In other matches an event can also come before the
         * real serve of its group (Igor 1:47:40), and it can be no serve (Stas 98:38): with no toss of one arm at the same
         * end within [ARMS_TOSS_S] it is [Toss.armsOnly], so it cannot drop a toss of one arm in the fault rules.
         */
        internal fun firstServe(ps: List<RoughServeDense.Pic>, rule: (List<RoughServeDense.Pic>, RoughServeDense.Toss) -> RoughServe.Serve, arms: Boolean = true, outside: (Boolean, Double) -> Boolean): Toss? {
            fun serve(t: RoughServeDense.Toss, side: String?, out: Boolean = false, armsOnly: Boolean = false) = Toss(t.t, t.near, side, t.t, t.t, out, armsOnly)
            val events = if (arms) RoughServeDense.twoArms(ps) else emptyList()
            fun alone(e: RoughServeDense.Toss) = RoughServeDense.tosses(ps).none { it.near == e.near && abs(it.t - e.t) <= ARMS_TOSS_S }
            events.firstOrNull { !outside(it.near, it.t) }?.let { return serve(it, rule(ps, it).side, armsOnly = alone(it)) }
            val toss = RoughServeDense.toss(ps)
            if (toss != null) {
                if (!outside(toss.near, toss.t)) return serve(toss, rule(ps, toss).side)
                RoughServeDense.serves(ps, tossRule(rule)).firstOrNull { (t, _) -> !outside(t.near, t.t) }?.let { (t, s) -> return serve(t, s.side) }
            }
            return (toss ?: events.firstOrNull())?.let { serve(it, rule(ps, it).side, out = true, armsOnly = toss == null && alone(it)) }
        }

        /** [rule] at the toss of its pictures ([RoughServeDense.toss]). */
        private fun tossRule(rule: (List<RoughServeDense.Pic>, RoughServeDense.Toss) -> RoughServe.Serve): (List<RoughServeDense.Pic>) -> RoughServe.Serve =
            { ps -> RoughServeDense.toss(ps)?.let { rule(ps, it) } ?: RoughServe.Serve(null, null) }

        /** The trigger groups of [triggers] (timeline s, file): in time order, less than [MERGE_S] apart, in one file. */
        internal fun groupsOf(triggers: List<Pair<Double, Int>>): List<Group> {
            val groups = ArrayList<Group>()
            for ((t, j) in triggers.sortedBy { it.first }) {
                val last = groups.lastOrNull()
                if (last != null && last.file == j && t - last.end < MERGE_S) last.end = t else groups.add(Group(j, t, t))
            }
            return groups
        }

        /**
         * The close look [Quick.CLOSE_4Q] of a group from [a] to [b] (seconds of the file): the pictures [pics4] and the
         * trigger-pass pictures [quick] in [a] + [DENSE_FROM_S]..[b] + [DENSE_TO_S] that are not within
         * [SAME_PICTURE_S] of a picture of [pics4], in time order.
         */
        internal fun closeQ(pics4: List<RoughServeDense.Pic>, quick: List<RoughServeDense.Pic>, a: Double, b: Double): List<RoughServeDense.Pic> {
            val lo = a + DENSE_FROM_S - 1e-6
            val hi = b + DENSE_TO_S + 1e-6
            val q = quick.filter { x -> x.t in lo..hi && pics4.none { abs(it.t - x.t) < SAME_PICTURE_S } }
            return (pics4 + q).sortedBy { it.t }
        }

        /**
         * The trigger-pass pictures [pics] of a gap from [t0] to [t1] (seconds of the file) that the close look of a group
         * can use ([closeQ]): those from [DENSE_FROM_S] before to [KEEP_AFTER_S] after a trigger of the gap ([triggers],
         * seconds of the file), and those of the first [KEEP_AFTER_S] and the last -[DENSE_FROM_S] seconds of the gap (a
         * group of a trigger of the gap before or after). So a continued run keeps all pictures of each group window,
         * and the saved part stays small.
         */
        internal fun keptQuick(pics: List<RoughServeDense.Pic>, triggers: List<Double>, t0: Double, t1: Double): List<RoughServeDense.Pic> =
            pics.filter { p ->
                p.t <= t0 + KEEP_AFTER_S + 1e-6 || p.t >= t1 + DENSE_FROM_S - 1e-6 ||
                    triggers.any { p.t >= it + DENSE_FROM_S - 1e-6 && p.t <= it + KEEP_AFTER_S + 1e-6 }
            }

        /**
         * A picture up to this after a trigger can be in the window of its group: [DENSE_TO_S] after the last trigger, or
         * up to [MERGE_S] before the next trigger of the group.
         */
        private val KEEP_AFTER_S = maxOf(DENSE_TO_S, MERGE_S)

        /**
         * The added pictures of the quick look at [rate] each second ([Quick.rate]): between each 2 keyframes [key]
         * (sorted), the frame of [frames] (sorted) nearest to each place 1/[rate] .. ([rate]-1)/[rate]; no keyframe and no
         * frame twice.
         */
        internal fun moreTimes(key: List<Double>, frames: List<Double>, rate: Int): DoubleArray {
            if (frames.isEmpty() || rate < 2) return DoubleArray(0)
            fun nearest(x: Double): Double {
                val i = frames.binarySearch(x)
                if (i >= 0) return frames[i]
                val j = -i - 1
                return listOfNotNull(frames.getOrNull(j - 1), frames.getOrNull(j)).minBy { abs(it - x) }
            }
            val out = sortedSetOf<Double>()
            for ((a, b) in key.zipWithNext()) for (q in 1 until rate) {
                val x = nearest(a + (b - a) * q / rate)
                if (x > a && x < b) out.add(x)
            }
            return out.toDoubleArray()
        }

        /**
         * 1. The gaps of [input]: the stretches of the match range with no row (found and removed rows to their whole-second
         * end), [MIN_GAP_S] or longer (labtrig.py), cut at the file ends. The R1 rows ([Input.r1]) are not cut out: they
         * are possible points with no serve, and a toss there joins its R1 row ([decide]).
         */
        internal fun gaps(input: Input): List<Gap> {
            val files = input.files
            if (files.isEmpty()) return emptyList()
            val a0 = input.range?.start ?: files.first().startS
            val b0 = input.range?.endInclusive ?: (files.last().startS + files.last().seconds)
            val spans = input.rows.map { it.start to RoughRows.wholeEnd(it) }.sortedBy { it.first }
            val out = ArrayList<Pair<Double, Double>>()
            var cur = a0
            for ((s, e) in spans) {
                if (s - cur >= MIN_GAP_S) out.add(cur to minOf(s, b0))
                cur = maxOf(cur, e)
            }
            if (b0 - cur >= MIN_GAP_S) out.add(cur to b0)
            return out.filter { it.second > it.first }.flatMap { (g0, g1) ->
                files.withIndex().mapNotNull { (j, f) ->
                    val x0 = maxOf(g0, f.startS)
                    val x1 = minOf(g1, f.startS + f.seconds)
                    if (x1 > x0) Gap(j, x0 - f.startS, x1 - f.startS) else null
                }
            }
        }

        /**
         * The dense plan of a group from [a] to [b] (seconds of the file) on the frame times [frames]: the lab 10/s grid
         * ([TEN_FROM_S]..[TEN_TO_S], ServeDenseLabMain), its pictures nearest to each step of 1 / [DENSE_RATE] in
         * [a] + [DENSE_FROM_S]..[b] + [DENSE_TO_S] (dense.py subset), the anchors (the grid picture nearest each whole
         * second), and the pictures to decode first (the read pictures and the anchors from the one before the first read
         * picture to the one after the last).
         */
        internal fun densePlan(frames: DoubleArray, a: Double, b: Double, rate: Double = DENSE_RATE): DensePlan {
            val w0 = a + TEN_FROM_S
            val w1 = b + TEN_TO_S
            val inWin = frames.filter { it >= w0 && it <= w1 }
            val ten = if (inWin.isEmpty()) DoubleArray(0)
            else generateSequence(w0) { it + 1.0 / TEN_RATE }.takeWhile { it <= w1 + 1e-9 }
                .map { t -> inWin.minBy { abs(it - t) } }.distinct().toList().toDoubleArray()
            val lo = a + DENSE_FROM_S
            val hi = b + DENSE_TO_S
            val inw = ten.indices.filter { ten[it] >= lo - 1e-6 && ten[it] <= hi + 1e-6 }
            val sub = if (inw.isEmpty()) emptyList() else {
                // numpy arange(lo, hi + 1e-9, step): ceil((stop - start) / step) values start + k * step
                val n = ceil((hi + 1e-9 - lo) * rate).toInt()
                (0 until n).map { k ->
                    val x = lo + k / rate
                    inw.minBy { abs(ten[it] - x) }
                }.distinct().sorted()
            }
            val anchors = ten.indices.groupBy { Math.round(ten[it]) }.values.map { g -> g.minBy { abs(ten[it] - Math.round(ten[it])) } }.sorted()
            val read = if (sub.isEmpty()) emptyList() else {
                val first = anchors.lastOrNull { it <= sub.first() } ?: anchors.first()
                val last = anchors.firstOrNull { it >= sub.last() } ?: anchors.last()
                (sub + anchors.filter { it in first..last }).distinct().sorted()
            }
            return DensePlan(ten, sub, anchors, read)
        }

        /**
         * 5. and 6.: the finds of [tosses] (in time order of the groups) with the rows [rows] (time order) and the R1 rows
         * [r1]: the edge filters and the place rule, then the fault rules (bwd.py), then the near-row rule. A toss with
         * no side stays (not sure) unless the near-row rule takes it; it takes no part in the fault rules of the other tosses. A toss that
         * a fault rule drops still counts in the fault rules of the other tosses; a toss that the place rule drops is no
         * serve and does not count there. A two-arm event with no toss of one arm ([Toss.armsOnly]) can be a false one: it
         * does not drop a toss of one arm.
         */
        internal fun decide(tosses: List<Toss>, rows: List<RowRead>, r1: List<ClosedFloatingPointRange<Double>>): Pair<List<Find>, List<Dropped>> {
            val dropped = ArrayList<Dropped>()
            val kept = tosses.filter { x ->
                val inside = rows.any { x.t >= it.start && x.t <= it.end }
                val next = rows.firstOrNull { it.start >= x.t }
                val edge = inside || (next != null && next.start - x.t < EDGE_BEFORE_START_S)
                if (edge) dropped.add(Dropped(x.t, x.near, x.side, Drop.EDGE))
                else if (x.outside) dropped.add(Dropped(x.t, x.near, x.side, Drop.PLACE))
                !edge && !x.outside
            }
            val sure = kept.filter { it.side != null }
            fun same(near: Boolean?, side: String?, x: Toss) = near == x.near && side != null && side == x.side
            val finds = ArrayList<Find>()
            for (x in kept) {
                val others = sure.filter { it !== x && (!it.armsOnly || x.armsOnly) }
                val why = if (x.side == null) null else {
                    val next = rows.firstOrNull { it.start >= x.t }
                    val rowB = next?.start ?: Double.MAX_VALUE
                    val prev = rows.lastOrNull { it.start < x.t - 1 }
                    when {
                        next?.read != null && next.read.sure && next.start - x.t in FAULT_FROM_S..FAULT_TO_S && same(next.read.near, next.read.side, x) -> Drop.FAULT
                        others.any { g -> same(g.near, g.side, x) && g.t - x.t > maxOf(FAULT_FROM_S, SECOND_TO_S) && g.t - x.t <= FAULT_TO_S && g.t < rowB } -> Drop.FAULT
                        prev?.read != null && prev.read.sure && x.t - prev.start in FAULT_FROM_S..SECOND_TO_S && same(prev.read.near, prev.read.side, x) -> Drop.SECOND_SERVE
                        others.any { g -> same(g.near, g.side, x) && x.t - g.t in FAULT_FROM_S..SECOND_TO_S } -> Drop.SECOND_SERVE
                        else -> null
                    }
                } ?: nearRow(x, rows)
                if (why != null) { dropped.add(Dropped(x.t, x.near, x.side, why)); continue }
                val r = r1.indices.firstOrNull { i -> x.t <= r1[i].endInclusive && r1[i].start - x.t < EDGE_BEFORE_START_S }
                finds.add(Find(x.t, x.near, x.side, x.side != null, r, x.groupStart, x.groupEnd))
            }
            return finds.sortedBy { it.toss } to dropped.sortedBy { it.toss }
        }

        /** The picture for the court scan of a toss at [t]: the key of [times] (s) nearest to it, at most [SCAN_NEAR_S] away; else null. */
        internal fun scanPicture(times: Map<Int, Double>, t: Double): Int? =
            times.minByOrNull { abs(it.value - t) }?.takeIf { abs(it.value - t) <= SCAN_NEAR_S }?.key

        /**
         * 7. The near-row rule: [Drop.NEAR_ROW] when the toss [x] is [EDGE_BEFORE_START_S]..[NEAR_ROW_S] s before the next
         * row start of [rows], and it has no side, or the read of that row is sure and shows the other server end.
         */
        private fun nearRow(x: Toss, rows: List<RowRead>): Drop? {
            val next = rows.firstOrNull { it.start >= x.t } ?: return null
            if (next.start - x.t !in EDGE_BEFORE_START_S..NEAR_ROW_S) return null
            val otherEnd = next.read != null && next.read.sure && next.read.near != x.near
            return if (x.side == null || otherEnd) Drop.NEAR_ROW else null
        }

        /**
         * For each file, the trusted courts of its rows ([RoughServeStage.Output.courts]) with the row start, in time order.
         * Each row has its own fit, so 2 rows never have equal courts: do not look for the most common one.
         */
        internal fun courtsOf(input: Input): List<List<RoughServePlace.CourtAt>> {
            val courts = input.serve?.courts ?: emptyList()
            return input.files.map { f ->
                input.rows.withIndex().filter { (_, r) -> (input.files.lastOrNull { it.startS <= r.start + 1e-6 } ?: input.files.first()) === f }
                    .mapNotNull { (i, r) -> courts.getOrNull(i)?.let { RoughServePlace.CourtAt(r.start, it) } }
                    .sortedBy { it.t }
            }
        }

        /**
         * For each file, the servers of its sure rows ([RoughServeStage.Output.servers]): a file has its own camera position.
         * Doubles: none, so the far player is that of the rule of the middle and no toss is outside.
         */
        internal fun serversOf(input: Input): List<List<RoughServeMap.Server>> {
            val servers = if (input.doubles) emptyList() else input.serve?.servers.orEmpty().filterNotNull()
            return input.files.map { f -> servers.filter { s -> (input.files.lastOrNull { it.startS <= s.t + 1e-6 } ?: input.files.first()) === f } }
        }

        /** The key of the saved parts: the run [key], the method, and the input that the parts depend on. */
        internal fun storeKey(key: String, input: Input, gaps: List<Gap>): String {
            val s = StringBuilder(key).append('|').append(METHOD).append('|').append(input.doubles)
            for (f in input.files) s.append("|f ").append(f.video.absolutePath).append(' ').append(f.startS).append(' ').append(f.seconds)
            for (g in gaps) s.append("|g ").append(g.file).append(' ').append(String.format(Locale.ROOT, "%.3f %.3f", g.t0, g.t1))
            for ((i, r) in input.rows.withIndex()) {
                val read = input.serve?.serves?.getOrNull(i)
                s.append("|r ").append(String.format(Locale.ROOT, "%.3f %.3f", r.start, r.end)).append(' ').append(read?.near).append(' ').append(read?.side)
            }
            input.serve?.courts?.forEach { c -> s.append("|c ").append(c?.joinToString(",") { String.format(Locale.ROOT, "%.2f", it) }) }
            serversOf(input).forEach { l -> l.forEach { m -> s.append("|m ").append(String.format(Locale.ROOT, "%.1f %b %.1f %.1f %.1f %.1f", m.t, m.near, m.x, m.y, m.bottom, m.height)) } }
            val hash = MessageDigest.getInstance("SHA-256").digest(s.toString().toByteArray()).joinToString("") { String.format(Locale.ROOT, "%02x", it) }
            return "$METHOD|$hash"
        }
    }
}
