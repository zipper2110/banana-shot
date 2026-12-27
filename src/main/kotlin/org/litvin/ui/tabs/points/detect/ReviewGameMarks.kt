package org.litvin.ui.tabs.points.detect

import org.litvin.scoring.ScoringEngine

/**
 * The game ends and the set ends of the points list of the review window (the user, 2026-12-10, gap-program.md "Game
 * markers"). They come from the score of the project (the same score as the scoreboard), so they move at once when the
 * user changes a winner, deletes a point, or adds a point.
 */
internal object ReviewGameMarks {
    /**
     * The end of a game after a point. [winner]: player 1 or 2. [won] and [lost]: the games of the winner and of the
     * other player in the set after this game. [set]: the number of the set that this game ends, or null when the set
     * continues. Then [won] and [lost] are the games of the set.
     */
    data class Mark(val winner: Int, val won: Int, val lost: Int, val set: Int? = null)

    /**
     * The place of a point in the score ("Server markers"): [game] counts the games of the match from 0. [tiebreakPoint]
     * is the count of the points of the tie-break before this point, or null when the point is not in a tie-break.
     * A197 item 33: [set] counts the sets from 0, and [gameInSet] the games of the set before this game.
     */
    data class Place(val game: Int, val tiebreakPoint: Int? = null, val set: Int = 0, val gameInSet: Int = 0)

    /** The places of the points of [timeline], by point id. [ids] are the ids of the points in the order of the timeline. */
    fun places(ids: List<String>, timeline: ScoringEngine.Timeline): Map<String, Place> {
        val places = LinkedHashMap<String, Place>()
        var game = 0
        timeline.statesAfterPoint.forEachIndexed { index, after ->
            val id = ids.getOrNull(index) ?: return@forEachIndexed
            val before = timeline.stateBefore(index)
            places[id] = Place(
                game, (before.p1Pts + before.p2Pts).takeIf { before.isTiebreak }, before.setsP1 + before.setsP2,
                before.gamesP1 + before.gamesP2,
            )
            val games = { s: ScoringEngine.MatchState -> s.gamesP1 + s.gamesP2 + 100 * (s.setsP1 + s.setsP2) }
            if (games(after) != games(before)) game++
        }
        return places
    }

    /**
     * The points where the detected server changes inside a game ("Server markers"): the server of a game does not
     * change, so the score is not correct there or points are missing. [ids] in list order; [servers]: the detected
     * server of each point (a point with no detected server is skipped). Each point is compared with the point before
     * it that has a detected server, when the two are in the same game. In a tie-break the server changes after the
     * first point and then after each 2 points: only a change at another place counts. A game has one mark at most, at
     * its first change: one wrong detected server (a change and a change back) gives one warning row, not two.
     */
    fun midGame(ids: List<String>, servers: Map<String, Int?>, places: Map<String, Place>): Set<String> {
        val out = LinkedHashSet<String>()
        val marked = HashSet<Int>()
        var last: Pair<Int, Place>? = null
        for (id in ids) {
            val server = servers[id] ?: continue
            val place = places[id] ?: continue
            last?.let { (lastServer, lastPlace) ->
                if (lastPlace.game == place.game && server != lastServer) {
                    val a = lastPlace.tiebreakPoint
                    val b = place.tiebreakPoint
                    // The tie-break point k is served by the first server when (k + 1) / 2 is even.
                    val expected = a != null && b != null && ((a + 1) / 2) % 2 != ((b + 1) / 2) % 2
                    if (!expected && marked.add(place.game)) out += id
                }
            }
            last = server to place
        }
        return out
    }

    /** A197 item 32: what the run saw at the serve of a point: the server at the near end ([near]) and the side. */
    data class Seen(val near: Boolean, val side: ServeSide)

    /** A197 item 32: why the serve check warns at a point. */
    enum class ServeProblem {
        /** The server is at the other end than at the most sure points of the same game. */
        END,

        /** The serve side is not the side that the score expects. */
        SIDE,
    }

