package org.litvin.autodetect.rough

import kotlin.math.abs
import kotlin.math.hypot

/**
 * The server end, the serve side and the same-side fault rule of the Rough rows (the lab methods of E468 and E470,
 * tools of ws/s5/a_serve: serve_mvp.serve_nocourt, dbl_eval.v2 and dbl_eval.rule).
 *
 * The input of a row: the people of the pictures of the seconds a - 1, a and a + 1 (a = the start second of the row),
 * as [Frame] with ds = -1, 0, 1. Picture pixels are those of the lab frame (1920 px wide).
 */
object RoughServe {
    const val UP = 0.5
    /** E468: the side needs the near and the far player at least this far apart in x (pixels of the 1920 frame). */
    const val SIDE_DX = 40.0

    /**
     * Server end (S5, 2026-12-17): the far player of a picture counts for the end only within this x distance (pixels of
     * the 1920 frame) of the median far player of the row. The far player stands still before the serve; a pick far
     * from the others is another person (a broadcast video: a ball kid at the back fence, the real far player under
     * the box score limit). Labeled lab singles (847 rows): no change.
     */
    const val FAR_TRACK_PX = 150.0

    /**
     * Server end (S5, 2026-12-17): the wrist of the far player counts only for a box at least this tall (pixels of the
     * 1920 frame). In the labeled lab singles the smallest far server with a raised wrist is 89 px (median about 110 px);
     * a far player of 65 to 80 px (a broadcast video) gives wrist values that are noise. Labeled lab singles: no change.
     */
    const val FAR_MIN_PX = 80.0
    /** E470: the side needs the server at least this far from the center line (m). */
    const val SIDE_X = 0.3
    /** E468: the fault rule removes a row when the next row starts at most this time after its end (s). */
    const val FAULT_NEXT_S = 15.0
    /**
     * Doubles (S5, the user's Set 2, 2026-12-18): the server's wrist must be at least this high (torso lengths above the
     * shoulders; singles keep [UP]). The 3 pictures of a row are 1 s apart and often miss the top of the toss: in Set 2
     * all 17 rows with no read had the server in the zone with a wrist of 0.43 or lower. Replay of the app rule on the
     * saved people (ServeReplayLabMain): Set 2 22 -> 35 reads of 39, all right; lab sides m1001 126 -> 150 (1 wrong),
     * m1016 115 -> 128 (1 wrong); singles m1116 unchanged. Only with [DOUBLES_MARGIN].
     */
    const val DOUBLES_UP = 0.2
    /** Doubles: the server's wrist must be at least this much higher than the highest wrist at the other end (the receiver). */
    const val DOUBLES_MARGIN = 0.5
    /** E470: in doubles the two servers must stand within this x distance (m). */
    const val SAME_SPOT_M = 1.0
    val WINDOW = intArrayOf(-1, 0, 1)

    /** E493: the people say doubles from this [doublesShare] on (the middle of the lab gap 0.18 to 0.80). */
    const val DOUBLES_SHARE = 0.5

    /** E493: the vote needs at least this many row starts with a picture; with fewer, the format is not known. */
    const val MIN_VOTE_ROWS = 10

    /** The format that the people show: "doubles", "singles", or null when fewer than [MIN_VOTE_ROWS] row starts. */
    fun seenFormat(share: Double, rows: Int): String? =
        if (rows < MIN_VOTE_ROWS) null else if (share >= DOUBLES_SHARE) "doubles" else "singles"

    class Frame(val ds: Int, val people: List<RoughPose.Person>)

    /**
     * The serve of a row. [near]: the server is at the near end (null: not known). [side]: "deuce", "ad" or null.
     * [spotX]: the court x of the server in m (doubles only, for the same-spot check).
     */
    data class Serve(val near: Boolean?, val side: String?, val spotX: Double? = null) {
        val sure: Boolean get() = near != null && side != null
    }

