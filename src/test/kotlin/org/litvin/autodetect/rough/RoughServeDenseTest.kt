package org.litvin.autodetect.rough

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoughServeDenseTest {

    /** A standing person as in RoughServeTest: the wrist [wristUp] torso lengths above the shoulders. */
    private fun person(x1: Float, y1: Float, x2: Float, y2: Float, wristUp: Double = -1.0): RoughPose.Person {
        val kp = FloatArray(51) { 0f }
        val cx = (x1 + x2) / 2
        val h = y2 - y1
        fun set(i: Int, x: Float, y: Float) { kp[3 * i] = x; kp[3 * i + 1] = y; kp[3 * i + 2] = 0.9f }
        val sh = y1 + 0.3f * h
        val hip = y1 + 0.55f * h
        set(5, cx - 5, sh); set(6, cx + 5, sh); set(11, cx - 4, hip); set(12, cx + 4, hip)
        set(9, cx - 8, (sh - wristUp * (hip - sh)).toFloat()); set(10, cx + 8, sh + 0.1f * h)
        return RoughPose.Person(x1, y1, x2, y2, 0.8f, kp)
    }

    private fun near(up: Double, x: Float = 1100f) = person(x, 600f, x + 150f, 1060f, up)
    private fun far(up: Double, x: Float = 900f, tall: Float = 110f) = person(x, 300f, x + 40f, 300f + tall, up)

    /** Pictures 0.1 s apart from [t0] with the near and the far wrists of [nu] and [fu]. */
    private fun pics(nu: List<Double>, fu: List<Double>, t0: Double = -1.0, nearX: Float = 1100f, farX: Float = 900f) =
        nu.indices.map { RoughServeDense.Pic(t0 + it * 0.1, near(nu[it], nearX), far(fu[it], farX)) }

    @Test
    fun `the toss is the first episode of 2 or more pictures and its time is the highest wrist`() {
        val nu = listOf(-1.0, 0.8, 1.2, 0.3, -1.0, -1.0)
        val t = assertNotNull(RoughServeDense.toss(pics(nu, List(6) { -1.0 })))
        assertEquals(true, t.near)
        assertEquals(-0.8, t.t, 1e-9)
        // the episode stays on while the wrist is at least OFF (0.3 after 1.2), and a lone high picture is no episode
        assertNull(RoughServeDense.toss(pics(listOf(-1.0, 1.5, -1.0, -1.0), List(4) { -1.0 })))
        // the far end
        val f = assertNotNull(RoughServeDense.toss(pics(List(5) { -1.0 }, listOf(-1.0, 0.9, 0.95, 0.1, -1.0))))
        assertEquals(false, f.near)
        assertEquals(-0.8, f.t, 1e-9)
    }

    /** Pictures 0.25 s apart: the left and the right arm of the near and of the far player. */
    private fun arms(nearArms: List<Pair<Double, Double>>, farArms: List<Pair<Double, Double>> = nearArms.map { -1.0 to -1.0 }): List<RoughServeDense.Pic> {
        fun both(p: RoughPose.Person, right: Double): RoughPose.Person {
            val kp = p.kp.copyOf()
            kp[31] = (kp[19] - right * (kp[37] - kp[19])).toFloat()
            return RoughPose.Person(p.x1, p.y1, p.x2, p.y2, p.score, kp)
        }
        return nearArms.indices.map { RoughServeDense.Pic(it * 0.25, both(near(nearArms[it].first), nearArms[it].second), both(far(farArms[it].first), farArms[it].second)) }
    }

    @Test
    fun `two arms make an event when both go up in the time box and one of them is high`() {
        val down = -1.0 to -1.0
        // one after the other, 0.75 s apart: the time of the higher one
        val e = RoughServeDense.twoArms(arms(listOf(down, 0.4 to -1.0, down, down, -1.0 to 0.6, down)))
        assertEquals(listOf(RoughServeDense.Toss(true, 1.0)), e)
        // the far player
        assertEquals(listOf(RoughServeDense.Toss(false, 0.25)), RoughServeDense.twoArms(arms(List(3) { down }, listOf(down, 0.55 to 0.35, down))))
        // one arm only; both under 0.5; more than 1 s apart
        assertEquals(0, RoughServeDense.twoArms(arms(listOf(down, 1.2 to 0.2, 1.2 to 0.2, down))).size)
        assertEquals(0, RoughServeDense.twoArms(arms(listOf(down, 0.45 to 0.45, down))).size)
        assertEquals(0, RoughServeDense.twoArms(arms(listOf(0.6 to -1.0, down, down, down, down, -1.0 to 0.6))).size)
        // both arms up for more than 2.5 s (hands on the head)
        assertEquals(1, RoughServeDense.twoArms(arms(List(11) { 0.6 to 0.6 })).size)
        assertEquals(0, RoughServeDense.twoArms(arms(List(12) { 0.6 to 0.6 })).size)
        // both ends at the same time: not known
        val up = listOf(down, 0.6 to 0.6, down)
        assertEquals(0, RoughServeDense.twoArms(arms(up, up)).size)
        assertEquals(0, RoughServeDense.twoArms(emptyList()).size)
    }

    @Test
    fun `both ends up at the same time give no toss and a later episode of the other end does not count`() {
        assertNull(RoughServeDense.toss(pics(listOf(-1.0, 0.9, 0.9, -1.0), listOf(-1.0, -1.0, 0.9, 0.9))))
        // the near toss first, the far player lifts a hand 1 s later: near
        val nu = listOf(0.9, 0.9) + List(12) { -1.0 }
        val fu = List(10) { -1.0 } + listOf(0.9, 0.9, -1.0, -1.0)
        assertEquals(true, RoughServeDense.toss(pics(nu, fu))?.near)
    }

    @Test
    fun `a picture that is not read ends an episode`() {
        val p = pics(listOf(0.9, -1.0, 0.9, -1.0), List(4) { -1.0 }).toMutableList()
        p[1] = RoughServeDense.Pic(p[1].t, null, null)
        assertNull(RoughServeDense.toss(p))
    }

    @Test
    fun `a far wrist of another person or of a small far player does not count`() {
        // the far player is at x 900 in most pictures; a person at x 1300 lifts a hand
        val p = (0 until 8).map { i ->
            val f = if (i in 3..4) far(1.0, x = 1300f) else far(-1.0)
            RoughServeDense.Pic(i * 0.1, near(-1.0), f)
        }
        assertNull(RoughServeDense.toss(p))
        val small = (0 until 4).map { RoughServeDense.Pic(it * 0.1, near(-1.0), far(1.0, tall = 70f)) }
        assertNull(RoughServeDense.toss(small))
    }

    @Test
    fun `singles side by the diagonal up to the toss`() {
        val nu = listOf(-1.0, 0.9, 0.9, -1.0)
        // the near player right of the far player: deuce
        assertEquals(RoughServe.Serve(true, "deuce"), RoughServeDense.singles(pics(nu, List(4) { -1.0 }, nearX = 1100f, farX = 900f)))
        assertEquals(RoughServe.Serve(true, "ad"), RoughServeDense.singles(pics(nu, List(4) { -1.0 }, nearX = 700f, farX = 900f)))
        // less than SIDE_DX apart: no side
        assertEquals(RoughServe.Serve(true, null), RoughServeDense.singles(pics(nu, List(4) { -1.0 }, nearX = 850f, farX = 880f)))
        assertEquals(RoughServe.Serve(null, null), RoughServeDense.singles(pics(List(4) { -1.0 }, List(4) { -1.0 })))
    }

    @Test
    fun `doubles side from the court x of the server box`() {
        // a simple court map: x in m = (pixel x - 960) / 100, y in m = (540 - pixel y) / 40
        val toCourt = { x: Double, y: Double -> doubleArrayOf((x - 960) / 100, (540 - y) / 40) }
        // the far server at pixel x 700 (box 700..740, x center 720: -2.4 m): far and left = deuce
        val fu = listOf(-1.0, 0.9, 0.9, -1.0)
        val s = RoughServeDense.doubles(pics(List(4) { -1.0 }, fu, farX = 700f), toCourt)
        assertEquals(false, s.near)
        assertEquals("deuce", s.side)
        assertEquals(-2.4, s.spotX!!, 1e-6)
        assertEquals("ad", RoughServeDense.doubles(pics(List(4) { -1.0 }, fu, farX = 1100f), toCourt).side)
        // the near server right of the center line: deuce; on the center line: no side
        val nu = listOf(-1.0, 0.9, 0.9, -1.0)
        assertEquals("deuce", RoughServeDense.doubles(pics(nu, List(4) { -1.0 }, nearX = 1100f), toCourt).side)
        assertNull(RoughServeDense.doubles(pics(nu, List(4) { -1.0 }, nearX = 885f), toCourt).side)
    }

    @Test
    fun `the window times are the frames nearest to each tenth of a second`() {
        val frames = DoubleArray(1000) { it / 30.0 }
        val t = RoughServeDense.times(frames, 10.0)
        assertEquals(71, t.size)
        assertEquals(8.0, t.first(), 1e-9)
        assertEquals(15.0, t.last(), 1e-9)
        assertTrue(t.zip(t.drop(1)).all { (a, b) -> b > a })
        // one picture each second: no time twice
        assertContentEquals(doubleArrayOf(8.0, 9.0, 10.0, 11.0, 12.0, 13.0, 14.0, 15.0), RoughServeDense.times(DoubleArray(30) { it.toDouble() }, 10.0))
        assertEquals(0, RoughServeDense.times(frames, 100.0).size)
    }

    @Test
    fun `one anchor each second and player boxes linear between the anchors`() {
        val times = DoubleArray(21) { 9.0 + it * 0.1 }
        assertEquals(listOf(0, 10, 20), RoughServeDense.anchors(times))
        val a = person(100f, 100f, 200f, 300f)
        val b = person(200f, 100f, 300f, 300f)
        val box = assertNotNull(RoughServeDense.boxAt(5, times, mapOf(0 to a, 10 to b), 1920, 1080))
        // the middle box 150..250 x 100..300, 30 % larger
        floatArrayOf(135f, 70f, 265f, 330f).forEachIndexed { i, v -> assertEquals(v, box[i], 0.01f) }
        // after the last anchor: the box of the last anchor; inside the picture
        val edge = person(0f, 900f, 100f, 1079f)
        val e = RoughServeDense.boxAt(20, times, mapOf(10 to edge), 1920, 1080)!!
        floatArrayOf(0f, 873.15f, 115f, 1079f).forEachIndexed { i, v -> assertEquals(v, e[i], 0.01f) }
        assertNull(RoughServeDense.boxAt(3, times, emptyMap(), 1920, 1080))
    }

    // ---- replay on the saved dense people of the lab (ws/s5/a_cov, ServeDenseLabMain "crop" at 10/s) ----

    private val cov = File("D:/bananashot-lab/ws/s5/a_cov")

    private fun pics(row: JsonNode): List<RoughServeDense.Pic> {
        val t = row["t"].asDouble()
        val all = row["times"].map { it.asDouble() }.toDoubleArray()
        val keep = RoughServeDense.times(all, t).toSet()
        fun p(n: JsonNode?): RoughPose.Person? {
            if (n == null || n.size() == 0) return null
            val v = FloatArray(n.size()) { n[it].floatValue() }
            return RoughPose.Person(v[0], v[1], v[2], v[3], v[4], v.copyOfRange(5, v.size))
        }
        return all.indices.filter { all[it] in keep }.map { i ->
            val ppl = row["people"][i]
            RoughServeDense.Pic(all[i] - t, p(ppl.get(0)), p(ppl.get(1)))
        }
    }

    /**
     * The port gives the lab numbers of dense.py (10/s, -2..+5 s, "hystrun2"): the 107 lab rows 100 sure, 1 end wrong,
     * 0 sides wrong; the time of the hit (toss + 0.63 s) within 0.25 s of the label for the median row.
     */
    @Test
    fun `replay on the lab rows gives the lab reads`() {
        val dump = File(cov, "dense_lab_all.json")
        org.junit.jupiter.api.Assumptions.assumeTrue(dump.isFile, "no saved dense people")
        val m = ObjectMapper()
        val truth = m.readTree(File(cov, "labrows.json")).properties().flatMap { it.value.toList() }.associateBy { it["id"].asText() }
        var sure = 0; var endWrong = 0; var sideWrong = 0
        val err = ArrayList<Double>()
        for (row in m.readTree(dump)["rows"]) {
            val tr = truth.getValue(row["id"].asText())
            val p = pics(row)
            val s = RoughServeDense.singles(p)
            if (!s.sure) continue
            sure++
            val wantNear = tr["end"].asText() == "near"
            if (s.near != wantNear) endWrong++
            else RoughServeDense.toss(p)?.let { err.add(abs(row["t"].asDouble() + it.t + 0.63 - tr["serveT"].asDouble())) }
            if (!tr["side"].isNull && s.side != tr["side"].asText()) sideWrong++
        }
        println("DENSE LAB sure $sure of 107, end wrong $endWrong, side wrong $sideWrong, median time error ${RoughServe.median(err)}")
        assertEquals(listOf(100, 1, 0), listOf(sure, endWrong, sideWrong))
        assertTrue(RoughServe.median(err) < 0.25)
    }

    /** m1220 (E496): the second pass reads 51 of the 52 kept points with no 3-picture read (dense.py: 51 of 52). */
    @Test
    fun `replay on the m1220 rows with no read gives 51 of 52`() {
        val dump = File(cov, "dense_m1220_sub.json")
        org.junit.jupiter.api.Assumptions.assumeTrue(dump.isFile, "no saved dense people")
        val m = ObjectMapper()
        val noRead = m.readTree(File(cov, "truth_m1220.json")).filter { !it["sure"].asBoolean() }.map { it["rally"].asText() }.toSet()
        val rows = m.readTree(dump)["rows"].filter { it["id"].asText() in noRead }
        val sure = rows.count { RoughServeDense.singles(pics(it)).sure }
        println("DENSE M1220 sure $sure of ${rows.size}")
        assertEquals(52, rows.size)
        assertEquals(51, sure)
    }

    @Test
    fun `all tosses are the episodes in time order and the first one is the toss`() {
        val nu = listOf(-1.0, 0.9, 0.9, -1.0) + List(20) { -1.0 } + listOf(0.8, 1.0, -1.0)
        val fu = List(12) { -1.0 } + listOf(0.9, 0.9, -1.0) + List(12) { -1.0 }
        val p = pics(nu, fu)
        val all = RoughServeDense.tosses(p)
        assertEquals(listOf(true, false, true), all.map { it.near })
        assertEquals(RoughServeDense.toss(p), all.first())
        // both ends up at the same time: neither of the 2 episodes counts
        assertEquals(0, RoughServeDense.tosses(pics(listOf(-1.0, 0.9, 0.9, -1.0), listOf(-1.0, -1.0, 0.9, 0.9))).size)
    }

    @Test
    fun `each serve of all tosses takes its side from the pictures after the toss before`() {
        // near toss at the start with the near player right of the far player (deuce), a second near toss later with the
        // near player left (ad)
        val nu = listOf(-1.0, 0.9, 0.9, -1.0) + List(20) { -1.0 } + listOf(0.8, 1.0, -1.0)
        val fu = List(27) { -1.0 }
        val p = nu.indices.map { RoughServeDense.Pic(-1.0 + it * 0.1, near(nu[it], if (it < 10) 1100f else 700f), far(fu[it], 900f)) }
        val all = RoughServeDense.serves(p) { RoughServeDense.singles(it) }
        assertEquals(listOf(true, true), all.map { it.first.near })
        assertEquals(RoughServeDense.singles(p).side, all[0].second.side)
        assertNotEquals(all[0].second.side, all[1].second.side)
    }
}
