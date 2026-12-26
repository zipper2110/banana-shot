package org.litvin.autodetect.rough

import io.github.oshai.kotlinlogging.KotlinLogging
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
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
 * 2. Trigger pass: the keyframes of each gap (one each second). The full detector ([RoughServe.nearFar]) at the gap
 *    start, then each [TRACK_S], or [RETRY_S] after a player is missing or lost (crop pose score under [LOST]); between,
 *    the box of each player is the box of the last detector picture, moved by the change of the keypoint center of its
 *    last crop pose. The pose on the 2 player boxes ([GROW] larger). A trigger: the near wrist, or the wrist of a far
 *    player of [FAR_MIN_PX] or more, is [TRIGGER] or more ([RoughServe.wristUp]). Triggers less than [MERGE_S] apart
 *    are one group.
 * 3. A group that starts within [EDGE_AFTER_END_S] after the end of a found or removed row is not read (it belongs to
 *    the row).
 * 4. Dense read of each group: the pictures of the lab 10/s grid ([TEN_FROM_S]..[TEN_TO_S] around the group) nearest to
 *    each step of 1 / [DENSE_RATE] from the first trigger + [DENSE_FROM_S] to the last trigger + [DENSE_TO_S]; the
 *    detector on the grid picture nearest each whole second, the pose on the 2 player boxes, linear between these
 *    pictures (as [RoughServeDense.boxAt]). The toss by [RoughServeDense.toss]; the side: singles the diagonal rule
 *    ([RoughServeDense.singles]), doubles the court rule ([RoughServeDense.doubles] with the most common trusted row
 *    court of the file).
 * 5. Filters: no toss less than [EDGE_BEFORE_START_S] before the start of a found or removed row, and no toss inside
 *    such a row.
 * 6. Fault rules (bwd.py, the backward variant 5-12 s, row start): forward, the next row read of the same end and
 *    side [FAULT_FROM_S]..[FAULT_TO_S] s later, or a later toss of the same end and side more than [SECOND_TO_S] and up
 *    to [FAULT_TO_S] s later before the next row; backward, the read of the row before (its start) or an earlier toss
 *    of the same end and side [FAULT_FROM_S]..[SECOND_TO_S] s before.
 * 7. Near-row rule (B-83, 2026-12-22): a toss [EDGE_BEFORE_START_S]..[NEAR_ROW_S] s before a row start is the first serve
 *    of that row when the toss has no side, or when the row read is sure and shows the other end ([Drop.NEAR_ROW]).
 * Time: while the models work on a part, a reader thread decodes the pictures of the next part (the same pictures).
 * Lab only (S5, 2026-12-26): the stepped quick look ([Steps]); the default is step 1 only, the method above.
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
     * Why a toss is not a find: the fault rule forward, the second-serve rule backward, an edge filter, or the near-row
     * rule (the first serve of the next row).
     */
    enum class Drop { FAULT, SECOND_SERVE, EDGE, NEAR_ROW }

    /**
     * A toss that is not a find, with the reason (for the log). A group that is not read ([Drop.EDGE] before the dense
     * read) has [toss] = its first trigger and [near] = null.
     */
    data class Dropped(val toss: Double, val near: Boolean?, val side: String?, val why: Drop)

    /**
     * The result: [finds] in time order; [dropped]; the counts of the run: [gaps] and [gapSeconds] (the read gaps),
     * [groups] (trigger groups), [pictures] (with a person), [detectorCalls]; [seconds] = wall time of the run, of it
     * [triggerSeconds] in the trigger pass and [denseSeconds] in the dense read (of this run, not of saved parts).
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
        /** The lab of the stepped quick look ([Steps]); empty with the default steps. [variants]: the finds of each variant that the run can give. */
        val variants: Map<String, List<Find>> = emptyMap(),
        /** The counts of each step in each gap that it read. */
        val stepGaps: List<StepGap> = emptyList(),
        /** All trigger groups of all steps. */
        val looks: List<GroupLook> = emptyList(),
        /** For each gap: true when it is open ([open]). */
        val open: List<Boolean> = emptyList(),
    )

    /**
     * The stepped quick look (the user's idea, 2026-12-26; lab only, the default is the method of today). [rates]: the
     * steps; 1 = the keyframes (step 1, as today); a later rate r reads, between each 2 pictures of step 1, the frames
     * nearest to the places 1/r .. (r-1)/r that no earlier step read. Each step has its own [Tracker] on its own pictures.
     * A group of a later step is read only when its triggers are not all in the dense window of a group read before.
     * [stop]: a gap gets the next step only when the dense read of the steps before gave no toss in it. [openOnly]: the
     * steps after step 1 only in the open gaps ([open]). The run without stop and with all gaps also gives the finds
     * of the other variants ([Output.variants]). The steps after step 1 are not saved for "Continue the run".
     */
    class Steps(val rates: List<Int> = listOf(1), val stop: Boolean = true, val openOnly: Boolean = false) {
        init {
            require(rates.isNotEmpty() && rates[0] == 1 && rates.zipWithNext().all { (a, b) -> b > a }) { "steps: $rates" }
        }

        companion object {
            /** "1-2-4" and the 2 switches. */
            fun parse(s: String, stop: Boolean, openOnly: Boolean) = Steps(s.split('-').map { it.trim().toInt() }, stop, openOnly)
        }
    }

    /**
     * The counts of the step of [rate] in the gap [gap]: [pictures] decoded, [withPerson] of them with a person,
     * [calls] of the detector, [decodeSeconds] (the reader thread), [modelSeconds] (the models of the trigger pass).
     */
    class StepGap(val rate: Int, val gap: Int, val pictures: Int, val withPerson: Int, val calls: Int, val decodeSeconds: Double,
                  val modelSeconds: Double)

    /**
     * A trigger group of the step of [rate]: [gap] (index), [file], [start] and [end] (the first and the last trigger,
     * timeline s). [skip]: null when the dense read read it, "edge" (just after a row end), "done" (in the dense window of
     * a group read before). [toss]: the toss as the finds use it (null: none); [all]: all tosses of its dense read
     * (timeline s; null when read from a saved part); [calls] and [seconds] of its dense read.
     */
    class GroupLook(val rate: Int, val gap: Int, val file: Int, val start: Double, val end: Double, val skip: String?, val toss: Toss?,
                    val all: List<RoughServeDense.Toss>?, val calls: Int, val seconds: Double)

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
        steps: Steps = Steps(),
    ): Output {
        val wall = System.nanoTime()
        val files = input.files
        val store = resume?.let { RoughDeepStore(it, storeKey(key, input, gaps)) }
        val media = RoughMedia(ffmpeg, ffprobe)
        val starts = HashMap<Int, Double>()
        fun startOf(j: Int) = starts.getOrPut(j) { media.startTime(files[j].video) }
        val gapSeconds = gaps.sumOf { it.t1 - it.t0 }
        var pictures = 0
        var calls = 0
        val reader = Executors.newSingleThreadExecutor { r -> Thread(r, "deep-search-pictures").apply { isDaemon = true } }
        try {
            return RoughPose(File(modelDir, RoughPose.DETECTOR_FILE), File(modelDir, RoughPose.POSE_FILE), threads, cancel = cancel).use { pose ->
                // 2. the trigger pass, gap by gap, in parts of [CHUNK] keyframes; the reader decodes the next part
                val triggers = arrayOfNulls<DoubleArray>(gaps.size)
                for ((k, g) in gaps.withIndex()) store?.triggers(k)?.let { triggers[k] = it.times; pictures += it.pictures; calls += it.detectorCalls }
                class Part(val k: Int, val times: DoubleArray, val first: Boolean, val last: Boolean)
                val parts = gaps.indices.filter { triggers[it] == null }.flatMap { k ->
                    val g = gaps[k]
                    val p = files[g.file].probe
                    val times = p.pictureTimes.filter { it >= g.t0 && it <= g.t1 }
                    if (times.isEmpty()) {
                        triggers[k] = DoubleArray(0)
                        emptyList()
                    } else {
                        val c = times.chunked(CHUNK)
                        c.mapIndexed { i, ts -> Part(k, ts.toDoubleArray(), i == 0, i == c.size - 1) }
                    }
                }
                val decodeNs = LongArray(gaps.size)
                val modelNs = LongArray(gaps.size)
                val stepGaps = ArrayList<StepGap>()
                fun readPart(p: Part): Future<List<ByteArray?>> {
                    val f = files[gaps[p.k].file]
                    val start = startOf(gaps[p.k].file)
                    return reader.submit<List<ByteArray?>> {
                        val t0 = System.nanoTime()
                        media.framesAt(f.video, f.probe, p.times, !f.probe.fps1, start).also { decodeNs[p.k] += System.nanoTime() - t0 }
                    }
                }
                var done = gapSeconds - parts.map { it.k }.distinct().sumOf { gaps[it].t1 - gaps[it].t0 }
                var next = parts.firstOrNull()?.let { readPart(it) }
                var tracker: Tracker? = null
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
                    if (p.first) { tracker = Tracker(pose, w, h); found = ArrayList(); gapPictures = 0; gapCalls = 0 }
                    for ((j, img) in decoded.withIndex()) {
                        if (cancel()) throw InterruptedException("stopped")
                        val t = p.times[j]
                        if (img == null) continue
                        val m0 = System.nanoTime()
                        val (n, fa) = tracker!!.picture(t, img)
                        modelNs[p.k] += System.nanoTime() - m0
                        if (n != null || fa != null) gapPictures++
                        people?.picture("trigger", g.file, t, n, fa)
                        if (isTrigger(n, fa)) found.add(t + f.startS)
                    }
                    if (p.last) {
                        gapCalls = tracker!!.calls
                        triggers[p.k] = found.toDoubleArray()
                        store?.saveTriggers(p.k, RoughDeepStore.Triggers(triggers[p.k]!!, gapPictures, gapCalls))
                        stepGaps.add(StepGap(1, p.k, parts.filter { it.k == p.k }.sumOf { it.times.size }, gapPictures, gapCalls, decodeNs[p.k] / 1e9, modelNs[p.k] / 1e9))
                        pictures += gapPictures
                        calls += gapCalls
                        done += g.t1 - g.t0
                    }
                }
                val triggerS = (System.nanoTime() - wall) / 1e9
                // the groups: the triggers of all gaps in time order, less than [MERGE_S] apart, in one file
                val all = gaps.indices.flatMap { k -> triggers[k]!!.map { it to gaps[k].file } }.sortedBy { it.first }
                val groups = ArrayList<Group>()
                for ((t, j) in all) {
                    val last = groups.lastOrNull()
                    if (last != null && last.file == j && t - last.end < MERGE_S) last.end = t else groups.add(Group(j, t, t))
                }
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
                val courts = courtsOf(input)
                val tosses = arrayOfNulls<RoughDeepStore.Toss>(groups.size)
                val allTosses = arrayOfNulls<List<RoughServeDense.Toss>>(groups.size)
                val groupCalls = IntArray(groups.size)
                val groupSeconds = DoubleArray(groups.size)
                val todo = read.filter { (k, _) ->
                    val saved = store?.dense(k) ?: return@filter true
                    tosses[k] = saved.toss; pictures += saved.pictures; calls += saved.detectorCalls
                    false
                }
                fun densePlan(k: Int): DensePlan {
                    val gr = groups[k]
                    val f = files[gr.file]
                    return densePlan(f.probe.frameTimes, gr.start - f.startS, gr.end - f.startS)
                }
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
                    val g0 = System.nanoTime()
                    val (plan, pending) = nextD!!
                    val decoded = get(pending)
                    nextD = todo.getOrNull(i + 1)?.let { (k2, _) -> densePlan(k2).let { it to readDense(k2, it) } }
                    val f = files[gr.file]
                    val (w, h) = RoughMedia.frameSize(f.probe)
                    val img = HashMap<Int, ByteArray?>()
                    plan.read.forEachIndexed { q, idx -> img[idx] = decoded.getOrNull(q) }
                    val r = denseRead(pose, plan, img, w, h, cancel) { idx ->
                        media.framesAt(f.video, f.probe, doubleArrayOf(plan.ten[idx]), false, startOf(gr.file)).firstOrNull()
                    }
                    r.pics.forEach { people?.picture("dense", gr.file, it.t, it.near, it.far) }
                    val court = courts[gr.file]
                    val s = if (input.doubles) (court?.let { RoughServeDense.doubles(r.pics, RoughServeStage.courtMap(it)) }
                        ?: RoughServeDense.toss(r.pics)?.let { RoughServe.Serve(it.near, null) } ?: RoughServe.Serve(null, null))
                    else RoughServeDense.singles(r.pics)
                    val toss = RoughServeDense.toss(r.pics)
                    tosses[k] = if (toss == null || s.near == null) null else RoughDeepStore.Toss(toss.t + f.startS, s.near, s.side)
                    val pics = r.pics.count { it.near != null || it.far != null }
                    store?.saveDense(k, RoughDeepStore.Dense(tosses[k], pics, r.calls))
                    pictures += pics
                    calls += r.calls
                    allTosses[k] = RoughServeDense.tosses(r.pics).map { it.copy(t = it.t + f.startS) }
                    groupCalls[k] = r.calls
                    groupSeconds[k] = (System.nanoTime() - g0) / 1e9
                }
                val denseS = (System.nanoTime() - denseStart) / 1e9
                // the stepped quick look (lab, [Steps]): the groups of step 1, then each later step on its new pictures
                val open = gaps.map { open(input, it) }
                fun gapOf(file: Int, t: Double): Int {
                    val x = t - files[file].startS
                    return gaps.indices.firstOrNull { gaps[it].file == file && x >= gaps[it].t0 - 1e-6 && x <= gaps[it].t1 + 1e-6 } ?: -1
                }
                val readK = read.map { it.index }.toHashSet()
                val looks = ArrayList<GroupLook>()
                for ((k, gr) in groups.withIndex()) {
                    looks.add(GroupLook(1, gapOf(gr.file, gr.start), gr.file, gr.start, gr.end, if (k in readK) null else "edge",
                        tosses[k]?.let { Toss(it.t, it.near, it.side, gr.start, gr.end) }, allTosses[k], groupCalls[k], groupSeconds[k]))
                }
                // with stop, each step needs the dense read of the step before: one decode for each step; with no stop, all
                // later steps in one decode (the full decode of a gap is the largest cost of a later step)
                val later = steps.rates.drop(1)
                val rounds = if (steps.stop) later.map { listOf(it) } else listOf(later).filter { it.isNotEmpty() }
                var foundOf: Map<Int, Map<Int, List<Double>>> = emptyMap()
                for (si in 1 until steps.rates.size) {
                    val rate = steps.rates[si]
                    val todo = gaps.indices.filter { k ->
                        (!steps.openOnly || open[k]) && (!steps.stop || looks.none { it.gap == k && it.skip == null && it.toss != null })
                    }
                    val round = rounds.first { rate in it }
                    if (rate == round.first()) {
                        foundOf = stepTriggers(pose, reader, media, files, gaps, todo, round, steps.rates.subList(1, si), ::startOf, cancel, people, stepGaps)
                        stepGaps.filter { it.rate in round }.forEach { pictures += it.withPerson; calls += it.calls }
                    }
                    val found = foundOf[rate] ?: emptyMap()
                    // the groups of this step, gap by gap
                    val news = ArrayList<Pair<Int, Group>>()
                    for (k in todo) {
                        var cur: Group? = null
                        for (t in found[k] ?: continue) {
                            val c = cur
                            if (c != null && t - c.end < MERGE_S) c.end = t else Group(gaps[k].file, t, t).also { cur = it; news.add(k to it) }
                        }
                    }
                    val toRead = ArrayList<Pair<Int, Group>>()
                    for ((k, gr) in news) {
                        val end = rowSpans.filter { it.second <= gr.start }.maxOfOrNull { it.second }
                        val why = when {
                            end != null && gr.start - end <= EDGE_AFTER_END_S -> "edge"
                            looks.any { it.skip == null && it.file == gr.file && gr.start >= it.start + DENSE_FROM_S - 1e-6 &&
                                gr.end <= it.end + DENSE_TO_S + 1e-6 } -> "done"
                            else -> null
                        }
                        if (why != null) looks.add(GroupLook(rate, k, gr.file, gr.start, gr.end, why, null, null, 0, 0.0)) else toRead.add(k to gr)
                    }
                    for ((k, gr) in toRead) {
                        if (cancel()) throw InterruptedException("stopped")
                        val g0 = System.nanoTime()
                        val f = files[gr.file]
                        val (w, h) = RoughMedia.frameSize(f.probe)
                        val plan = densePlan(f.probe.frameTimes, gr.start - f.startS, gr.end - f.startS)
                        val start = startOf(gr.file)
                        val decoded = plan.read.map { plan.ten[it] }.chunked(RoughServeStage.DENSE_CHUNK)
                            .flatMap { media.framesAt(f.video, f.probe, it.toDoubleArray(), false, start) }
                        val img = HashMap<Int, ByteArray?>()
                        plan.read.forEachIndexed { q, idx -> img[idx] = decoded.getOrNull(q) }
                        val r = denseRead(pose, plan, img, w, h, cancel) { idx ->
                            media.framesAt(f.video, f.probe, doubleArrayOf(plan.ten[idx]), false, start).firstOrNull()
                        }
                        r.pics.forEach { people?.picture("dense$rate", gr.file, it.t, it.near, it.far) }
                        val court = courts[gr.file]
                        val s = if (input.doubles) (court?.let { RoughServeDense.doubles(r.pics, RoughServeStage.courtMap(it)) }
                            ?: RoughServeDense.toss(r.pics)?.let { RoughServe.Serve(it.near, null) } ?: RoughServe.Serve(null, null))
                        else RoughServeDense.singles(r.pics)
                        val toss = RoughServeDense.toss(r.pics)
                        pictures += r.pics.count { it.near != null || it.far != null }
                        calls += r.calls
                        looks.add(GroupLook(rate, k, gr.file, gr.start, gr.end, null,
                            if (toss == null || s.near == null) null else Toss(toss.t + f.startS, s.near, s.side, gr.start, gr.end),
                            RoughServeDense.tosses(r.pics).map { it.copy(t = it.t + f.startS) }, r.calls, (System.nanoTime() - g0) / 1e9))
                    }
                }
                // 5. and 6. the filters and the fault rules
                val reads = input.rows.indices.map { input.serve?.serves?.getOrNull(it) }
                val rowReads = input.rows.mapIndexed { i, r -> RowRead(r.start, RoughRows.wholeEnd(r), reads[i]) }.sortedBy { it.start }
                val (finds, gone) = if (steps.rates.size == 1) decide(
                    read.mapNotNull { (k, gr) -> tosses[k]?.let { Toss(it.t, it.near, it.side, gr.start, gr.end) } },
                    rowReads,
                    input.r1)
                else decide(chosen(looks, open, steps.rates, steps.stop, steps.openOnly), rowReads, input.r1)
                val variants = LinkedHashMap<String, List<Find>>()
                if (steps.rates.size > 1) for (n in 1..steps.rates.size) {
                    val r = steps.rates.subList(0, n)
                    val stops = if (n == 1) listOf(false) else if (steps.stop) listOf(true) else listOf(true, false)
                    val opens = if (n == 1) listOf(false) else if (steps.openOnly) listOf(true) else listOf(true, false)
                    for (st in stops) for (op in opens) {
                        val name = r.joinToString("-") + if (n == 1) "" else (if (st) " stop" else " all") + (if (op) " open" else " every")
                        variants[name] = decide(chosen(looks, open, r, st, op), rowReads, input.r1).first
                    }
                }
                progress(1.0)
                Output(finds, dropped + gone, gaps.size, gapSeconds, groups.size, pictures, calls, (System.nanoTime() - wall) / 1e9, triggerS, denseS,
                    variants, stepGaps, looks, open)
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
    private class Group(val file: Int, val start: Double, var end: Double)

    /**
     * The trigger pass of later steps ([Steps]) on the gaps [todo]: the new pictures of each step of [rates] ([newTimes];
     * [before] = the later-step rates before the first of [rates]), all rates in one decode, in parts of [CHUNK]; the
     * reader decodes the next part. A new [Tracker] for each step in each gap, on the pictures of its step only. Gives
     * the triggers (timeline s) of each rate and gap, and adds a [StepGap] for each rate and gap to [out] (the decode
     * time of the gap on the first rate, 0 on the others).
     */
    private fun stepTriggers(pose: RoughPose, reader: ExecutorService, media: RoughMedia, files: List<RoughServeStage.FileRef>,
                             gaps: List<Gap>, todo: List<Int>, rates: List<Int>, before: List<Int>, startOf: (Int) -> Double,
                             cancel: () -> Boolean, people: Pictures?, out: MutableList<StepGap>): Map<Int, Map<Int, List<Double>>> {
        class Part(val k: Int, val times: DoubleArray, val rate: IntArray, val first: Boolean, val last: Boolean)
        val parts = todo.flatMap { k ->
            val g = gaps[k]
            val p = files[g.file].probe
            val key = p.pictureTimes.filter { it >= g.t0 && it <= g.t1 }.sorted()
            val frames = p.frameTimes.filter { it >= g.t0 && it <= g.t1 }.sorted()
            val all = rates.withIndex().flatMap { (i, r) -> newTimes(key, frames, r, before + rates.subList(0, i)).map { it to r } }.sortedBy { it.first }
            if (all.isEmpty()) {
                for (r in rates) out.add(StepGap(r, k, 0, 0, 0, 0.0, 0.0))
                emptyList()
            } else all.chunked(CHUNK).let { c ->
                c.mapIndexed { i, ts -> Part(k, ts.map { it.first }.toDoubleArray(), ts.map { it.second }.toIntArray(), i == 0, i == c.size - 1) }
            }
        }
        val decodeNs = LongArray(gaps.size)
        fun readPart(p: Part): Future<List<ByteArray?>> {
            val f = files[gaps[p.k].file]
            val start = startOf(gaps[p.k].file)
            return reader.submit<List<ByteArray?>> {
                val t0 = System.nanoTime()
                media.framesAt(f.video, f.probe, p.times, false, start).also { decodeNs[p.k] += System.nanoTime() - t0 }
            }
        }
        val found = rates.associateWith { HashMap<Int, ArrayList<Double>>() }
        val trackers = HashMap<Int, Tracker>()
        val count = HashMap<Int, Int>()
        val withPerson = HashMap<Int, Int>()
        val modelNs = HashMap<Int, Long>()
        var next = parts.firstOrNull()?.let { readPart(it) }
        for ((i, p) in parts.withIndex()) {
            if (cancel()) throw InterruptedException("stopped")
            val decoded = get(next!!)
            next = parts.getOrNull(i + 1)?.let { readPart(it) }
            val g = gaps[p.k]
            val f = files[g.file]
            val (w, h) = RoughMedia.frameSize(f.probe)
            if (p.first) {
                trackers.clear(); count.clear(); withPerson.clear(); modelNs.clear()
                for (r in rates) { trackers[r] = Tracker(pose, w, h); found.getValue(r)[p.k] = ArrayList() }
            }
            for ((j, img) in decoded.withIndex()) {
                if (cancel()) throw InterruptedException("stopped")
                val t = p.times[j]
                val r = p.rate[j]
                count.merge(r, 1, Int::plus)
                if (img == null) continue
                val m0 = System.nanoTime()
                val (n, fa) = trackers.getValue(r).picture(t, img)
                modelNs.merge(r, System.nanoTime() - m0, Long::plus)
                if (n != null || fa != null) withPerson.merge(r, 1, Int::plus)
                people?.picture("trigger$r", g.file, t, n, fa)
                if (isTrigger(n, fa)) found.getValue(r).getValue(p.k).add(t + f.startS)
            }
            if (p.last) for ((q, r) in rates.withIndex()) {
                out.add(StepGap(r, p.k, count[r] ?: 0, withPerson[r] ?: 0, trackers.getValue(r).calls,
                    if (q == 0) decodeNs[p.k] / 1e9 else 0.0, (modelNs[r] ?: 0L) / 1e9))
            }
        }
        return found
    }

    /** The two model steps of the [Tracker] (a lab or test reader can replace the models). */
    internal interface PoseReader {
        /** The near and the far player of a picture ([RoughPose.players]). */
        fun players(img: ByteArray, w: Int, h: Int): Pair<RoughPose.Person?, RoughPose.Person?>

        /** The pose on [box] ([RoughPose.poseBox]). */
        fun poseBox(img: ByteArray, w: Int, h: Int, box: FloatArray, next: RoughPose.Next?): RoughPose.Person
    }

    private class ModelReader(private val pose: RoughPose) : PoseReader {
        override fun players(img: ByteArray, w: Int, h: Int) = pose.players(img, w, h)
        override fun poseBox(img: ByteArray, w: Int, h: Int, box: FloatArray, next: RoughPose.Next?) = pose.poseBox(img, w, h, box, next)
    }

    /**
     * The trigger-pass people of one gap (box tracking): the detector at the gap start, then each [TRACK_S] s, or
     * [RETRY_S] s after a player was missing or lost; between, the detector box moved by the keypoint center change.
     * Since quick-look fix 1 (S5, 2026-12-26): when the crop pose of a player that the last picture had falls under
     * [LOST], the detector runs again on the same picture, and the poses of that picture come from the new boxes
     * (Yana's match, point 28: the near player walked out of the box 2 s before the toss, and the box stayed on an
     * empty place for 3 s). Still missing after it: the next detector after [RETRY_S], as before.
     */
    internal class Tracker(private val pose: PoseReader, private val w: Int, private val h: Int) {
        constructor(pose: RoughPose, w: Int, h: Int) : this(ModelReader(pose), w, h)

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
            val (n, f) = pose.players(img, w, h)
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
     * (index in [DensePlan.ten]); [more] decodes a picture that is not in it.
     */
    private fun denseRead(pose: RoughPose, plan: DensePlan, img: HashMap<Int, ByteArray?>, w: Int, h: Int, cancel: () -> Boolean,
                          more: (Int) -> ByteArray?): DenseRead {
        var calls = 0
        val det = HashMap<Int, Pair<RoughPose.Person?, RoughPose.Person?>?>()
        fun players(a: Int): Pair<RoughPose.Person?, RoughPose.Person?>? = det.getOrPut(a) {
            val pic = if (img.containsKey(a)) img[a] else more(a).also { img[a] = it }
            pic?.let { calls++; pose.players(it, w, h) }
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

    /** A toss of a group (timeline s) and its group. */
    data class Toss(val t: Double, val near: Boolean, val side: String?, val groupStart: Double, val groupEnd: Double)

    /** A row (timeline s; [end] = the whole-second end) and its serve read (null: none). */
    internal data class RowRead(val start: Double, val end: Double, val read: RoughServe.Serve?)

    companion object {
        private val logger = KotlinLogging.logger {}

        /** One line of the times and the counts of a run (the app log; the runner writes the same values to run.log). */
        fun summary(o: Output): String = String.format(Locale.ROOT,
            "Deep search: %d gaps (%.0f s), keyframe pass %.1f s, dense read %.1f s, all %.1f s, %d groups, %d pictures, " +
                "%d detector calls, %d finds (%d sure), %d dropped",
            o.gaps, o.gapSeconds, o.triggerSeconds, o.denseSeconds, o.seconds, o.groups, o.pictures, o.detectorCalls,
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

        /** The version of the method: a change of the method must change this text (the saved parts). */
        const val METHOD = "deep-v3:key-track6-retry3-lostnow-trig0.3-far60-merge4_ten-3+4-4ps-1+2_edge3-5_fault5-30-12_r1read_nearrow5-12"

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

        /** The stepped quick look ([chosen]): a toss of a later step this near (s) to a toss of the same end of an earlier step is that toss. */
        internal const val DUP_S = 1.5

        /**
         * The new pictures of the step of [rate] in a gap ([Steps]): between each 2 pictures [key] of step 1 (sorted), the
         * frame of [frames] (sorted) nearest to each place q / [rate] that is not a place of an [earlier] step (rates of 2
         * or more), and not a frame of step 1 or of an earlier step.
         */
        internal fun newTimes(key: List<Double>, frames: List<Double>, rate: Int, earlier: List<Int>): DoubleArray {
            if (frames.isEmpty()) return DoubleArray(0)
            fun nearest(x: Double): Double {
                val i = frames.binarySearch(x)
                if (i >= 0) return frames[i]
                val j = -i - 1
                return listOfNotNull(frames.getOrNull(j - 1), frames.getOrNull(j)).minBy { abs(it - x) }
            }
            val used = HashSet(key)
            val out = sortedSetOf<Double>()
            for ((a, b) in key.zipWithNext()) {
                for (r in earlier) for (q in 1 until r) used.add(nearest(a + (b - a) * q / r))
                for (q in 1 until rate) {
                    if (earlier.any { r -> q * r % rate == 0 }) continue
                    val x = nearest(a + (b - a) * q / rate)
                    if (x > a && x < b && x !in used) out.add(x)
                }
            }
            return out.toDoubleArray()
        }

        /**
         * True when the gap [g] is open for the steps after step 1 ([Steps.openOnly]). The gap is complete (not open) when
         * the found rows just before and just after it (not the rows of [RoughServeStage.Output.removed]) both have a sure
         * read, the same server end and the other side: then the serve order shows no missed point. A gap with no found row
         * before or after it, or a run with no serve step, is open.
         */
        internal fun open(input: Input, g: Gap): Boolean {
            val serve = input.serve ?: return true
            val off = input.files[g.file].startS
            val a = g.t0 + off
            val b = g.t1 + off
            val found = input.rows.indices.filter { it !in serve.removed }
            val before = found.filter { input.rows[it].start < a }.maxByOrNull { input.rows[it].start } ?: return true
            val after = found.filter { input.rows[it].start >= b - 1e-6 }.minByOrNull { input.rows[it].start } ?: return true
            val x = serve.serves.getOrNull(before) ?: return true
            val y = serve.serves.getOrNull(after) ?: return true
            if (!x.sure || !y.sure) return true
            return !(x.near == y.near && x.side != y.side)
        }

        /**
         * The tosses of one variant of the stepped quick look ([Steps]) from the groups [looks] of a run, in the time order
         * of the groups: the read groups with a toss of the steps [rates]. A group of a later step counts only in an open
         * gap ([open], with [openOnly]), and with [stop] only when no read group of an earlier step of [rates] in its gap
         * has a toss. A toss less than [DUP_S] from a kept toss of the same end of an earlier step is left out.
         */
        internal fun chosen(looks: List<GroupLook>, open: List<Boolean>, rates: List<Int>, stop: Boolean, openOnly: Boolean): List<Toss> {
            fun order(r: Int) = rates.indexOf(r)
            val use = looks.filter { l ->
                val o = order(l.rate)
                l.skip == null && l.toss != null && o >= 0 && (o == 0 || ((!openOnly || open.getOrElse(l.gap) { true }) &&
                    (!stop || looks.none { e -> e.gap == l.gap && e.skip == null && e.toss != null && order(e.rate) in 0 until o })))
            }
            val kept = ArrayList<GroupLook>()
            for (l in use.sortedWith(compareBy({ order(it.rate) }, { it.start }))) {
                val t = l.toss!!
                if (kept.any { k -> order(k.rate) < order(l.rate) && k.toss!!.near == t.near && abs(k.toss.t - t.t) < DUP_S }) continue
                kept.add(l)
            }
            return kept.sortedBy { it.start }.map { it.toss!! }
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
        internal fun densePlan(frames: DoubleArray, a: Double, b: Double): DensePlan {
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
                val n = ceil((hi + 1e-9 - lo) * DENSE_RATE).toInt()
                (0 until n).map { k ->
                    val x = lo + k / DENSE_RATE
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
         * [r1]: the edge filters, then the fault rules (bwd.py), then the near-row rule. A toss with no side stays (not
         * sure) unless the near-row rule takes it; it takes no part in the fault rules of the other tosses. A toss that
         * a rule drops still counts in the fault rules of the other tosses.
         */
        internal fun decide(tosses: List<Toss>, rows: List<RowRead>, r1: List<ClosedFloatingPointRange<Double>>): Pair<List<Find>, List<Dropped>> {
            val dropped = ArrayList<Dropped>()
            val kept = tosses.filter { x ->
                val inside = rows.any { x.t >= it.start && x.t <= it.end }
                val next = rows.firstOrNull { it.start >= x.t }
                val edge = inside || (next != null && next.start - x.t < EDGE_BEFORE_START_S)
                if (edge) dropped.add(Dropped(x.t, x.near, x.side, Drop.EDGE))
                !edge
            }
            val sure = kept.filter { it.side != null }
            fun same(near: Boolean?, side: String?, x: Toss) = near == x.near && side != null && side == x.side
            val finds = ArrayList<Find>()
            for (x in kept) {
                val why = if (x.side == null) null else {
                    val next = rows.firstOrNull { it.start >= x.t }
                    val rowB = next?.start ?: Double.MAX_VALUE
                    val prev = rows.lastOrNull { it.start < x.t - 1 }
                    when {
                        next?.read != null && next.read.sure && next.start - x.t in FAULT_FROM_S..FAULT_TO_S && same(next.read.near, next.read.side, x) -> Drop.FAULT
                        sure.any { g -> g !== x && same(g.near, g.side, x) && g.t - x.t > maxOf(FAULT_FROM_S, SECOND_TO_S) && g.t - x.t <= FAULT_TO_S && g.t < rowB } -> Drop.FAULT
                        prev?.read != null && prev.read.sure && x.t - prev.start in FAULT_FROM_S..SECOND_TO_S && same(prev.read.near, prev.read.side, x) -> Drop.SECOND_SERVE
                        sure.any { g -> g !== x && same(g.near, g.side, x) && x.t - g.t in FAULT_FROM_S..SECOND_TO_S } -> Drop.SECOND_SERVE
                        else -> null
                    }
                } ?: nearRow(x, rows)
                if (why != null) { dropped.add(Dropped(x.t, x.near, x.side, why)); continue }
                val r = r1.indices.firstOrNull { i -> x.t <= r1[i].endInclusive && r1[i].start - x.t < EDGE_BEFORE_START_S }
                finds.add(Find(x.t, x.near, x.side, x.side != null, r, x.groupStart, x.groupEnd))
            }
            return finds.sortedBy { it.toss } to dropped.sortedBy { it.toss }
        }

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

        /** Doubles: for each file, the most common trusted row court of its rows ([RoughServeStage.Output.courts]), or null. */
        internal fun courtsOf(input: Input): List<DoubleArray?> {
            val courts = input.serve?.courts ?: emptyList()
            return input.files.indices.map { j ->
                val f = input.files[j]
                val mine = input.rows.indices.filter { i ->
                    val r = input.rows[i]
                    (input.files.lastOrNull { it.startS <= r.start + 1e-6 } ?: input.files.first()) === f
                }.mapNotNull { courts.getOrNull(it) }
                mine.groupBy { it.toList() }.maxByOrNull { it.value.size }?.value?.first()
            }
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
            val hash = MessageDigest.getInstance("SHA-256").digest(s.toString().toByteArray()).joinToString("") { String.format(Locale.ROOT, "%02x", it) }
            return "$METHOD|$hash"
        }
    }
}