    /** server_end.wrist_up: the height of the higher wrist above the shoulders in torso lengths (NaN: not seen). */
    fun wristUp(p: RoughPose.Person): Double {
        val k = p.kp
        fun x(i: Int) = k[3 * i].toDouble()
        fun y(i: Int) = k[3 * i + 1].toDouble()
        fun c(i: Int) = k[3 * i + 2].toDouble()
        if (minOf(minOf(c(5), c(6)), minOf(c(11), c(12))) < 0.3 || maxOf(c(9), c(10)) < 0.3) return Double.NaN
        val torso = hypot((x(5) + x(6)) / 2 - (x(11) + x(12)) / 2, (y(5) + y(6)) / 2 - (y(11) + y(12)) / 2) + 1e-3
        val wr = listOf(9, 10).filter { c(it) > 0.3 }.minOf { y(it) }
        return ((y(5) + y(6)) / 2 - wr) / torso
    }

    /** The left and the right wrist of [wristUp], each one alone (NaN: not seen). The higher one is [wristUp]. */
    fun arms(p: RoughPose.Person): Pair<Double, Double> {
        val k = p.kp
        fun x(i: Int) = k[3 * i].toDouble()
        fun y(i: Int) = k[3 * i + 1].toDouble()
        fun c(i: Int) = k[3 * i + 2].toDouble()
        if (minOf(minOf(c(5), c(6)), minOf(c(11), c(12))) < 0.3) return Double.NaN to Double.NaN
        val torso = hypot((x(5) + x(6)) / 2 - (x(11) + x(12)) / 2, (y(5) + y(6)) / 2 - (y(11) + y(12)) / 2) + 1e-3
        fun up(i: Int) = if (c(i) > 0.3) ((y(5) + y(6)) / 2 - y(i)) / torso else Double.NaN
        return up(9) to up(10)
    }

    /**
     * server_end.near_far (a singles rule): the near player = the tallest person (score above 0.5) with the box bottom
     * in the lower 55 % of the picture, at least 150 px tall; the far player = the person nearest to the middle among
     * those above the middle of the near player, 40 px to 0.7 x the near height tall, within 620 px of the middle.
     */
    fun nearFar(people: List<RoughPose.Person>, w: Int, h: Int, toCourt: ((Double, Double) -> DoubleArray)? = null): Pair<RoughPose.Person?, RoughPose.Person?> {
        val r = nearPlayer(people, h) ?: return null to null
        val mid = w / 2.0
        val c = farCandidates(people, r, w)
        if (toCourt == null) return r to c.minByOrNull { abs(it.cx - mid) }
        return r to c.minWithOrNull(compareBy<RoughPose.Person>({ outsideCourt(toCourt(it.cx.toDouble(), it.y2.toDouble())) }, { abs(it.cx - mid) }))
    }

    /**
     * T3 (S5, 2026-12-25): the metres between the court point [m] (x, y in m, as [courtMap]) and the doubles court; 0
     * inside it. With a court map, [nearFar] takes as the far player the candidate whose feet (the box bottom middle)
     * are nearest to the doubles court; a tie (in practice: 2 or more inside it) takes the one nearest to the middle.
     * The rule of the middle alone took a seated spectator in Vika's match (51:36 to 52:05, 4 far serves lost).
     * The app (2026-12-26): singles only (the serve step and the deep search, with the trusted court of the row or the
     * file); doubles keep the rule of the middle.
     */
    fun outsideCourt(m: DoubleArray): Double =
        hypot(maxOf(0.0, abs(m[0]) - DOUBLES_HALF_W), maxOf(0.0, abs(m[1]) - DOUBLES_HALF_L))

    /** Half the width and half the length of the doubles court (m). */
    const val DOUBLES_HALF_W = 10.97 / 2
    const val DOUBLES_HALF_L = 23.77 / 2

