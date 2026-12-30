package org.litvin.autodetect

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The JSON names of a shot chain: the app writes and reads "tEnd" and "tLast", and reads the old "tend" and "tlast". */
class ChainJsonTest {
    private val chain = ShotChain(
        case = "net_hi", nearWins = false, p = 0.97,
        shots = listOf(
            ChainShot(t = 744.059, near = true, how = "first", end = "in", kmh = 130.0, court = listOf(-0.5, 5.2), tLast = 745.1, tEnd = 744.9),
            ChainShot(t = 745.3, near = false, how = "hit", end = "none", tLast = 746.0, predicted = PredictedEnd(t = 746.4, end = "out", court = listOf(1.0, -12.5))),
        ),
    )

    @Test
    fun `a chain that the app writes reads back the same`() {
        val json = DetectJson.mapper.writeValueAsString(chain)
        assertTrue("\"tEnd\"" in json && "\"tLast\"" in json, json)
        assertTrue("\"tend\"" !in json && "\"tlast\"" !in json, json)
        assertEquals(chain, DetectJson.mapper.readValue(json, ShotChain::class.java))
    }

    @Test
    fun `a shot with the old names tend and tlast keeps its times`() {
        val shot = DetectJson.mapper.readValue("""{"t": 1.0, "end": "in", "tend": 1.7, "tlast": 1.9}""", ChainShot::class.java)
        assertEquals(1.7, shot.tEnd)
        assertEquals(1.9, shot.tLast)
    }

    @Test
    fun `a shot of the detection file keeps its times`() {
        val shot = DetectJson.mapper.readValue("""{"t": 1.0, "end": "in", "tEnd": 1.7, "tLast": 1.9}""", ChainShot::class.java)
        assertEquals(1.7, shot.tEnd)
        assertEquals(1.9, shot.tLast)
    }
}
