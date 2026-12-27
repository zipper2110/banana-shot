package org.litvin.autodetect.rough

import com.fasterxml.jackson.databind.ObjectMapper
import java.io.File

/**
 * S5 lab check of the court rule in the app path (singles, 2026-12-26): the serve step ([RoughServeStage.run]) on the
 * rows of a match context that touch the row ranges, then the deep search ([RoughDeepSearch.runGaps]) on the gaps of
 * the context, cut to the gap ranges, with the serve output of these rows (their reads and courts; the other rows keep
 * the reads of the context and have no court).
 * Arguments: <natives (ffmpeg/bin and models)> <context JSON (ws/s5/a_base/ctx_<m>.json)> <out JSON> <row ranges>
 * <gap ranges> [nocourt]; a range list is "a-b,c-d" in seconds of the video, or "-" for none. "nocourt": the serve step
 * gives no court of the singles rows, so the place rule of the deep search is off (the reads use no court since 2026-12-27).
 * Output: for each row the read of the context ("ctx": the app of today) and the new read ("read", "sure"), if the row
 * had the second pass ("second"; also the count "secondPass" and the list "secondRows"), the court, and the far player of each first-pass
 * picture by the rule of the middle and by the court rule (lab only since 2026-12-27); the 2 players of each second-pass picture; the deep search
 * finds, the dropped tosses and the 2 players of each picture; the times (the court time of the serve step apart).
 * A player is [x1, y1, x2, y2, score, wristUp, metres outside the doubles court, court y (m)]; no court: the last 2 null.
 */
object CourtAppCheckMain {
    private fun ranges(s: String): List<ClosedFloatingPointRange<Double>> =
        if (s == "-") emptyList() else s.split(",").map { r -> r.split("-").let { it[0].toDouble()..it[1].toDouble() } }

