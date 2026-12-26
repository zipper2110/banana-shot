package org.litvin.autodetect.rough

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import java.io.File

/**
 * Lab check (2026-12-27): the serve that the deep search reads in saved pictures ([RoughDeepSearch.firstServe], singles, no
 * place rule), to compare the app code with the lab script of the two-arm rule.
 * Usage: FirstServeLabMain <input JSON> <output JSON>. Input: a list of groups; a group: a list of pictures [t, near, far];
 * a player: null or [x1, y1, x2, y2, score, 51 keypoint numbers]. Output: for each group [t, near, side, armsOnly] or null.
 */
object FirstServeLabMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val mapper = ObjectMapper()
        fun person(n: JsonNode): RoughPose.Person? = if (n.isNull) null else n.map { it.floatValue() }.toFloatArray()
            .let { RoughPose.Person(it[0], it[1], it[2], it[3], it[4], it.copyOfRange(5, it.size)) }
        val out = mapper.readTree(File(args[0])).map { group ->
            val pics = group.map { RoughServeDense.Pic(it[0].asDouble(), person(it[1]), person(it[2])) }
            RoughDeepSearch.firstServe(pics, RoughServeDense::singles) { _, _ -> false }?.let { listOf(it.t, it.near, it.side, it.armsOnly) }
        }
        mapper.writeValue(File(args[1]), out)
        println("groups ${out.size}, with a serve ${out.count { it != null }}")
    }
}
