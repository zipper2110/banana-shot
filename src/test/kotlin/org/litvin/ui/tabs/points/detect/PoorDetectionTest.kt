package org.litvin.ui.tabs.points.detect

import org.litvin.points.AutoMarkV1
import org.litvin.points.PointV1
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PoorDetectionTest {
    /** A tally with [declined] declined, [back] brought back and [added] added points; [kept] detected points stay. */
    private fun tally(kept: Int, declined: Int, back: Int = 0, added: Int = 0) =
        ReviewTally(detected = kept + declined, kept = kept, back = back, added = added, moved = 0, serveReads = 0, serveMatched = 0)

    @Test
    fun `before the review - under 30 points for each hour of the range, and no check for a range under 20 min`() {
        assertEquals(30.0, PoorDetection.MIN_POINTS_PER_HOUR)
        assertEquals(1200, PoorDetection.MIN_RANGE_S)
        // 1 h: 29 points are poor, 30 are not
        assertEquals(PoorDetection.Facts(PoorDetection.Moment.DETECTED, 29, 3600), PoorDetection.detected(29, 3600))
        assertNull(PoorDetection.detected(30, 3600))
        // 1 h 35 min: the limit is 47.5 points
        assertNotNull(PoorDetection.detected(47, 5700))
        assertNull(PoorDetection.detected(48, 5700))
        // 20 min: the limit is 10 points; 19 min 59 s: no check, also with no point (a 5 min clip never fires)
        assertNotNull(PoorDetection.detected(9, 1200))
        assertNull(PoorDetection.detected(10, 1200))
        assertNull(PoorDetection.detected(0, 1199))
        assertNull(PoorDetection.detected(0, 300))
        assertNotNull(PoorDetection.detected(0, 1200))
    }

    @Test
    fun `after the review - the repair share 0_25 is good and 0_26 is poor, and moved bounds do not count`() {
        assertEquals(26, PoorDetection.REPAIR_PERCENT)
        // 100 final points: 20 declined + 5 added = 0.25; 20 declined + 6 added = 0.26
        assertNull(PoorDetection.reviewed(tally(kept = 95, declined = 20, added = 5), 3600))
        val poor = PoorDetection.reviewed(tally(kept = 94, declined = 20, added = 6), 3600)
        assertEquals(PoorDetection.Facts(PoorDetection.Moment.REVIEWED, 100, 3600, detected = 114, declined = 20, back = 0, added = 6, kept = 94), poor)
        // The points brought back count as repairs: 10 declined + 16 back = 0.26
        assertNotNull(PoorDetection.reviewed(tally(kept = 84, declined = 10, back = 16), 3600))
        // Moved starts and ends: all 100 kept points moved, no other repair: good
        assertNull(PoorDetection.reviewed(ReviewTally(100, 100, 0, 0, moved = 100, serveReads = 0, serveMatched = 0), 3600))
    }

    @Test
    fun `zero final points - poor when the user deleted detected points, and nothing to judge with no review item`() {
        // All 12 detected points deleted, none added: no division, the result is poor
        assertEquals(
            PoorDetection.Facts(PoorDetection.Moment.REVIEWED, 0, 600, detected = 12, declined = 12),
            PoorDetection.reviewed(tally(kept = 0, declined = 12), 600),
        )
        assertNull(PoorDetection.reviewed(tally(kept = 0, declined = 0), 600))
        assertNull(PoorDetection.leftEarly(tally(kept = 0, declined = 0), tally(kept = 0, declined = 0), 600))
    }

    @Test
    fun `left early - the rule on the checked part only from 30 items and 20 percent of the review`() {
        assertEquals(20, PoorDetection.EARLY_PERCENT)
        assertEquals(30, PoorDetection.EARLY_MIN_ITEMS)
        val all = tally(kept = 180, declined = 20)                                  // 200 review items
        // The checked parts are poor (share over 0.26): 38 items = 19 %: no; 40 items = 20 %: yes
        assertNull(PoorDetection.leftEarly(tally(kept = 28, declined = 10), all, 3600))
        val poor = PoorDetection.leftEarly(tally(kept = 30, declined = 10), all, 3600)
        assertEquals(PoorDetection.Moment.LEFT, poor?.moment)
        assertEquals(30, poor?.points)
        // 100 items in all (30 % is checked): 29 items: no; 30 items: yes
        val small = tally(kept = 90, declined = 10)
        assertNull(PoorDetection.leftEarly(tally(kept = 21, declined = 8), small, 3600))
        assertNotNull(PoorDetection.leftEarly(tally(kept = 22, declined = 8), small, 3600))
        // A good checked part: no
        assertNull(PoorDetection.leftEarly(tally(kept = 40, declined = 5), small, 3600))
    }

    @Test
    fun `the checked part ends at the first open detected point, and a deleted point counts by its first bounds`() {
        fun point(id: String, s: Int, checked: Boolean?) =
            PointV1(id = id, startMs = s * 1000, endMs = s * 1000 + 8000, auto = checked?.let { AutoMarkV1(checked = it) })
        val now = listOf(
            point("a", 10, true), point("b", 30, true), point("h", 40, null),           // h: added by hand
            point("c", 50, false), point("d", 70, true),
        )
        assertEquals(50_000, PoorDetection.checkedPartEnd(now))
        assertEquals(Int.MAX_VALUE, PoorDetection.checkedPartEnd(now.map { it.copy(auto = it.auto?.copy(checked = true)) }))
        assertNull(PoorDetection.checkedPartEnd(emptyList()))
        // Detected: a, b, c, d, and x (deleted, at 20 s) and y (deleted, at 90 s)
        val bounds = mapOf("x" to listOf(20_000, 28_000), "y" to listOf(90_000, 98_000))
        val part = PoorDetection.checkedPart(50_000, listOf("a", "b", "c", "d", "x", "y"), emptySet(), emptySet(), bounds, now)
        assertEquals(3, part.detected)                                                // a, b, x
        assertEquals(2, part.kept)
        assertEquals(1, part.added)                                                   // h
        assertEquals(3, part.final)
    }

    @Test
    fun `the window asks at most once for each run, over all moments, never for an old run or in label mode`() {
        val dir = Files.createTempDirectory("poor-detection").toFile()
        val before = PoorDetectionAsk.open
        val asked = ArrayList<PoorDetection.Facts>()
        try {
            PoorDetectionAsk.open = { asked += it; true }
            val poorReview = tally(kept = 70, declined = 30)
            // A run of an older version: no record, no question
            PoorDetectionAsk.reviewClosed(dir, "import-1.json", true, poorReview, { null }, labelMode = false)
            assertTrue(asked.isEmpty())
            // A run that is not poor at the first moment: the record, and the question at the end of the review
            PoorDetectionAsk.detected(dir, "import-2.json", points = 100, rangeSeconds = 3600, labelMode = false)
            assertTrue(asked.isEmpty())
            assertFalse(PoorDetectionAsk.asked(dir, "import-2.json"))
            PoorDetectionAsk.reviewClosed(dir, "import-2.json", true, poorReview, { null }, labelMode = false)
            assertEquals(listOf(PoorDetection.Moment.REVIEWED), asked.map { it.moment })
            assertEquals(3600, asked.single().rangeSeconds)
            assertTrue(PoorDetectionAsk.asked(dir, "import-2.json"))
            // Again (also after a new start of the app: the record is a file): no second question
            PoorDetectionAsk.reviewClosed(dir, "import-2.json", true, poorReview, { null }, labelMode = false)
            PoorDetectionAsk.reviewClosed(dir, "import-2.json", false, poorReview, { poorReview }, labelMode = false)
            assertEquals(1, asked.size)
            // A poor run at the first moment: the question there, and not again when the user leaves the review
            PoorDetectionAsk.detected(dir, "import-3.json", points = 5, rangeSeconds = 3600, labelMode = false)
            assertEquals(PoorDetection.Moment.DETECTED, asked.last().moment)
            PoorDetectionAsk.reviewClosed(dir, "import-3.json", false, poorReview, { poorReview }, labelMode = false)
            assertEquals(2, asked.size)
            assertFalse(PoorDetectionAsk.asked(dir, "import-2.json"))                  // the record is of the newest run
            // The user leaves the review of a new run early with a poor checked part
            PoorDetectionAsk.detected(dir, "import-4.json", points = 100, rangeSeconds = 3600, labelMode = false)
            PoorDetectionAsk.reviewClosed(dir, "import-4.json", false, tally(kept = 180, declined = 20), { tally(kept = 30, declined = 10) }, labelMode = false)
            assertEquals(PoorDetection.Moment.LEFT, asked.last().moment)
            // Label mode: no question and no record
            PoorDetectionAsk.detected(dir, "import-5.json", points = 0, rangeSeconds = 3600, labelMode = true)
            assertEquals(3, asked.size)
            assertEquals("import-4.json", PoorDetectionRecord.read(dir)?.importFile)
            PoorDetectionAsk.reviewClosed(dir, "import-4.json", true, poorReview, { null }, labelMode = true)
            assertEquals(3, asked.size)
            // The stand-in shows nothing: no "asked", so the rating dialog stays as before
            PoorDetectionAsk.open = before
            PoorDetectionAsk.detected(dir, "import-6.json", points = 0, rangeSeconds = 3600, labelMode = false)
            assertFalse(PoorDetectionAsk.asked(dir, "import-6.json"))
        } finally {
            PoorDetectionAsk.open = before
            dir.deleteRecursively()
        }
    }
}
