package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Test
import org.litvin.points.PointV1
import org.litvin.scoring.Outcome
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoringEngine
import java.io.File
import kotlin.test.assertEquals

/**
 * E496 option A (the user, 2026-12-20, "Score check with the serve side"): the serve side check of the review goes past
 * up to 2 points with no winner in a row (R1), warns once for each break (R2), and names the stretch to check and the
 * points with no winner (R3).
 */
class ReviewSideBreakTest {
    private val deuce = ServeSide.DEUCE
    private val ad = ServeSide.AD

    @Test
    fun `R1 - the check goes past up to 2 points with no winner, and stops at 3 or after the last winner`() {
        // Winners at all points
        assertEquals(5, ReviewGameMarks.checkedCount(listOf(true, true, true, true, true)))
        // 2 open points with a winner after them: all checked
        assertEquals(5, ReviewGameMarks.checkedCount(listOf(true, false, false, true, true)))
        // 3 open points in a row: the check stops after them
        assertEquals(4, ReviewGameMarks.checkedCount(listOf(true, false, false, false, true, true)))
        // The end of the review: only the first open point after the last winner (its side is known)
        assertEquals(3, ReviewGameMarks.checkedCount(listOf(true, true, false, false, false)))
        assertEquals(1, ReviewGameMarks.checkedCount(listOf(false, false)))
        assertEquals(0, ReviewGameMarks.checkedCount(emptyList()))
    }

    @Test
    fun `R2 - one warning for each break, and a point that agrees ends the run`() {
        val ids = (0 until 8).map { "p$it" }
        // The score expects deuce, ad, deuce...; the video shows one side less from p3 on (a missing point), then agrees
        // again from p6 (a second error that puts the count back)
        val sides = ids.mapIndexed { i, id -> id to if (i % 2 == 0) deuce else ad }.toMap()
        val shown = listOf(deuce, ad, deuce, deuce, ad, deuce, deuce, ad)
        val seen = ids.zip(shown).associate { (id, side) -> id to ReviewGameMarks.Seen(true, side) }
        val places = ids.associateWith { ReviewGameMarks.Place(0) }
        val breaks = ReviewGameMarks.sideBreaks(ids, seen, sides, places, ids.toSet())
        assertEquals(setOf("p3"), breaks.keys, "p4 and p5 disagree for the same reason: no warning")
        assertEquals("p3", breaks.getValue("p3").from, "p2 agreed, so the stretch is p3 only")

        // A second break after a point that agrees again gets its own warning
        val again = seen + ("p7" to ReviewGameMarks.Seen(true, deuce))
        assertEquals(setOf("p3", "p7"), ReviewGameMarks.sideBreaks(ids, again, sides, places, ids.toSet()).keys)
    }

    @Test
    fun `R3 - the stretch starts after the last sure point that agreed, and names the points with no winner of the game`() {
        val ids = (0 until 7).map { "p$it" }
        val sides = ids.mapIndexed { i, id -> id to if (i % 2 == 0) deuce else ad }.toMap()
        // Sure reads at p1 (agrees) and p5 (does not); p2-p4 have no sure read
        val seen = mapOf("p1" to ReviewGameMarks.Seen(true, ad), "p5" to ReviewGameMarks.Seen(true, deuce))
        // p0-p6 are one game; p0 and p3 have no winner
        val places = ids.associateWith { ReviewGameMarks.Place(0) }
        val decided = ids.toSet() - "p0" - "p3"
        val breaks = ReviewGameMarks.sideBreaks(ids, seen, sides, places, decided)
        assertEquals(mapOf("p5" to ReviewGameMarks.SideBreak("p2", listOf("p0", "p3"))), breaks)
        // A point with no winner in another game before the stretch is not named
        val twoGames = ids.associateWith { ReviewGameMarks.Place(if (it == "p0") 0 else 1) }
        assertEquals(listOf("p3"), ReviewGameMarks.sideBreaks(ids, seen, sides, twoGames, decided).getValue("p5").noWinner)
        // No sure point agreed before: the stretch starts at the first checked point
        val first = mapOf("p5" to ReviewGameMarks.Seen(true, deuce))
        assertEquals("p0", ReviewGameMarks.sideBreaks(ids, first, sides, places, decided).getValue("p5").from)
        // A point with no known side (a deciding point) is not checked and does not end a run
        assertEquals(emptyMap(), ReviewGameMarks.sideBreaks(ids, seen, sides - "p5", places, decided))
    }