    /**
     * A197 item 32 (the user, gap-program row "Serve check of the score"; the rules of S3's check.py, E471): the points
     * where the serve that the run saw ([seen]: only the sure rows) does not agree with the score. [ids] in list order;
     * [sides]: the side that the score expects at each point, or null when it is not known; [places]: the games.
     * - [ServeProblem.END]: inside a game, the end differs from the majority of all sure ends of the game (the points
     *   before and after it; the user, 2026-12-17: one wrong end at the first point of a game gave warnings to the right
     *   points after it). On a tie, no point of the game gets the warning. The server of a game does not change ends, so
     *   a point is missing or extra in the game, or a winner is wrong. Only the odd points get the warning, so one wrong
     *   end gives one warning. No end check in a
     *   tie-break (the server changes each 2 points, the players change ends each 6 points), and none across games: the
     *   players do not always change ends by the rule (E470).
     * - [ServeProblem.SIDE]: the side differs from the side of the score.
     * A point can have both problems.
     */
    fun serveCheck(ids: List<String>, seen: Map<String, Seen>, sides: Map<String, ServeSide?>, places: Map<String, Place>): Map<String, List<ServeProblem>> {
        val out = LinkedHashMap<String, List<ServeProblem>>()
        // The majority end of the sure points of each game that is not a tie-break; null on a tie
        val majority = ids.filter { it in seen && places[it]?.tiebreakPoint == null && places[it] != null }
            .groupBy { places.getValue(it).game }
            .mapValues { (_, game) -> majorityNear(game.map { seen.getValue(it).near }) }
        for (id in ids) {
            val saw = seen[id] ?: continue
            val problems = ArrayList<ServeProblem>()
            val expected = sides[id]
            if (expected != null && expected != saw.side) problems += ServeProblem.SIDE
            val place = places[id]
            if (place != null && place.tiebreakPoint == null) {
                val most = majority[place.game]
                if (most != null && saw.near != most) problems.add(0, ServeProblem.END)
            }
            if (problems.isNotEmpty()) out[id] = problems
        }
        return out
    }

    /**
     * E496 rule R1 (the user, 2026-12-20, "Score check with the serve side: option A"): the count of the first points
     * of the list that the serve check uses. [decided]: the point has a winner or "No point". A point with no winner
     * keeps the score. The check goes past up to [MAX_NO_WINNER] such points in a row when a later point has a winner:
     * the user left them open on purpose. It stops at a longer run, and after the last point with a winner (the user did
     * not review there yet): only the first point with no winner after it is checked, because its side is known.
     */
    fun checkedCount(decided: List<Boolean>): Int {
        val lastDecided = decided.lastIndexOf(true)
        var run = 0
        for (index in decided.indices) {
            if (run > MAX_NO_WINNER || (run > 0 && index > lastDecided)) return index
            run = if (decided[index]) 0 else run + 1
        }
        return decided.size
    }

    /** E496: the most points with no winner in a row that the serve check goes past. */
    const val MAX_NO_WINNER = 2

    /**
     * E496 rule R3: the place of a serve side warning. [from]: the first point after the last sure point whose side
     * agreed with the score (or the first checked point); the warning point is the last point of the stretch.
     * [noWinner]: the points with no winner in the stretch or earlier in the game of the warning point.
     */
    data class SideBreak(val from: String, val noWinner: List<String>)

    /**
     * E496 rule R2: the side warnings, one for each break. A sure point ([seen]) whose side differs from the side of the
     * score ([sides]; null: not known) gets a warning only when the sure point before it with a known side agreed, or
     * when it is the first such point. One error shifts the count of the points after it, so the next points that
     * disagree get no warning. A point that agrees ends the run. [ids]: the checked points in list order ([checkedCount]);
     * [decided]: the points with a winner or "No point". The tie-break count and the deciding point come with [sides].
     */
    fun sideBreaks(
        ids: List<String>,
        seen: Map<String, Seen>,
        sides: Map<String, ServeSide?>,
        places: Map<String, Place>,
        decided: Set<String>,
    ): Map<String, SideBreak> {
        val out = LinkedHashMap<String, SideBreak>()
        var agreed = true
        var fromIndex = 0
        ids.forEachIndexed { index, id ->
            val saw = seen[id] ?: return@forEachIndexed
            val expected = sides[id] ?: return@forEachIndexed
            val ok = saw.side == expected
            if (!ok && agreed) {
                val game = places[id]?.game
                val noWinner = ids.subList(0, index + 1).filterIndexed { i, other ->
                    other !in decided && (i >= fromIndex || (game != null && places[other]?.game == game))
                }
                out[id] = SideBreak(ids[fromIndex], noWinner)
            }
            agreed = ok
            if (ok) fromIndex = index + 1
        }
        return out
    }

