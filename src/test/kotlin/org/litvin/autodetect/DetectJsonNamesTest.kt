package org.litvin.autodetect

import kotlin.reflect.full.primaryConstructor
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The JSON names of a row of a result when the app writes it with [DetectJson.mapper] (the manager, 2026-12-30): Jackson
 * wrote "pBall" as "pball" (a small letter, then a capital) and read it back as null. Made-up data only.
 */
class DetectJsonNamesTest {
    private val shot = ChainShot(
        t = 10.2, near = true, how = "hit", end = "in", kmh = 120.0, court = listOf(1.0, 2.0), margin = 0.3, tLast = 10.9, tEnd = 10.8,
        serve = ChainServe(side = -1), predicted = PredictedEnd(t = 10.8, end = "in", court = listOf(1.0, 2.0), margin = 0.2, sigma = 0.1), playedOn = true,
        outMargin = 0.05, callError = 0.04,
    )
    private val rally = DetectedRally(
        start = 10.0, end = 18.0, id = "r1", kind = "rally", prob = 0.9, pNotPoint = 0.1, winner = "P1", confidence = 0.8, server = "P2",
        serveSpeedKmh = 150.0, fault = DetectedFault(t = 8.0, kind = "net", speed = 140.0, chain = ShotChain(case = "fault")), shots = 5, p1Near = true,
        view = RallyView(second = 12, picture = 3, near = listOf(0.5), far = listOf(0.4)), pBall = 0.7, pNearWins = 0.65,
        serverNear = false, endChangeBefore = true,
        lastShot = LastShot(nearWins = true, case = "old_in", t = 15.0, tRel = 0.4, toFar = true, speed = 80.0, src = 2, margin = 0.3, netZ = 1.1),
        netHit = NetHit(t = 14.0, hitterNear = true, conf = 0.6, dirConf = 0.5, serve = true),
        chain = ShotChain(case = "old_in", nearWins = true, p = 0.7, shots = listOf(shot), doubt = "late", last = 0),
        confidentLevel = 3, confident = true, serveSide = "deuce", serveSure = true, look = 1,
    )

    @Test
    fun `a row that the app writes reads back with all fields the same`() {
        val text = DetectJson.mapper.writeValueAsString(rally)
        assertEquals(rally, DetectJson.mapper.readValue(text, DetectedRally::class.java))
        val result = DetectResult(version = 2, rallies = listOf(rally))
        assertEquals(result.rallies, DetectJson.mapper.readValue(DetectJson.mapper.writeValueAsString(result), DetectResult::class.java).rallies)
    }

    @Test
    fun `each JSON name is the name of the field`() {
        fun names(value: Any): Set<String> = DetectJson.mapper.readValue(DetectJson.mapper.writeValueAsString(value), Map::class.java).keys.map { it.toString() }.toSet()
        fun fields(value: Any): Set<String> = value::class.primaryConstructor!!.parameters.map { it.name!! }.toSet()
        listOf(rally, shot, shot.serve!!, rally.lastShot!!, rally.netHit!!, rally.chain!!, shot.predicted!!, rally.fault!!, rally.view!!).forEach {
            assertEquals(fields(it), names(it), it::class.simpleName)
        }
    }

    @Test
    fun `a file with the names of before reads the values`() {
        val old = """{"start": 1.0, "end": 2.0, "pball": 0.7, "pnearWins": 0.6, "pnotPoint": 0.2, "lastShot": {"trel": 0.4}}"""
        val read = DetectJson.mapper.readValue(old, DetectedRally::class.java)
        assertEquals(listOf<Double?>(0.7, 0.6, 0.2, 0.4), listOf(read.pBall, read.pNearWins, read.pNotPoint, read.lastShot?.tRel))
    }
}
