package org.litvin.autodetect.rough

import com.fasterxml.jackson.databind.ObjectMapper
import java.io.File

/**
 * S5 lab check of the deep search speed-ups (gap program, 2026-12-25): [RoughDeepSearch.runGaps] on the gaps of a match
 * context (ws/s5/a_base/ctx_<m>.json: video, doubles, range, court, the serve rows of a full run), with each player of
 * each picture in the output. The old and the new build run this same class; deep_cmp.py compares the 2 outputs.
 * Arguments: <natives (ffmpeg/bin and models)> <context JSON> <out JSON> [the most gaps, or "-" for all] [quick-look rate,
 * default the app rate [RoughDeepSearch.QUICK_RATE]] [first | all tosses] [close4 | close10 | close4q] [variants]
 * ([RoughDeepSearch.Quick]; no switch: the app method). Since 2026-12-26: a context can have "ranges" (a list of [start, end]) in place of "range" (the gaps of
 * each range, one run); each picture record has its rate (1: keyframe, 4: an added quick-look picture, 10: a close-look
 * picture off the 4/s grid) and the near and the far wrist height ([RoughServe.wristUp], "" when none).
 */
object DeepSpeedCheckMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val natives = File(args[0])
        val mapper = ObjectMapper()
        val j = mapper.readTree(File(args[1]))
        val most = args.getOrNull(3)?.toIntOrNull() ?: Int.MAX_VALUE
        val quick = RoughDeepSearch.Quick(args.getOrNull(4)?.toInt() ?: RoughDeepSearch.QUICK_RATE, args.getOrNull(5) == "all", args.getOrNull(6) ?: RoughDeepSearch.Quick().close,
            args.getOrNull(7) == "variants")
        val ffmpeg = File(natives, "ffmpeg/bin/ffmpeg.exe").absolutePath
        val ffprobe = File(natives, "ffmpeg/bin/ffprobe.exe").absolutePath
        val video = File(j["video"].asText())
        val probe = RoughMedia(ffmpeg, ffprobe).probe(video)
        val file = RoughServeStage.FileRef(video, 0.0, probe.seconds, probe)
        val rowsJ = j["rows"].toList()
        val rows = rowsJ.map { RoughRows.Row(it["start"].asDouble(), it["end"].asDouble(), 0.0) }
        val serves = rowsJ.map { RoughServe.Serve(it["near"]?.takeIf { n -> !n.isNull }?.asBoolean(), it["side"]?.takeIf { s -> !s.isNull }?.asText()) }
        val court = j["court"]?.takeIf { it.isArray }?.map { it.asDouble() }?.toDoubleArray()
        val doubles = j["doubles"].asBoolean()
        val input = RoughDeepSearch.Input(listOf(file), rows, RoughServeStage.Output(serves, emptySet(), 0, rows.map { court }, doubles = doubles),
            emptyList(), doubles, j["range"][0].asDouble()..j["range"][1].asDouble())
        val ranges = j["ranges"]?.map { it[0].asDouble()..it[1].asDouble() }
        val gaps = (if (ranges == null) RoughDeepSearch.gaps(input).searched
            else ranges.flatMap { r -> RoughDeepSearch.gaps(RoughDeepSearch.Input(input.files, input.rows, input.serve, input.r1, input.doubles, r)).searched }).take(most)
        fun person(p: RoughPose.Person?): List<Float> = if (p == null) emptyList() else listOf(p.x1, p.y1, p.x2, p.y2, p.score) + p.kp.toList()
        fun up(p: RoughPose.Person?): Any = p?.let { RoughServe.wristUp(it) }?.takeIf { !it.isNaN() } ?: ""
        fun rateOf(part: String): Int = part.removePrefix("trigger").removePrefix("dense").toIntOrNull() ?: if (part == "dense") 4 else 1
        val trigger = ArrayList<List<Any>>()
        val dense = ArrayList<List<Any>>()
        val threads = OnnxRoughRunner.poseThreads(Runtime.getRuntime().availableProcessors())
        val o = RoughDeepSearch(ffmpeg, ffprobe, File(natives, "models"), threads).runGaps(input, gaps,
            people = { part, _, t, n, f ->
                (if (part.startsWith("trigger")) trigger else dense).add(listOf(t, person(n), person(f), rateOf(part), up(n), up(f)))
            }, quick = quick)
        println(RoughDeepSearch.summary(o))
        mapper.writeValue(File(args[2]), linkedMapOf("seconds" to o.seconds, "triggerS" to o.triggerSeconds, "denseS" to o.denseSeconds,
            "gaps" to o.gaps, "gapSeconds" to o.gapSeconds, "groups" to o.groups, "pictures" to o.pictures, "detectorCalls" to o.detectorCalls,
            "finds" to o.finds.map { mapOf("toss" to it.toss, "near" to it.near, "side" to it.side, "sure" to it.sure, "g0" to it.groupStart, "g1" to it.groupEnd) },
            "dropped" to o.dropped.map { mapOf("toss" to it.toss, "near" to it.near, "side" to it.side, "why" to it.why.name) },
            "quick" to mapOf("rate" to quick.rate, "allTosses" to quick.allTosses, "close" to quick.close, "variants" to quick.variants),
            "dense4" to o.dense4, "dense10" to o.dense10,
            "variants" to o.variants.mapValues { (_, v) -> v.map { mapOf("toss" to it.toss, "near" to it.near, "side" to it.side, "sure" to it.sure, "g0" to it.groupStart, "g1" to it.groupEnd) } },
            "trigger" to trigger, "dense" to dense))
    }
}