    @Test
    fun `a tie-break uses its own count, so a missing tie-break point gives one warning`() {
        // 6-6 in games (each game won 4-0 by its server), then a tie-break of 7-0
        val winners = (0 until 12).flatMap { game -> List(4) { if (game % 2 == 0) Outcome.P1 else Outcome.P2 } } + List(7) { Outcome.P1 }
        val points = winners.indices.map { PointV1(id = "p$it", startMs = it * 20_000, endMs = it * 20_000 + 10_000) }
        val timeline = ScoringEngine.timeline(points, points.zip(winners).associate { (p, w) -> p.id to w })
        val ids = points.map { it.id }
        val places = ReviewGameMarks.places(ids, timeline)
        val sides = ids.indices.associate { i -> ids[i] to scoreSide(timeline, i) }
        assertEquals(0, places.getValue("p48").tiebreakPoint)
        assertEquals(listOf(deuce, ad, deuce, ad), (48..51).map { sides.getValue("p$it") }, "The tie-break count starts at 0")
        // The video: the tie-break points shifted by one from p50 on (the score misses a point before p50)
        val seen = (44 until ids.size).associate { i ->
            val score = sides.getValue(ids[i])!!
            ids[i] to ReviewGameMarks.Seen(true, if (i >= 50) (if (score == deuce) ad else deuce) else score)
        }
        val breaks = ReviewGameMarks.sideBreaks(ids, seen, sides, places, ids.toSet())
        assertEquals(mapOf("p50" to ReviewGameMarks.SideBreak("p50", emptyList())), breaks)
    }

    @Test
    fun `m1220 replay - 98 sure sides checked and one warning at #124 with the stretch #122 to #124`() {
        val dir = File(javaClass.getResource("/detect/m1220-serve/score.json")!!.toURI()).parentFile
        val score = ScoreIO.read(File(dir, "score.json").absolutePath)
        val rows = File(dir, "points.txt").readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split(' ') }
        val ids = rows.map { it[0] }
        val points = ids.mapIndexed { i, id -> PointV1(id = id, startMs = i * 20_000, endMs = i * 20_000 + 10_000) }
        val timeline = ScoringEngine.timeline(points, score.outcomes, score.rules.normalized(), score.manualMarks(), score.serverMarks)
        val places = ReviewGameMarks.places(ids, timeline)
        val decided = ids.filter { it in score.outcomes }.toSet()
        val checked = ids.take(ReviewGameMarks.checkedCount(ids.map { it in decided }))
        val sides = ids.indices.associate { i -> ids[i] to scoreSide(timeline, i) }
        val seen = rows.filter { it[1] != "-" }.associate { it[0] to ReviewGameMarks.Seen(true, ServeSide.of(it[1])!!) }

        assertEquals(listOf("p119", "p120"), ids.filter { it !in decided })
        assertEquals(98, checked.count { it in seen && sides[it] != null }, "All 98 sure sides are checked (75 before E496)")
        val breaks = ReviewGameMarks.sideBreaks(checked, seen, sides, places, decided)
        assertEquals(mapOf("p124" to ReviewGameMarks.SideBreak("p122", listOf("p119", "p120"))), breaks)
    }

    /** The side of the score before the point at [index], as PointsScoring.serveSideOf. */
    private fun scoreSide(timeline: ScoringEngine.Timeline, index: Int): ServeSide? {
        val before = timeline.stateBefore(index)
        if (before.matchEnded) return null
        return ServeSide.afterPoints(before.p1Pts + before.p2Pts)
    }
}
