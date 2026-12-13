package org.litvin.autodetect

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The contract between the lab script and the app on real output (chain-inventory G14, journal E56). The fixture
 * comes from `detect.py` on `m1020_sample.mp4` (3 min): `result.json` and `overlay.json` of the run with code
 * c524c1b9 (`overlay.json` keeps only the first 4 items of each list), and the "@" lines of the first run with code
 * 9f0c87b4 (each stage starts) and of the run with c524c1b9 ("@overlay", "@result"). When `detect.py` changes the
 * format, make the fixture again (see E56) and update this test.
 */
/** A197: the lab part of DetectFixtureTest (lab files only; the release tree has no such file). */
class DetectFixtureLabTest {
    private fun fixture(name: String): File = File(javaClass.getResource("/autodetect/m1020_sample/$name")!!.toURI())

    /** The stage names of the script that are not a [DetectStage]: the app counts them in the stage before them. */
    private val subStages = setOf("court2")

    @Test
    fun `the overlay of the lab script reads`() {
        val overlay = DetectOverlayData.read(fixture("overlay.json"))
        assertTrue(overlay.court.isNotEmpty() && overlay.court.all { it.lines.isNotEmpty() && it.t1 > it.t0 })
        assertTrue(overlay.flights.isNotEmpty() && overlay.flights.all { it.t1 >= it.t0 })
        assertTrue(overlay.events.isNotEmpty() && overlay.events.all { it.kind.isNotEmpty() })
        assertTrue(overlay.ball.all { it.size == 3 })
        assertTrue(overlay.poses.all { it.size == 1 + 2 * 17 })
    }
}