    /**
     * [nearFar] that reads only the poses that its rule needs (S5, 2026-12-25: the deep search, 1.3 of 2.85 poses for
     * each detector picture). [boxes]: x1, y1, x2, y2 of each person; [pose] (i, next) gives the person of box i (the
     * box values as its box), [next] = the box that the rule reads after i if the score of i is too low (-1: none).
     * The order: near = the boxes with the bottom in the lower 55 %, tallest first, until one has a score above 0.5
     * (under 150 px: no near player); far = the boxes that pass the size and place limits of this near player, nearest
     * to the middle first, until one has a score above 0.4. A pose is read at most once. The result is that of
     * [nearFar] on the people of all boxes (a tie keeps the list order, as maxByOrNull and minByOrNull). With
     * [toCourt], the far order is that of the court rule of [nearFar]: nearest to the doubles court first, then nearest
     * to the middle.
     */
    fun nearFar(
        boxes: List<FloatArray>, w: Int, h: Int, toCourt: ((Double, Double) -> DoubleArray)? = null, pose: (Int, Int) -> RoughPose.Person,
    ): Pair<RoughPose.Person?, RoughPose.Person?> {
        val read = HashMap<Int, RoughPose.Person>()
        fun first(order: List<Int>, score: Double, stop: (Int) -> Boolean = { false }): RoughPose.Person? {
            for ((q, i) in order.withIndex()) {
                if (stop(i)) return null
                val p = read.getOrPut(i) { pose(i, order.getOrNull(q + 1)?.takeIf { !stop(it) && it !in read } ?: -1) }
                if (p.score > score) return p
            }
            return null
        }
        fun height(b: FloatArray) = b[3] - b[1]
        val r = first(boxes.indices.filter { boxes[it][3] > 0.45 * h }.sortedByDescending { height(boxes[it]) }, 0.5) { height(boxes[it]) < 150 }
            ?: return null to null
        val mid = w / 2.0
        fun cx(b: FloatArray) = (b[0] + b[2]) / 2
        val far = boxes.indices.filter {
            val b = boxes[it]
            b[3] < r.y1 + 0.5 * r.height && height(b) > 40 && height(b) < 0.7 * r.height && abs(cx(b) - mid) < 620
        }.let { f ->
            if (toCourt == null) f.sortedBy { abs(cx(boxes[it]) - mid) }
            else f.sortedWith(compareBy({ outsideCourt(toCourt(cx(boxes[it]).toDouble(), boxes[it][3].toDouble())) }, { abs(cx(boxes[it]) - mid) }))
        }
        return r to first(far, 0.4)
    }

    /** The near player of [nearFar]: the tallest person (score above 0.5) in the lower 55 %, at least 150 px tall. */
    private fun nearPlayer(people: List<RoughPose.Person>, h: Int): RoughPose.Person? =
        people.filter { it.score > 0.5 && it.y2 > 0.45 * h }.maxByOrNull { it.height }?.takeIf { it.height >= 150 }

    /** The far candidates of [nearFar] for the near player [r]. */
    private fun farCandidates(people: List<RoughPose.Person>, r: RoughPose.Person, w: Int): List<RoughPose.Person> {
        val mid = w / 2.0
        return people.filter {
            it.score > 0.4 && it.y2 < r.y1 + 0.5 * r.height && it.height > 40 && it.height < 0.7 * r.height && abs(it.cx - mid) < 620
        }
    }

    /**
     * E493: the doubles vote with no court: the share of the rows whose row start picture has 2 or more far candidates
     * of [nearFar] (a row with no picture or no near player counts as no). [rows]: the people of the row start picture
     * of each row, and the frame size (w, h). Lab set with the release pose pair: doubles m1001 0.80, m1016 0.87;
     * singles m1015 0.15, m1020 0.01, m1021 0.12, m1030 0.18, m1116 0.01, iPhone 0.08. Doubles from [DOUBLES_SHARE].
     * The vote is only reported ([seenFormat]): the rule of the serve step follows the format of the settings.
     */
    fun doublesShare(rows: List<Pair<List<RoughPose.Person>, Pair<Int, Int>>>): Double {
        if (rows.isEmpty()) return 0.0
        val two = rows.count { (people, size) ->
            val r = nearPlayer(people, size.second)
            r != null && farCandidates(people, r, size.first).size >= 2
        }
        return two.toDouble() / rows.size
    }