    @JvmStatic
    fun main(args: Array<String>) {
        val natives = File(args[0])
        val mapper = ObjectMapper()
        val j = mapper.readTree(File(args[1]))
        val rowRanges = ranges(args[3])
        val gapRanges = ranges(args[4])
        val ffmpeg = File(natives, "ffmpeg/bin/ffmpeg.exe").absolutePath
        val ffprobe = File(natives, "ffmpeg/bin/ffprobe.exe").absolutePath
        val models = File(natives, "models")
        val video = File(j["video"].asText())
        val probe = RoughMedia(ffmpeg, ffprobe).probe(video)
        val file = RoughServeStage.FileRef(video, 0.0, probe.seconds, probe)
        val (w, h) = RoughMedia.frameSize(probe)
        val doubles = j["doubles"].asBoolean()
        val rowsJ = j["rows"].toList()
        val rows = rowsJ.map { RoughRows.Row(it["start"].asDouble(), it["end"].asDouble(), 0.0) }
        val ctxServes = rowsJ.map { RoughServe.Serve(it["near"]?.takeIf { n -> !n.isNull }?.asBoolean(), it["side"]?.takeIf { s -> !s.isNull }?.asText()) }
        val sel = rows.indices.filter { i -> rowRanges.any { rows[i].end > it.start && rows[i].start < it.endInclusive } }
        val threads = OnnxRoughRunner.poseThreads(Runtime.getRuntime().availableProcessors())

        fun player(p: RoughPose.Person?, toCourt: ((Double, Double) -> DoubleArray)?): List<Any?>? {
            if (p == null) return null
            val m = toCourt?.invoke(p.cx.toDouble(), p.y2.toDouble())
            val up = RoughServe.wristUp(p)
            return listOf(p.x1, p.y1, p.x2, p.y2, p.score, if (up.isFinite()) up else null, m?.let { RoughServe.outsideCourt(it) }, m?.get(1))
        }

        // the serve step on the selected rows
        val first = HashMap<Int, List<RoughPose.Person>>()
        val dense = ArrayList<List<Any?>>()
        val tStep = System.nanoTime()
        // the time of each progress call of the serve step (s from the step start, progress 0..1): the first pass
        // calls it at the start of each row, the second pass at the start of each of its rows
        val marks = ArrayList<List<Double>>()
        val step = if (sel.isEmpty()) null else RoughServeStage(ffmpeg, ffprobe, models, threads).run(
            sel.map { rows[it] }, listOf(file), doubles, null,
            people = { _, pic, ppl -> first[pic] = ppl },
            dense = { i, t, n, f -> dense.add(listOf(sel[i], t, n, f)) },
            singlesCourt = args.getOrNull(5) != "nocourt",
            progress = { v -> marks.add(listOf((System.nanoTime() - tStep) / 1e9, v)) },
        )
        val stepS = (System.nanoTime() - tStep) / 1e9
        // the rows of the second pass: the rows with second-pass pictures
        val secondRows = dense.map { it[0] as Int }.toSet()
        val k = probe.pictureOfSecond()
        val rowOut = sel.mapIndexed { q, i ->
            val c = step?.courts?.getOrNull(q)
            val map = c?.let { RoughServeStage.courtMap(it) }
            val a = Math.round(rows[i].start).toInt()
            val pics = RoughServe.WINDOW.toList().mapNotNull { ds ->
                val s = a + ds
                val pic = k.getOrNull(s) ?: return@mapNotNull null
                val ppl = first[pic] ?: return@mapNotNull null
                val (_, f0) = RoughServe.nearFar(ppl, w, h)
                val (_, f1) = RoughServe.nearFar(ppl, w, h, map?.let { m -> { x, y -> RoughServe.outsideCourt(m(x, y)) } })
                linkedMapOf("ds" to ds, "t" to probe.pictureTimes[pic], "people" to ppl.size, "middle" to player(f0, map), "court" to player(f1, map), "changed" to (f0 !== f1))
            }
            val s = step!!.serves[q]
            linkedMapOf("i" to i, "start" to rows[i].start, "end" to rows[i].end, "ctx" to listOf(ctxServes[i].near, ctxServes[i].side),
                "read" to listOf(s.near, s.side), "sure" to s.sure, "second" to (i in secondRows), "removed" to (q in step.removed), "court" to c?.toList(), "first" to pics)
        }
        val denseOut = dense.map { (i, t, n, f) ->
            val map = step?.courts?.getOrNull(sel.indexOf(i as Int))?.let { RoughServeStage.courtMap(it) }
            listOf(i, t, player(n as RoughPose.Person?, map), player(f as RoughPose.Person?, map))
        }

        // the deep search on the gaps cut to the gap ranges, with the serve output of the selected rows
        val serves = ctxServes.toMutableList()
        val courts = MutableList<DoubleArray?>(rows.size) { null }
        sel.forEachIndexed { q, i -> step?.let { serves[i] = it.serves[q]; courts[i] = it.courts.getOrNull(q) } }
        val input = RoughDeepSearch.Input(listOf(file), rows, RoughServeStage.Output(serves, emptySet(), 0, courts, doubles = doubles, servers = step?.servers.orEmpty()),
            emptyList(), doubles, j["range"][0].asDouble()..j["range"][1].asDouble())
        val gaps = RoughDeepSearch.gaps(input).flatMap { g ->
            gapRanges.mapNotNull { r ->
                val t0 = maxOf(g.t0, r.start)
                val t1 = minOf(g.t1, r.endInclusive)
                if (t1 - t0 >= 1.0) RoughDeepSearch.Gap(g.file, t0, t1) else null
            }
        }.sortedBy { it.t0 }
        // the court of the middle of the first gap (the search takes the court nearest in time for each gap)
        val fileCourt = gaps.firstOrNull()?.let { RoughServePlace.nearest(RoughDeepSearch.courtsOf(input)[0], (it.t0 + it.t1) / 2) }
        val map = fileCourt?.let { RoughServeStage.courtMap(it) }
        val deepPics = ArrayList<List<Any?>>()
        var o: RoughDeepSearch.Output? = null
        // the output is written after each part (the serve step, then the deep search): a stop keeps the done part
        fun write(deepDone: Boolean) = mapper.writerWithDefaultPrettyPrinter().writeValue(File(args[2]), linkedMapOf(
            "deepDone" to deepDone,
            "video" to video.absolutePath, "method" to RoughDeepSearch.METHOD, "threads" to threads,
            "singlesCourt" to (args.getOrNull(5) != "nocourt"),
            "stepSeconds" to stepS, "courtSeconds" to step?.courtSeconds, "stepPictures" to step?.pictures,
            "secondPass" to step?.secondPass, "secondRead" to step?.secondRead, "secondRows" to secondRows.sorted(), "marks" to marks,
            "rows" to rowOut, "dense" to denseOut, "fileCourt" to fileCourt?.toList(),
            "gaps" to gaps.map { listOf(it.t0, it.t1) },
            "deep" to o?.let {
                linkedMapOf("seconds" to it.seconds, "triggerS" to it.triggerSeconds, "denseS" to it.denseSeconds, "groups" to it.groups,
                    "calls" to it.detectorCalls, "gapSeconds" to it.gapSeconds,
                    "finds" to it.finds.map { f -> mapOf("toss" to f.toss, "near" to f.near, "side" to f.side, "sure" to f.sure, "g0" to f.groupStart, "g1" to f.groupEnd) },
                    "dropped" to it.dropped.map { d -> mapOf("toss" to d.toss, "near" to d.near, "side" to d.side, "why" to d.why.name) })
            },
            "deepPictures" to deepPics,
        ))
        write(false)
        println("serve step: rows ${sel.size}, step %.1f s (court %.1f s)".format(java.util.Locale.ROOT, stepS, step?.courtSeconds ?: 0.0))
        o = if (gaps.isEmpty()) null else RoughDeepSearch(ffmpeg, ffprobe, models, threads).runGaps(input, gaps,
            people = { part, _, t, n, f -> deepPics.add(listOf(part, t, player(n, map), player(f, map))) })
        o?.let { println(RoughDeepSearch.summary(it)) }
        write(true)
        println("rows ${sel.size}, step %.1f s (court %.1f s), gaps ${gaps.size}".format(java.util.Locale.ROOT, stepS, step?.courtSeconds ?: 0.0))
    }
}
