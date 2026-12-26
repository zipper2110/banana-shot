package org.litvin.autodetect.rough

import com.fasterxml.jackson.databind.ObjectMapper
import java.io.File

/**
 * Lab check of the deep search on parts of a finished run (singles, one file): the rows and their serve reads come from
 * the result JSON of the run, the row courts from [CourtRowsLabMain], so no serve step runs.
 * Arguments: <natives (ffmpeg/bin and models)> <result JSON of the app> <courts JSON> <out JSON> <gap ranges "a-b,c-d",
 * seconds of the video>. Output: the finds and the dropped tosses with their reason, the counts and the times.
 */
object DeepGapsCheckMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val natives = File(args[0])
        val mapper = ObjectMapper()
        val j = mapper.readTree(File(args[1]))
        val courtOf = mapper.readTree(File(args[2]))["rows"].filter { it["ok"].asBoolean() }
            .associate { r -> r["second"].asInt() to DoubleArray(8) { r["corners"][it].asDouble() } }
        val ffmpeg = File(natives, "ffmpeg/bin/ffmpeg.exe").absolutePath
        val ffprobe = File(natives, "ffmpeg/bin/ffprobe.exe").absolutePath
        val video = File(j["video"].asText())
        val probe = RoughMedia(ffmpeg, ffprobe).probe(video)
        val rowsJ = (j["rallies"] + j["removedRows"]).sortedBy { it["start"].asDouble() }
        val serves = rowsJ.map { r -> RoughServe.Serve(r["serverNear"]?.takeIf { !it.isNull }?.asBoolean(), r["serveSide"]?.takeIf { !it.isNull }?.asText()) }
        val courts = rowsJ.map { courtOf[Math.round(it["start"].asDouble()).toInt()] }
        val input = RoughDeepSearch.Input(
            listOf(RoughServeStage.FileRef(video, 0.0, probe.seconds, probe)),
            rowsJ.map { RoughRows.Row(it["start"].asDouble(), it["end"].asDouble(), 0.0) },
            RoughServeStage.Output(serves, emptySet(), 0, courts), emptyList(), false,
            j["range"][0].asDouble()..j["range"][1].asDouble())
        val gaps = args[4].split(",").map { r -> r.split("-").let { RoughDeepSearch.Gap(0, it[0].toDouble(), it[1].toDouble()) } }
        val o = RoughDeepSearch(ffmpeg, ffprobe, File(natives, "models"), OnnxRoughRunner.poseThreads(Runtime.getRuntime().availableProcessors())).runGaps(input, gaps)
        mapper.writerWithDefaultPrettyPrinter().writeValue(File(args[3]), linkedMapOf(
            "method" to RoughDeepSearch.METHOD, "rows" to rowsJ.size, "courts" to courts.count { it != null }, "gapSeconds" to o.gapSeconds, "seconds" to o.seconds,
            "finds" to o.finds.map { mapOf("toss" to it.toss, "near" to it.near, "side" to it.side) },
            "dropped" to o.dropped.map { mapOf("toss" to it.toss, "near" to it.near, "side" to it.side, "why" to it.why.name) }))
        println(RoughDeepSearch.summary(o))
    }
}