    /**
     * E468 singles, no court: the end of the higher raised wrist of the near and the far player (at least [UP]); the
     * side by the diagonal rule: deuce when the near player stands right of the far player (median over the pictures
     * up to the row start, at least [SIDE_DX] apart). The far wrist counts only for a far player near the median far
     * player of the row ([FAR_TRACK_PX]) and at least [FAR_MIN_PX] tall. [toCourt]: the trusted court of the row (S5,
     * 2026-12-26): the far player by the court rule of [nearFar]; null: the rule of the middle.
     */
    fun singles(frames: List<Frame>, w: Int, h: Int, toCourt: ((Double, Double) -> DoubleArray)? = null): Serve {
        val nu = ArrayList<Double>()
        val far = ArrayList<RoughPose.Person>()
        val dx = ArrayList<Double>()
        for (f in frames.sortedBy { it.ds }) {
            val (r, fr) = nearFar(f.people, w, h, toCourt)
            if (r != null) nu.add(wristUp(r))
            if (fr != null) far.add(fr)
            if (r != null && fr != null && f.ds <= 0) dx.add((r.cx - fr.cx).toDouble())
        }
        val farX = if (far.isEmpty()) 0.0 else median(far.map { it.cx.toDouble() })
        val fu = far.filter { abs(it.cx - farX) <= FAR_TRACK_PX && it.height >= FAR_MIN_PX }.map { wristUp(it) }
        val nmax = nu.filter { it.isFinite() }.maxOrNull() ?: -9.0
        val fmax = fu.filter { it.isFinite() }.maxOrNull() ?: -9.0
        val near = if (maxOf(nmax, fmax) < UP) null else nmax > fmax
        val d = if (dx.isEmpty()) 0.0 else median(dx)
        val side = if (near == null || abs(d) < SIDE_DX) null else if (d > 0) "deuce" else "ad"
        return Serve(near, side)
    }

    /**
     * E470 doubles v2 with a court ([toCourt]: picture pixels to court metres, y < 0 = the near half): the server = the
     * highest raised wrist (at least [DOUBLES_UP], and [DOUBLES_MARGIN] above the highest wrist at the other end) among
     * the people with a box score of 0.4 or more whose feet are 9 to 20 m from the net and at most 6 m from the center
     * line; the side from the server's own x: its x at that picture and the x of
     * the nearest person of the same end (within 1.2 m) in each picture before; at least [SIDE_X] from the center line.
     */
    fun doubles(frames: List<Frame>, toCourt: (Double, Double) -> DoubleArray): Serve {
        class C(val ds: Int, val x: Double, val y: Double, val up: Double)
        val c = ArrayList<C>()
        for (f in frames.sortedBy { it.ds }) for (p in f.people) {
            if (p.score < 0.4) continue
            val m = toCourt(p.cx.toDouble(), p.y2.toDouble())
            if (abs(m[1]) < 9 || abs(m[1]) > 20 || abs(m[0]) > 6) continue
            c.add(C(f.ds, m[0], m[1], wristUp(p)))
        }
        var best: C? = null
        for (p in c) if (p.up.isFinite() && (best == null || p.up > best.up)) best = p
        if (best == null || best.up < DOUBLES_UP) return Serve(null, null)
        val near = best.y < 0
        val other = c.filter { it.up.isFinite() && (it.y < 0) != near }.maxOfOrNull { it.up }
        if (other != null && best.up - other < DOUBLES_MARGIN) return Serve(null, null)
        val xs = arrayListOf(best.x)
        for (ds in frames.map { it.ds }.distinct().sorted()) {
            if (ds >= best.ds) continue
            c.filter { it.ds == ds && (it.y < 0) == near && abs(it.x - best.x) < 1.2 }.minByOrNull { abs(it.x - best.x) }?.let { xs.add(it.x) }
        }
        val x = median(xs)
        val side = if (abs(x) < SIDE_X) null else if (near == (x > 0)) "deuce" else "ad"
        return Serve(near, side, x)
    }