    /** True when most of [ends] are near, false when most are far, null on a tie (or no ends). */
    private fun majorityNear(ends: List<Boolean>): Boolean? {
        val near = ends.count { it }
        return when {
            near * 2 > ends.size -> true
            near * 2 < ends.size -> false
            else -> null
        }
    }

    /** The manager (2026-12-18): the first point of [ids] that is not in a tie-break: the point of the server question. */
    fun firstPlayPoint(ids: List<String>, places: Map<String, Place>): String? = ids.firstOrNull { places[it]?.tiebreakPoint == null }

    /** A197 item 33: the first point of [ids] with a sure serve in [seen] that is not in a tie-break, or null. */
    fun firstSurePoint(ids: List<String>, seen: Map<String, Seen>, places: Map<String, Place>): String? =
        ids.firstOrNull { it in seen && places[it]?.tiebreakPoint == null }

    /**
     * A197 item 33 (the user, gap-program row "Serve check across games"): the first point where the server end that
     * the run saw is not the end that the score and the end changes expect, or null.
     * - [firstPoint] and [firstServer]: the answer of the user. The player [firstServer] serves at [firstPoint], so this
     *   player is at the end that the run saw in that game: the majority end of the sure points of the game (the user,
     *   2026-12-17: a wrong end at the first point gave wrong warnings); on a tie, the end at [firstPoint].
     * - The players change ends after the games 1, 3, 5… of each set (after a game whose count in its set is odd; at
     *   the end of a set by the same count), and in a tie-break after each 6 points.
     * - In each later game, the expected end of the server of the score ([servers]) is checked at the sure points of the
     *   game that are not in a tie-break, by their majority (on a tie, the first point decides): one wrong end that the
     *   run saw gives no warning (A197 Part B: 2 of 7 warnings on the true labels of m1016). The warning is at the first
     *   point of the game that does not agree. Only the first wrong game gets a warning: the games after it depend on it.
     * - [ids]: only the points with a known game (the points before each of them have a winner).
     * - [switches] (A197 item 34): the answers of the user. From the game of a switch on (the game of its point now, or
     *   the saved game when the point is gone), the players change ends by the rule ([Switch.changes]) or keep their
     *   ends (then the server end alternates each game, as the server). At a switch, the expected end follows the ends
     *   that the run saw in its game (their majority; on a tie, the end at its point).
     * - [dismissed] (the user, 2026-12-27): the points whose warning the user closed with "Dismiss" and no answer. The
     *   check goes past such a game with the expected ends of the rule, so the next game that does not agree warns.
     * The result has the point, the rule at its game (true: the standard end changes), and true when the rule expects
     * an odd count of end changes since the last game that agreed (then the video shows no change).
     */
    fun endsCheck(
        ids: List<String>,
        seen: Map<String, Seen>,
        servers: Map<String, Int?>,
        places: Map<String, Place>,
        firstPoint: String,
        firstServer: Int,
        switches: List<Switch> = emptyList(),
        dismissed: Set<String> = emptySet(),
    ): EndsWarning? {
        val anchor = places[firstPoint]?.takeIf { firstPoint in ids } ?: return null
        val pointNear = seen[firstPoint]?.near ?: return null
        val anchorNear = majorityNear(
            ids.filter { id -> id in seen && places[id]?.let { it.game == anchor.game && it.tiebreakPoint == null } == true }.map { seen.getValue(it).near },
        ) ?: pointNear
        // The switches by game; a later answer for the same game wins
        val switchAt = HashMap<Int, Switch>()
        switches.forEach { switch -> switchAt[places[switch.point]?.game ?: switch.game] = switch }
        // The game in set and the tie-break points of each game, and the first sure point of each game
        val inSet = HashMap<Int, Int>()
        val tiebreakPoints = HashMap<Int, Int>()
        val sureOfGame = HashMap<Int, MutableList<String>>()
        for (id in ids) {
            val place = places[id] ?: continue
            inSet[place.game] = place.gameInSet
            place.tiebreakPoint?.let { tiebreakPoints[place.game] = maxOf(tiebreakPoints[place.game] ?: 0, it + 1) }
            if (place.tiebreakPoint == null && id in seen && servers[id] != null) sureOfGame.getOrPut(place.game) { ArrayList() } += id
        }
        // The player at the near end by each sure point of [game] (its seen end and its server)
        fun nearVotes(game: Int) = sureOfGame[game].orEmpty().map { if (seen.getValue(it).near) servers.getValue(it)!! else 3 - servers.getValue(it)!! }
        val last = inSet.keys.maxOrNull() ?: return null
        var nearPlayer = if (anchorNear) firstServer else 3 - firstServer
        var standard = switchAt.filterKeys { it <= anchor.game }.maxByOrNull { it.key }?.value?.changes ?: true
        // The end changes of the rule since the last game that agreed with the video (or since the last switch)
        var flips = 0
        for (game in anchor.game..last) {
            val switch = switchAt[game]?.takeIf { game > anchor.game }
            if (switch != null) standard = switch.changes
            if (game > anchor.game && standard) {
                val before = game - 1
                val changes = (if ((inSet[before] ?: 0) % 2 == 0) 1 else 0) + ((tiebreakPoints[before] ?: 0) - 1).coerceAtLeast(0) / 6
                if (changes % 2 == 1) {
                    nearPlayer = 3 - nearPlayer
                    flips++
                }
            }
            // At a switch the expected end follows the ends that the run saw in its game (a tie: the end at its point)
            switch?.point?.takeIf { it in ids }?.let { at ->
                val near = seen[at]?.near ?: return@let
                val server = servers[at] ?: return@let
                val votes = nearVotes(game)
                val p1 = votes.count { it == 1 }
                nearPlayer = when {
                    p1 * 2 > votes.size -> 1
                    p1 * 2 < votes.size -> 2
                    else -> if (near) server else 3 - server
                }
                flips = 0
            }
            val points = sureOfGame[game] ?: continue
            val wrong = points.filter { seen.getValue(it).near != (servers.getValue(it) == nearPlayer) }
            if (wrong.size * 2 > points.size || (wrong.size * 2 == points.size && wrong.first() == points.first())) {
                if (wrong.first() in dismissed) continue
                return EndsWarning(wrong.first(), standard, expectedChange = flips % 2 == 1)
            }
            flips = 0
        }
        return null
    }

