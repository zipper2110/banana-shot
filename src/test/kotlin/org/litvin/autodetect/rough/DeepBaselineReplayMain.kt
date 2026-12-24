package org.litvin.autodetect.rough

import com.fasterxml.jackson.databind.ObjectMapper
import java.io.File

/**
 * S5 lab measure (gap program, 2026-12-24; plan in docs/auto-analysis/s5-deep-baseline-plan.md): the baseline serve
 * of a fragment from the saved people of [DeepBaselineLabMain] (mode frag), with no model run. For each picture rate
 * (each saved picture, 30, 10, 4, 2 and 1 each second; the picture nearest each step): the near and the far player of
 * each picture by [RoughServe.nearFar] (no tracking), the toss ([RoughServeDense.toss]), the side as in the deep
 * search (singles: [RoughServeDense.singles]; doubles: [RoughServeDense.doubles] with the court of the context), and
 * the filters and the fault rules of the deep search ([RoughDeepSearch.decide]) with the rows of the context (with no
 * rows of "drop").
 * Arguments: the context JSON, the folder of the fragment JSONs, the fragment ids (output: <folder>/<id>_replay.json).
 * Output: "rates": for each rate the pictures, the toss (time, end), the side and the result ("find", or the reason of
 * the drop, or "no toss"); "players": for each saved picture [t, keyframe, near (x1, y1, x2, y2, score), far].
 */
object DeepBaselineReplayMain {
    private val mapper = ObjectMapper()

    private fun person(v: List<Double>): RoughPose.Person = RoughPose.Person(v[0].toFloat(), v[1].toFloat(), v[2].toFloat(), v[3].toFloat(),
        v[4].toFloat(), FloatArray(v.size - 5) { v[5 + it].toFloat() })

    @JvmStatic
    fun main(args: Array<String>) {
        val c = DeepBaselineLabMain.readCtx(File(args[0]))
        for (id in args.drop(2)) replay(c, File(args[1], "$id.json"), File(args[1], "${id}_replay.json"))
    }

    private fun replay(c: DeepBaselineLabMain.Ctx, frFile: File, outFile: File) {
        val fr = mapper.readTree(frFile)
        val w = fr["size"][0].asInt()
        val h = fr["size"][1].asInt()
        val t0 = fr["t0"].asDouble()
        val t1 = fr["t1"].asDouble()
        val drop = fr["drop"].map { it.asInt() }.toSet()
        val keep = c.rows.indices.filter { it !in drop }
        val rows = keep.map { RoughDeepSearch.RowRead(c.rows[it].start, RoughRows.wholeEnd(c.rows[it]), c.serves[it]) }.sortedBy { it.start }
        class P(val t: Double, val key: Boolean, val near: RoughPose.Person?, val far: RoughPose.Person?)
        val pics = fr["baseline"]["people"].map { p ->
            val ps = p[2].map { q -> person(q.map { it.asDouble() }) }
            val (n, f) = RoughServe.nearFar(ps, w, h)
            P(p[0].asDouble(), p[1].asBoolean(), n, f)
        }.sortedBy { it.t }
        val court = c.court?.let { RoughServeStage.courtMap(it) }
        val rates = listOf(0.0, 30.0, 10.0, 4.0, 2.0, 1.0).filter { it == 0.0 || fr["rate"].asDouble() <= 0.0 || it <= fr["rate"].asDouble() }
        val out = rates.map { r ->
            val sub = if (r == 0.0) pics else generateSequence(t0) { it + 1.0 / r }.takeWhile { it <= t1 + 1e-9 }
                .map { x -> pics.minBy { kotlin.math.abs(it.t - x) } }.distinct().toList()
            val dp = sub.map { RoughServeDense.Pic(it.t, it.near, it.far) }
            val toss = RoughServeDense.toss(dp)
            val s = if (c.doubles) (court?.let { RoughServeDense.doubles(dp, it) } ?: toss?.let { RoughServe.Serve(it.near, null) } ?: RoughServe.Serve(null, null))
            else RoughServeDense.singles(dp)
            val result = if (toss == null || s.near == null) "no toss" else {
                val (finds, gone) = RoughDeepSearch.decide(listOf(RoughDeepSearch.Toss(toss.t, s.near, s.side, toss.t, toss.t)), rows, emptyList())
                if (finds.isNotEmpty()) "find" else gone.single().why.name
            }
            linkedMapOf("rate" to r, "pictures" to sub.size, "toss" to toss?.t, "near" to toss?.near, "side" to s.side, "result" to result)
        }
        fun box(p: RoughPose.Person?) = if (p == null) emptyList() else listOf(p.x1, p.y1, p.x2, p.y2, p.score)
        mapper.writeValue(outFile, linkedMapOf("id" to fr["id"].asText(), "rates" to out,
            "players" to pics.map { listOf(it.t, it.key, box(it.near), box(it.far)) }))
        println("${fr["id"].asText()}: " + out.joinToString("; ") { "${it["rate"]}/s ${it["result"]}" })
    }
}