    /**
     * The same-side fault rule (E468, E470): row k goes when row k and row k + 1 are both sure, have the same end and
     * side, and row k + 1 starts at most [next] s after the end of row k; in doubles ([sameSpot]) also the server x of
     * the two rows within [SAME_SPOT_M]. The earlier row goes: it is the first serve that was a fault. Returns the
     * indexes of the rows that go.
     */
    fun faultRows(starts: DoubleArray, ends: DoubleArray, serves: List<Serve>, sameSpot: Boolean, next: Double = FAULT_NEXT_S): Set<Int> {
        val gone = LinkedHashSet<Int>()
        for (k in 0 until serves.size - 1) {
            val a = serves[k]
            val b = serves[k + 1]
            if (!a.sure || !b.sure) continue
            if (sameSpot) {
                val xa = a.spotX ?: continue
                val xb = b.spotX ?: continue
                if (abs(xa - xb) > SAME_SPOT_M) continue
            }
            if (a.near == b.near && a.side == b.side && starts[k + 1] - ends[k] <= next) gone.add(k)
        }
        return gone
    }

    /** The 4 corners of the doubles court (m): near-left, near-right, far-right, far-left (y < 0 = the near half). */
    val DOUBLES_CORNERS: List<DoubleArray> = corners(10.97 / 2, 23.77 / 2)

    /**
     * The 4 corners of the service boxes on the singles side lines (m), in the same order. They are in the picture
     * also for a low camera, where the near baseline corners are often outside it (m1016: x = -508 px).
     */
    val SERVICE_CORNERS: List<DoubleArray> = corners(8.23 / 2, 6.40)

    private fun corners(hx: Double, hy: Double) =
        listOf(doubleArrayOf(-hx, -hy), doubleArrayOf(hx, -hy), doubleArrayOf(hx, hy), doubleArrayOf(-hx, hy))

    /**
     * The map of picture pixels to court metres from 4 points of the court: [pixels] in the picture and the same
     * points [metres] on the court (x > 0 is right in the picture for the near half, y < 0 is the near half).
     */
    fun courtMap(pixels: List<DoubleArray>, metres: List<DoubleArray>): (Double, Double) -> DoubleArray {
        require(pixels.size == 4 && metres.size == 4) { "the court needs 4 points" }
        val m = homography(pixels, metres)
        return { x, y ->
            val w = m[6] * x + m[7] * y + 1.0
            doubleArrayOf((m[0] * x + m[1] * y + m[2]) / w, (m[3] * x + m[4] * y + m[5]) / w)
        }
    }

    /** cv2.getPerspectiveTransform: the 8 values (h33 = 1) that map the 4 points [src] to [dst]. */
    internal fun homography(src: List<DoubleArray>, dst: List<DoubleArray>): DoubleArray {
        val a = Array(8) { DoubleArray(9) }
        for (i in 0 until 4) {
            val (x, y) = src[i]
            val (u, v) = dst[i]
            a[2 * i] = doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -x * u, -y * u, u)
            a[2 * i + 1] = doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -x * v, -y * v, v)
        }
        for (col in 0 until 8) {
            val piv = (col until 8).maxBy { abs(a[it][col]) }
            val t = a[col]; a[col] = a[piv]; a[piv] = t
            require(abs(a[col][col]) > 1e-12) { "the 4 court corners are on one line" }
            for (r in 0 until 8) if (r != col) {
                val f = a[r][col] / a[col][col]
                for (k in col until 9) a[r][k] -= f * a[col][k]
            }
        }
        return DoubleArray(8) { a[it][8] / a[it][it] }
    }

    /** numpy.median. */
    internal fun median(v: List<Double>): Double {
        val s = v.sorted()
        val n = s.size
        return if (n % 2 == 1) s[n / 2] else (s[n / 2 - 1] + s[n / 2]) / 2
    }
}