    /** A197 item 34: a switch of the end rule at the game of [point] (see [endsCheck]). */
    data class Switch(val point: String, val game: Int, val changes: Boolean)

    /**
     * A197 item 34: the warning of [endsCheck] at [point]; [standard]: the standard end changes are the rule there.
     * [expectedChange] (the user, 2026-12-27): the rule expects a change of ends that the video does not show (false: the
     * video shows a change that the rule does not expect).
     */
    data class EndsWarning(val point: String, val standard: Boolean, val expectedChange: Boolean = false)

    /** The marks of the points of [timeline], by point id. [ids] are the ids of the points in the order of the timeline. */
    fun of(ids: List<String>, timeline: ScoringEngine.Timeline): Map<String, Mark> {
        val marks = LinkedHashMap<String, Mark>()
        timeline.statesAfterPoint.forEachIndexed { index, after ->
            val id = ids.getOrNull(index) ?: return@forEachIndexed
            val before = timeline.stateBefore(index)
            val sets = after.setsP1 + after.setsP2
            if (sets > before.setsP1 + before.setsP2) {
                val winner = if (after.setsP1 > before.setsP1) 1 else 2
                val score = timeline.setsAfterPoint.getOrNull(index)?.lastOrNull() ?: return@forEachIndexed
                val (mine, other) = if (winner == 1) score.p1 to score.p2 else score.p2 to score.p1
                marks[id] = Mark(winner, mine, other, sets)
            } else if (after.gamesP1 + after.gamesP2 > before.gamesP1 + before.gamesP2) {
                val winner = if (after.gamesP1 > before.gamesP1) 1 else 2
                val (mine, other) = if (winner == 1) after.gamesP1 to after.gamesP2 else after.gamesP2 to after.gamesP1
                marks[id] = Mark(winner, mine, other)
            }
        }
        return marks
    }

    /**
     * The marks that the list shows. The score after a point with no winner is not known, so the marks stop at the first
     * point of [ids] (the list order) that has no winner. [decided] tells for each point of [ids] if it has a winner or
     * needs none (a serve fault).
     */
    fun shown(ids: List<String>, decided: List<Boolean>, marks: Map<String, Mark>): Map<String, Mark> {
        val stop = decided.indexOfFirst { !it }.takeIf { it >= 0 } ?: ids.size
        return ids.take(stop).mapNotNull { id -> marks[id]?.let { id to it } }.toMap()
    }
}
