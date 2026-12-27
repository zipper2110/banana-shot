package org.litvin.autodetect.rough

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoughServeTest {

    /**
     * A standing person: the box x1..x2, y1..y2; the shoulders at 30 % of the height, the hips at 55 %; the wrists at
     * [wristUp] torso lengths above the shoulders (0: at the shoulders).
     */
    private fun person(x1: Float, y1: Float, x2: Float, y2: Float, wristUp: Double = -1.0, score: Float = 0.8f): RoughPose.Person {
        val kp = FloatArray(51) { 0f }
        val cx = (x1 + x2) / 2
        val h = y2 - y1
        fun set(i: Int, x: Float, y: Float) { kp[3 * i] = x; kp[3 * i + 1] = y; kp[3 * i + 2] = 0.9f }
        val sh = y1 + 0.3f * h
        val hip = y1 + 0.55f * h
        set(5, cx - 5, sh); set(6, cx + 5, sh); set(11, cx - 4, hip); set(12, cx + 4, hip)
        val wy = (sh - wristUp * (hip - sh)).toFloat()
        set(9, cx - 8, wy); set(10, cx + 8, sh + 0.1f * h)
        return RoughPose.Person(x1, y1, x2, y2, score, kp)
    }

    @Test
    fun `wrist up is in torso lengths above the shoulders`() {
        assertEquals(1.0, RoughServe.wristUp(person(0f, 0f, 100f, 400f, wristUp = 1.0)), 0.02)
        val hidden = person(0f, 0f, 100f, 400f).let { p -> RoughPose.Person(p.x1, p.y1, p.x2, p.y2, p.score, p.kp.copyOf().also { it[3 * 11 + 2] = 0.1f }) }
        assertTrue(RoughServe.wristUp(hidden).isNaN())
    }

    @Test
    fun `near and far player of a singles picture`() {
        val near = person(1100f, 600f, 1250f, 1060f)
        val far = person(900f, 300f, 940f, 400f)
        val side = person(1800f, 300f, 1840f, 400f)
        val (n, f) = RoughServe.nearFar(listOf(side, far, near), 1920, 1080)
        assertEquals(near, n)
        assertEquals(far, f)
        assertEquals(null to null, RoughServe.nearFar(listOf(person(100f, 900f, 150f, 1000f)), 1920, 1080))
    }

    @Test
    fun `singles end from the raised wrist and side from the diagonal`() {
        fun frames(nearUp: Double, farUp: Double, nearX: Float) = RoughServe.WINDOW.map { ds ->
            RoughServe.Frame(ds, listOf(person(nearX, 600f, nearX + 150f, 1060f, if (ds == 1) nearUp else -1.0),
                person(900f, 300f, 940f, 400f, if (ds == 1) farUp else -1.0)))
        }
        assertEquals(RoughServe.Serve(true, "deuce"), RoughServe.singles(frames(1.0, -1.0, 1100f), 1920, 1080))
        assertEquals(RoughServe.Serve(true, "ad"), RoughServe.singles(frames(1.0, -1.0, 600f), 1920, 1080))
        // a far server: the near player (the receiver) stands left of the far player, so the serve is from the ad side
        assertEquals(RoughServe.Serve(false, "ad"), RoughServe.singles(frames(-1.0, 1.2, 600f), 1920, 1080))
        // no raised wrist: nothing known; the near and far player at the same x: no side
        assertEquals(RoughServe.Serve(null, null), RoughServe.singles(frames(0.2, 0.1, 1100f), 1920, 1080))
        assertNull(RoughServe.singles(frames(1.0, -1.0, 850f), 1920, 1080).side)
    }

    /**
     * The broadcast video of the user's run (2026-12-17, rows 1800 s and 3523 s, pixels of the 1920 frame): both rows
     * said "far server" and both were near serves. The far wrist does not count for another person far from the far
     * player of the row ([RoughServe.FAR_TRACK_PX]) or for a far box under [RoughServe.FAR_MIN_PX].
     */
    @Test
    fun `a far wrist of another person or of a small far player gives no far server`() {
        fun near(up: Double) = person(1070f, 380f, 1210f, 740f, up)
        // 1800 s: the near toss is after the window (+0.43); at a the far player is under the score limit and a ball kid
        // at the back fence (x 406) is the far pick with a noise wrist of +0.70 (90 px here, so only the x check stops it)
        val kid = listOf(
            RoughServe.Frame(-1, listOf(near(-0.77), person(790f, 228f, 860f, 298f, -0.78))),
            RoughServe.Frame(0, listOf(near(-0.72), person(390f, 194f, 422f, 284f, 0.70))),
            RoughServe.Frame(1, listOf(near(0.43), person(800f, 219f, 876f, 296f, -0.80))),
        )
        assertEquals(RoughServe.Serve(null, null), RoughServe.singles(kid, 1920, 1080))
        // 3523 s: the row starts after the serve; the far player (75 px) swings for the return
        val small = listOf(
            RoughServe.Frame(0, listOf(near(-0.37), person(1143f, 220f, 1183f, 295f, 0.65))),
            RoughServe.Frame(1, listOf(near(-0.67), person(1148f, 218f, 1188f, 298f, -0.92))),
        )
        assertEquals(RoughServe.Serve(null, null), RoughServe.singles(small, 1920, 1080))
        // the same far player at the size of the lab far servers (89 px and more) still gives a far server
        val big = small.map { f -> RoughServe.Frame(f.ds, listOf(f.people[0], f.people[1].let { p -> person(p.x1, p.y2 - 95f, p.x2, p.y2, RoughServe.wristUp(p)) })) }
        assertEquals(false, RoughServe.singles(big, 1920, 1080).near)
    }

    @Test
    fun `doubles server x from the court`() {
        // a picture that is the court itself: the feet at (1000 + 100 x, 1500 + 100 y) px for the court point (x, y) m
        val toCourt = { px: Double, py: Double -> doubleArrayOf((px - 1000) / 100, (py - 1500) / 100) }
        fun at(x: Double, y: Double, up: Double = -1.0): RoughPose.Person {
            val fx = (1000 + 100 * x).toFloat()
            val fy = (1500 + 100 * y).toFloat()
            return person(fx - 20, fy - 180, fx + 20, fy, up)
        }
        // the near server at x 1 m (deuce), a static person behind the near baseline, the receiver and a net player
        val frames = RoughServe.WINDOW.map { ds ->
            RoughServe.Frame(ds, listOf(at(1.0, -12.0, if (ds == 0) 1.0 else -1.0), at(-4.8, -13.0), at(-2.0, 11.8), at(2.0, 5.0)))
        }
        val s = RoughServe.doubles(frames, toCourt)
        assertEquals(true, s.near)
        assertEquals("deuce", s.side)
        assertEquals(1.0, s.spotX!!, 0.05)
        // the far server at x 1 m stands on the ad side (deuce is x < 0 for the far end)
        val far = RoughServe.WINDOW.map { ds -> RoughServe.Frame(ds, listOf(at(1.0, 11.9, if (ds == 1) 1.0 else -1.0), at(-2.0, -12.0))) }
        assertEquals(RoughServe.Serve(false, "ad", 1.0), RoughServe.doubles(far, toCourt))
        // no person 9 m or more from the net raises a wrist: nothing known
        val none = RoughServe.WINDOW.map { ds -> RoughServe.Frame(ds, listOf(at(1.0, 5.0, 1.0), at(-2.0, -12.0))) }
        assertEquals(RoughServe.Serve(null, null), RoughServe.doubles(none, toCourt))
    }

    /**
     * The user's Set 2 (2026-12-18): the 3 pictures of a row often miss the top of the toss, so the server's wrist is low
     * (0.27 to 0.43). Doubles take a wrist from [RoughServe.DOUBLES_UP] on when it is [RoughServe.DOUBLES_MARGIN] above
     * the highest wrist at the other end (the receiver). Singles keep [RoughServe.UP].
     */
    @Test
    fun `doubles take a low server wrist that is clearly above the other end`() {
        val toCourt = { px: Double, py: Double -> doubleArrayOf((px - 1000) / 100, (py - 1500) / 100) }
        fun at(x: Double, y: Double, up: Double = -1.0): RoughPose.Person {
            val fx = (1000 + 100 * x).toFloat()
            val fy = (1500 + 100 * y).toFloat()
            return person(fx - 20, fy - 180, fx + 20, fy, up)
        }
        // the near server at x 1 m raises the wrist to 0.3 at a; the far receiver stays at -0.8
        fun row(serverUp: Double, receiverUp: Double) = RoughServe.WINDOW.map { ds ->
            RoughServe.Frame(ds, listOf(at(1.0, -12.0, if (ds == 0) serverUp else -1.0), at(-2.0, 11.8, if (ds == 0) receiverUp else -0.8), at(2.0, 5.0)))
        }
        assertEquals(RoughServe.Serve(true, "deuce", 1.0), RoughServe.doubles(row(0.3, -0.8), toCourt))
        assertEquals(RoughServe.Serve(true, "deuce", 1.0), RoughServe.doubles(row(RoughServe.DOUBLES_UP + 0.01, -0.8), toCourt))
        // under the doubles limit: nothing known
        assertEquals(RoughServe.Serve(null, null), RoughServe.doubles(row(0.1, -0.8), toCourt))
        // the receiver's wrist is near the server's (0.3 against 0.0, less than the margin): nothing known
        assertEquals(RoughServe.Serve(null, null), RoughServe.doubles(row(0.3, 0.0), toCourt))
        // a high wrist with the margin over the receiver still wins
        assertEquals(RoughServe.Serve(true, "deuce", 1.0), RoughServe.doubles(row(1.0, 0.4), toCourt))
        // singles keep the limit 0.5: the same low wrist gives nothing
        val singles = RoughServe.WINDOW.map { ds ->
            RoughServe.Frame(ds, listOf(person(1100f, 600f, 1250f, 1060f, if (ds == 0) 0.3 else -1.0), person(900f, 300f, 940f, 400f)))
        }
        assertEquals(RoughServe.Serve(null, null), RoughServe.singles(singles, 1920, 1080))
    }

    @Test
    fun `fault rule removes the earlier row of a same-side pair`() {
        val a = RoughServe.Serve(true, "deuce", 1.0)
        val b = RoughServe.Serve(true, "ad", -1.0)
        val starts = doubleArrayOf(0.0, 20.0, 40.0, 100.0)
        val ends = doubleArrayOf(8.0, 30.0, 50.0, 110.0)
        assertEquals(setOf(0), RoughServe.faultRows(starts, ends, listOf(a, a, b, b), sameSpot = false))
        // the next row starts more than 15 s after: no removal
        assertEquals(emptySet(), RoughServe.faultRows(doubleArrayOf(0.0, 24.0), doubleArrayOf(8.0, 30.0), listOf(a, a), false))
        // doubles: the two servers 2 m apart are not the same server
        assertEquals(emptySet(), RoughServe.faultRows(starts, ends, listOf(a, a.copy(spotX = 3.0), b, b), sameSpot = true))
        assertEquals(setOf(0), RoughServe.faultRows(starts, ends, listOf(a, a.copy(spotX = 1.6), b, b), sameSpot = true))
        // a row that is not sure does not count
        assertEquals(emptySet(), RoughServe.faultRows(starts, ends, listOf(a, a.copy(side = null), b, b.copy(near = null)), false))
    }

    @Test
    fun `court map of the 4 corners`() {
        val corners = listOf(doubleArrayOf(300.0, 1000.0), doubleArrayOf(1620.0, 1000.0), doubleArrayOf(1300.0, 300.0), doubleArrayOf(620.0, 300.0))
        val m = RoughServe.courtMap(corners, RoughServe.DOUBLES_CORNERS)
        val nl = m(300.0, 1000.0)
        assertEquals(-5.485, nl[0], 1e-6)
        assertEquals(-11.885, nl[1], 1e-6)
        val fr = m(1300.0, 300.0)
        assertEquals(5.485, fr[0], 1e-6)
        assertEquals(11.885, fr[1], 1e-6)
        val mid = m(960.0, 650.0)
        assertTrue(abs(mid[0]) < 0.01)
        // the service corners: the same map from the 4 points that the doubles map gives for them
        val toPixel = RoughServe.courtMap(RoughServe.DOUBLES_CORNERS, corners)
        val inv = RoughServe.SERVICE_CORNERS.map { c -> toPixel(c[0], c[1]) }
        assertEquals(553.1985, inv[0][0], 1e-3)
        assertEquals(742.394, inv[0][1], 1e-3)
        val m2 = RoughServe.courtMap(inv, RoughServe.SERVICE_CORNERS)
        val p = m2(700.0, 800.0)
        val q = m(700.0, 800.0)
        assertEquals(q[0], p[0], 1e-6)
        assertEquals(q[1], p[1], 1e-6)
    }

    @Test
    fun `the doubles vote counts the rows with 2 or more far people at the row start`() {
        // E493, m1001 point 10 (a far ad serve): the near player, the far net player and the far server
        val near = person(160f, 427f, 726f, 993f)
        val farNet = person(870f, 73f, 952f, 225f)
        val farServer = person(1360f, 2f, 1420f, 107f)
        val size = 1920 to 1080
        assertEquals(1.0, RoughServe.doublesShare(listOf(listOf(near, farNet, farServer) to size)))
        // singles: one far player; a row with no near player counts as no
        assertEquals(0.0, RoughServe.doublesShare(listOf(listOf(near, farNet) to size, listOf(farNet, farServer) to size)))
        val share = RoughServe.doublesShare(List(4) { listOf(near, farNet, farServer) to size } + List(4) { listOf(near, farServer) to size })
        assertEquals(0.5, share)
        assertTrue(share >= RoughServe.DOUBLES_SHARE)
        assertEquals(0.0, RoughServe.doublesShare(emptyList()))
        assertEquals("doubles", RoughServe.seenFormat(0.5, RoughServe.MIN_VOTE_ROWS))
        assertEquals("singles", RoughServe.seenFormat(0.18, 200))
        assertNull(RoughServe.seenFormat(1.0, RoughServe.MIN_VOTE_ROWS - 1))
    }

    // ---- the saved people of the app serve step on the lab rows (E473 port, a_poseapp) ----

    private val poseApp = java.io.File("D:/bananashot-lab/ws/s5/a_poseapp")
    private val userTruth = java.io.File("D:/bananashot-lab/ws/s5/a_far/truth_m1001_user.json")

    /** The rows of a saved run: the start, the frames of the seconds a - 1, a, a + 1, and the saved court (or null). */
    private class SavedRow(val start: Double, val frames: List<RoughServe.Frame>, val court: DoubleArray?)

    private fun saved(m: String): List<SavedRow> {
        val json = com.fasterxml.jackson.databind.ObjectMapper().readTree(java.io.File(poseApp, "app_$m.json"))
        val times = json["pictureTimes"].properties().associate { it.key.toInt() to it.value.asDouble() }
        fun peopleAt(s: Int): List<RoughPose.Person>? {
            val k = times.minByOrNull { abs(it.value - (s + 0.5)) }?.takeIf { abs(it.value - (s + 0.5)) <= 1.0 }?.key ?: return null
            return json["people"][k.toString()].map { p ->
                val v = FloatArray(p.size()) { p[it].floatValue() }
                RoughPose.Person(v[0], v[1], v[2], v[3], v[4], v.copyOfRange(5, v.size))
            }
        }
        return json["rows"].map { r ->
            val a = Math.round(r["start"].asDouble()).toInt()
            val frames = RoughServe.WINDOW.toList().mapNotNull { ds -> peopleAt(a + ds)?.let { RoughServe.Frame(ds, it) } }
            val court = r["court"]?.takeIf { it.isArray }?.let { c -> DoubleArray(c.size()) { c[it].asDouble() } }
            SavedRow(r["start"].asDouble(), frames, court)
        }
    }

    private fun share(rows: List<SavedRow>) =
        RoughServe.doublesShare(rows.map { r -> r.frames.firstOrNull { it.ds == 0 }?.people.orEmpty() to (1920 to 1080) })

    @Test
    fun `the vote says doubles for m1001 and m1016 and singles for m1116 on the saved people`() {
        org.junit.jupiter.api.Assumptions.assumeTrue(java.io.File(poseApp, "app_m1001.json").isFile, "no saved app people")
        val dbl1 = share(saved("m1001"))
        val dbl2 = share(saved("m1016"))
        val sgl = share(saved("m1116"))
        println("VOTE m1001 $dbl1, m1016 $dbl2, m1116 $sgl")
        assertEquals(listOf("doubles", "doubles", "singles"), listOf(dbl1, dbl2, sgl).map { RoughServe.seenFormat(it, 200) })
    }

    /**
     * E493, the user range of m1001 (a doubles match): the rule follows the format of the settings. Singles (the user
     * run, no team names): the far sides mostly wrong. Doubles (the saved court of each row): the right side of each
     * row that has one, on more rows. The people show doubles in both cases. The truth: the score replay
     * (truth_m1001_user.json).
     */
    @Test
    fun `on the user range of m1001 a doubles setting gives the right sides and a singles setting the old ones`() {
        org.junit.jupiter.api.Assumptions.assumeTrue(java.io.File(poseApp, "app_m1001.json").isFile && userTruth.isFile, "no saved app people")
        val truth = com.fasterxml.jackson.databind.ObjectMapper().readTree(userTruth)["side"]
        val rows = saved("m1001").filter { it.start in 3074.8..6897.2 }
        assertTrue(share(rows) >= RoughServe.DOUBLES_SHARE)
        var singlesOk = 0; var singlesN = 0; var farOk = 0; var farN = 0; var doublesOk = 0; var doublesN = 0; var withTruth = 0
        for (r in rows) {
            val want = truth[Math.round(r.start).toInt().toString()]?.asText() ?: continue
            withTruth++
            val s = RoughServe.singles(r.frames, 1920, 1080)
            if (s.side != null) {
                singlesN++; if (s.side == want) singlesOk++
                if (s.near == false) { farN++; if (s.side == want) farOk++ }
            }
            val c = r.court ?: continue
            val toCourt = RoughServe.courtMap(
                listOf(doubleArrayOf(c[0], c[1]), doubleArrayOf(c[2], c[3]), doubleArrayOf(c[6], c[7]), doubleArrayOf(c[4], c[5])),
                RoughServe.SERVICE_CORNERS)
            val d = RoughServe.doubles(r.frames, toCourt)
            if (d.side != null) { doublesN++; if (d.side == want) doublesOk++ }
        }
        println("USER RANGE rows with truth $withTruth: singles $singlesOk/$singlesN (far $farOk/$farN), doubles $doublesOk/$doublesN")
        assertEquals(doublesN, doublesOk, "the doubles rule gives no wrong side")
        assertTrue(doublesN > singlesN, "the doubles rule covers more rows: $doublesN against $singlesN")
        assertTrue(farOk * 2 < farN, "the singles rule had most far sides wrong: $farOk/$farN")
    }

    @Test
    fun `median as numpy`() {
        assertEquals(2.0, RoughServe.median(listOf(3.0, 1.0, 2.0)))
        assertEquals(2.5, RoughServe.median(listOf(4.0, 1.0, 2.0, 3.0)))
    }

    @Test
    fun `the player rule with only the needed poses gives the players of all poses`() {
        val rnd = java.util.Random(20261225)
        var read = 0
        var all = 0
        repeat(4000) {
            // boxes of 3 sizes so that heights tie; scores near the limits 0.4 and 0.5
            val boxes = List(rnd.nextInt(7)) {
                val hh = floatArrayOf(60f, 100f, 150f, 149f, 300f, 300f, 45f)[rnd.nextInt(7)]
                val x = (rnd.nextInt(8) * 240).toFloat()
                val y = (rnd.nextInt(10) * 100).toFloat()
                floatArrayOf(x, y, x + hh / 3, y + hh)
            }
            val scores = boxes.map { floatArrayOf(0.3f, 0.45f, 0.5f, 0.55f, 0.9f)[rnd.nextInt(5)] }
            val people = boxes.mapIndexed { i, b -> RoughPose.Person(b[0], b[1], b[2], b[3], scores[i], FloatArray(51)) }
            val asked = ArrayList<Int>()
            val (n, f) = RoughServe.nearFar(boxes, 1920, 1080) { i, next ->
                assertTrue(next == -1 || next != i)
                asked.add(i)
                people[i]
            }
            val (n0, f0) = RoughServe.nearFar(people, 1920, 1080)
            assertTrue(n === n0 && f === f0, "boxes ${boxes.map { it.toList() }} scores $scores")
            assertEquals(asked.size, asked.toSet().size, "a pose read twice")
            read += asked.size
            all += boxes.size
        }
        assertTrue(read < all * 0.8, "read $read of $all")
    }

    /** The distance to a test court: 40 px for each m across; the net at y 700 px, 20 px for each m of length (far = up). */
    private val farDistance: (Double, Double) -> Double = { x, y -> RoughServe.outsideCourt(doubleArrayOf((x - 960) / 40.0, (700 - y) / 20.0)) }

    @Test
    fun `the distance to the doubles court is 0 inside and in metres outside`() {
        assertEquals(0.0, RoughServe.outsideCourt(doubleArrayOf(0.0, 0.0)))
        assertEquals(0.0, RoughServe.outsideCourt(doubleArrayOf(-5.485, 11.885)), 1e-9)
        assertEquals(1.0, RoughServe.outsideCourt(doubleArrayOf(2.0, -12.885)), 1e-9)
        assertEquals(2.0, RoughServe.outsideCourt(doubleArrayOf(-7.485, 3.0)), 1e-9)
        assertEquals(5.0, RoughServe.outsideCourt(doubleArrayOf(5.485 + 3, 11.885 + 4)), 1e-9)
    }

    @Test
    fun `with a distance the far player is the person with the smallest one, not the spectator in the middle`() {
        val near = person(1100f, 600f, 1250f, 1060f)
        // a seated spectator in the middle, 4.1 m behind the far baseline (43 px); the far server at the side (90 px)
        val spectator = person(945f, 337f, 975f, 380f)
        val server = person(1080f, 380f, 1120f, 470f)
        val people = listOf(spectator, server, near)
        assertEquals(spectator, RoughServe.nearFar(people, 1920, 1080).second)
        val (n, f) = RoughServe.nearFar(people, 1920, 1080, farDistance)
        assertEquals(near, n)
        assertEquals(server, f)
    }

    @Test
    fun `singles use no court, so a spectator in the middle hides the far server`() {
        // Vika's match (51:36 to 52:05): a seated spectator in the middle behind the far baseline is the far pick of the
        // rule of the middle; the far server at the side raises the arm. The row gets no server, and no false one: the
        // price of a serve map that no wrong court can change (2026-12-27)
        val near = person(700f, 600f, 850f, 1060f)
        fun frames() = RoughServe.WINDOW.map { ds ->
            RoughServe.Frame(ds, listOf(person(945f, 337f, 975f, 380f), person(1080f, 380f, 1120f, 470f, if (ds == 1) 1.2 else -1.0), near))
        }
        assertEquals(RoughServe.Serve(null, null), RoughServe.singles(frames(), 1920, 1080))
    }

    @Test
    fun `with a distance a tie takes the person nearest to the middle`() {
        val near = person(1100f, 600f, 1250f, 1060f)
        val a = person(1080f, 380f, 1120f, 470f)
        val b = person(900f, 400f, 940f, 490f)
        assertEquals(b, RoughServe.nearFar(listOf(a, b, near), 1920, 1080, farDistance).second)
    }

    @Test
    fun `with a distance a far player under the score limit is no candidate`() {
        val near = person(1100f, 600f, 1250f, 1060f)
        val spectator = person(945f, 337f, 975f, 380f)
        val server = person(1080f, 380f, 1120f, 470f, score = 0.35f)
        assertEquals(spectator, RoughServe.nearFar(listOf(spectator, server, near), 1920, 1080, farDistance).second)
    }

    @Test
    fun `the distance rule with only the needed poses gives the players of all poses`() {
        val rnd = java.util.Random(20261226)
        repeat(4000) {
            val boxes = List(rnd.nextInt(7)) {
                val hh = floatArrayOf(60f, 100f, 150f, 149f, 300f, 300f, 45f)[rnd.nextInt(7)]
                val x = (rnd.nextInt(8) * 240).toFloat()
                val y = (rnd.nextInt(10) * 100).toFloat()
                floatArrayOf(x, y, x + hh / 3, y + hh)
            }
            val scores = boxes.map { floatArrayOf(0.3f, 0.45f, 0.5f, 0.55f, 0.9f)[rnd.nextInt(5)] }
            val people = boxes.mapIndexed { i, b -> RoughPose.Person(b[0], b[1], b[2], b[3], scores[i], FloatArray(51)) }
            val asked = ArrayList<Int>()
            val (n, f) = RoughServe.nearFar(boxes, 1920, 1080, farDistance) { i, _ -> asked.add(i); people[i] }
            val (n0, f0) = RoughServe.nearFar(people, 1920, 1080, farDistance)
            assertTrue(n === n0 && f === f0, "boxes ${boxes.map { it.toList() }} scores $scores")
            assertEquals(asked.size, asked.toSet().size, "a pose read twice")
        }
    }
}
