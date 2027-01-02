package org.litvin.narration

import org.litvin.i18n.DisplayFormats
import org.litvin.i18n.tr
import org.litvin.points.PointV1
import org.litvin.scoring.ClipKind
import org.litvin.scoring.Ending
import org.litvin.scoring.MatchStructure
import org.litvin.scoring.NarratorLevel
import org.litvin.scoring.Outcome
import org.litvin.scoring.ScoreV1
import org.litvin.scoring.ScoringEngine
import org.litvin.scoring.ScoringEngine.MatchState
import org.litvin.scoring.ScoringEngine.Stake
import org.litvin.scoring.ServePacks
import kotlin.math.roundToInt

/**
 * Writes the lines of the narrator (B-71) from the score and the markup.
 *
 * A line uses only what happened up to its moment, so it never tells the result of a later point. The texts are in the
 * active language: call [narrate] in a video block to get the video language.
 */
object Narrator {
    /**
     * The lines of [points] for [level]. [score] has the winners, the rules, the server marks and the details.
     * A paid level in the free version gives the lines of the level before it.
     */
    fun narrate(points: List<PointV1>, score: ScoreV1, level: NarratorLevel): Narration {
        val usable = level.orAvailable()
        if (usable == NarratorLevel.OFF || points.isEmpty()) return Narration.NONE
        return Narration(MatchTeller(points.sortedBy { it.startMs }, score, usable).tell())
    }

    /** Points in a row that give a line. */
    internal val POINT_STREAKS = setOf(5, 8, 11, 14)
    internal const val GAME_STREAK = 3
    internal const val LONG_GAME_POINTS = 12
    internal const val HOLD_STREAK = 4
    internal const val SET_COMEBACK_GAMES = 3

    /** A pop-up with this weight or more shows also right after another pop-up. */
    private const val STRONG = 80

    /** The points between two pop-ups: the Narrator level speaks every 2 to 3 points, the Pro level can speak at each point. */
    private const val NARRATOR_GAP = 2
    private const val PRO_GAP = 1

    private const val MIN_SHARE_POINTS = 12
    private const val SHARE_GAP_GAMES = 4
    private const val MIN_SIDE_POINTS = 8
    private const val SIDE_DIFFERENCE = 0.25
    private const val LONG_POINT_MS = 20_000
    private const val LONG_POINT_SHARE = 1.25
    private const val MIN_POINTS_FOR_LONGEST = 8

    private data class Candidate(val weight: Int, val line: NarrationLine)

    /** A value for each player. */
    private class Both {
        private val values = IntArray(3)
        operator fun get(player: Int) = values[player]
        operator fun set(player: Int, value: Int) {
            values[player] = value
        }

        fun add(player: Int): Int = ++values[player]
        fun clear() = values.fill(0)
    }

    private fun other(player: Int) = 3 - player
    private fun MatchState.points(player: Int) = if (player == 1) p1Pts else p2Pts
    private fun MatchState.games(player: Int) = if (player == 1) gamesP1 else gamesP2
    private fun MatchState.sets(player: Int) = if (player == 1) setsP1 else setsP2
    private fun tag(key: String, vararg args: Pair<String, Any?>) = DisplayFormats.upper(tr(key, *args))

    /** The number of a tag. The first break point has no number. */
    private fun count(value: Int): String? = if (value >= 2) DisplayFormats.integer(value) else null
    private fun score(mine: Int, other: Int) = "${DisplayFormats.integer(mine)}–${DisplayFormats.integer(other)}"
    private fun percent(part: Int, all: Int) = DisplayFormats.percent((part * 100.0 / all).roundToInt())

    private class MatchTeller(private val clips: List<PointV1>, score: ScoreV1, private val level: NarratorLevel) {
        private val rules = score.rules.normalized()
        private val sport = score.sport
        private val rally = sport.usesRallyScoring
        private val outcomes = score.outcomes
        private val overrides = score.scoreOverrides
        private val details = if (score.isAdvanced) score.details else emptyMap()
        private val packs = if (details.isEmpty()) ServePacks.EMPTY else ServePacks.of(clips, outcomes, details)
        private val timeline = ScoringEngine.timeline(clips, outcomes, rules, score.manualMarks(), score.serverMarks)
        private val names = listOf("", sport.videoSideName(score.player1Name, 1), sport.videoSideName(score.player2Name, 2))

        // The values of the match.
        private var scored = 0
        private var lastPopup = -100
        private val matchChances = Both()
        private val breakChances = Both()
        private val breaksWon = Both()
        private val served = Both()
        private val wonOnServe = Both()
        private val sideServed = List(2) { Both() }
        private val sideWon = List(2) { Both() }
        private val sideTold = Both()
        private val aces = Both()
        private val doubleFaults = Both()
        private val winners = Both()
        private val holds = Both()
        private var games = 0
        private var shareGame = -SHARE_GAP_GAMES
        private var longestGame = 0
        private var longestPointMs = 0
        private var pointRowPlayer = 0
        private var pointRow = 0
        private var gameRowPlayer = 0
        private var gameRow = 0

        // The values of the set.
        private val setChances = Both()
        private val setPoints = Both()
        private val setWorst = Both()
        private var setWorstScore = arrayOf("", "", "")
        private var breakOfLastGame = 0

        // The values of the game.
        private val gameChances = Both()
        private val gameErrors = Both()
        private val gameAces = Both()
        private var gamePoints = 0
        private var gameWorst = arrayOf<String?>(null, null, null)

        fun tell(): Map<String, ClipLines> = clips.withIndex().associate { (index, clip) -> clip.id to lines(index, clip) }

        private fun lines(index: Int, clip: PointV1): ClipLines {
            val state = timeline.stateBefore(index)
            if (state.matchEnded) return ClipLines()
            val server = timeline.serverOfPoint.getOrNull(index)
            val chance = if (rules.manualScoring) null else chance(index, state, server)
            val before = chance ?: if (rules.manualScoring) null else info(state, server)
            val winner = when (outcomes[clip.id]) {
                Outcome.P1 -> 1
                Outcome.P2 -> 2
                else -> return ClipLines(before, chance != null)
            }
            if (clip.id in overrides) {
                // The user typed the score after this point. The counts before it do not fit the new score.
                startGame()
                startSet()
                endRows()
                return ClipLines(before, chance != null, scored = true)
            }
            val (after, popup) = result(index, clip, state, server, winner)
            return ClipLines(before, chance != null, after, popup, scored = true)
        }

        /** The break point, set point or match point that the next point can win. */
        private fun chance(index: Int, state: MatchState, server: Int?): NarrationLine? {
            val stakes = timeline.stakesOfPoint[index]
            val top = maxOf(stakes.p1, stakes.p2)
            if (top == Stake.MATCH || top == Stake.SET) {
                val text = when {
                    top == Stake.MATCH -> tag("video.badge.matchPoint")
                    rally -> tag("video.badge.gamePoint")
                    else -> tag("video.narrator.setPoint")
                }
                // The point can be a chance for the two players, for example the last point of a table tennis match.
                val player = listOf(1, 2).filter { stakes.of(it) == top }.singleOrNull() ?: return NarrationLine(text)
                val chances = if (top == Stake.MATCH) matchChances else setChances
                return NarrationLine(text, count(chances[player] + 1), player = player)
            }
            val receiver = breakPointOf(index, state, server) ?: return null
            return NarrationLine(tag("video.narrator.breakPoint"), count(gameChances[receiver] + 1), player = receiver)
        }

        /** The receiver who can win the game of the server with this point, or null. */
        private fun breakPointOf(index: Int, state: MatchState, server: Int?): Int? {
            if (server == null || state.isTiebreak || rules.manualScoring) return null
            return other(server).takeIf { timeline.stakesOfPoint[index].of(it) >= Stake.GAME }
        }

        private fun info(state: MatchState, server: Int?): NarrationLine? {
            if (rally) return null
            val start = state.p1Pts == 0 && state.p2Pts == 0
            if (state.isTiebreak) {
                return if (start && rules.structure == MatchStructure.SETS) NarrationLine(tag("video.narrator.tiebreak")) else null
            }
            if (state.p1Pts == state.p2Pts && state.p1Pts >= 3) {
                // A golden point and a star point have their own badge.
                if (ScoringEngine.isDecidingPoint(state, rules)) return null
                return NarrationLine(tag("video.narrator.deuce"), count(state.p1Pts - 2))
            }
            if (!start || server == null || rules.structure != MatchStructure.SETS) return null
            val games = state.games(server) + 1
            if (games < rules.gamesPerSet || games - state.games(other(server)) < 2) return null
            val match = state.sets(server) + 1 >= rules.setsToWin()
            return NarrationLine(tag(if (match) "video.narrator.servesForMatch" else "video.narrator.servesForSet"), player = server)
        }

        private fun result(index: Int, clip: PointV1, state: MatchState, server: Int?, winner: Int): Pair<NarrationLine?, NarrationLine?> {
            val loser = other(winner)
            val next = timeline.statesAfterPoint[index]
            val sets = timeline.setsAfterPoint[index]
            val setEnded = sets.size > if (index == 0) 0 else timeline.setsAfterPoint[index - 1].size
            val gameEnded = !rally && !state.isTiebreak && (setEnded || next.games(winner) > state.games(winner))
            val stakes = timeline.stakesOfPoint[index]
            val breakPoint = breakPointOf(index, state, server)
            val popups = ArrayList<Candidate>()
            fun popup(weight: Int, text: String, value: String? = null, detail: String? = names[winner], player: Int = winner) {
                popups += Candidate(weight, NarrationLine(text, value, detail, player))
            }

            // The counts up to this point.
            scored++
            gamePoints++
            setPoints.add(winner)
            pointRow = if (pointRowPlayer == winner) pointRow + 1 else 1
            pointRowPlayer = winner
            if (server != null && !rally) {
                val side = (state.p1Pts + state.p2Pts) % 2
                served.add(server)
                sideServed[side].add(server)
                if (winner == server) {
                    wonOnServe.add(server)
                    sideWon[side].add(server)
                }
            }
            for (player in 1..2) {
                when (stakes.of(player)) {
                    Stake.MATCH -> matchChances.add(player)
                    Stake.SET -> setChances.add(player)
                    else -> Unit
                }
            }
            if (breakPoint != null) {
                gameChances.add(breakPoint)
                breakChances.add(breakPoint)
            }
            for (player in 1..2) noteWorstGameScore(player, next, gameEnded || setEnded)

            val saved = when {
                stakes.of(loser) == Stake.MATCH ->
                    NarrationLine(tag("video.narrator.matchPointSaved"), count(matchChances[loser]), player = winner)
                stakes.of(loser) == Stake.SET -> NarrationLine(
                    tag(if (rally) "video.narrator.gamePointSaved" else "video.narrator.setPointSaved"), count(setChances[loser]), player = winner,
                )
                breakPoint == loser -> NarrationLine(tag("video.narrator.breakPointSaved"), count(gameChances[loser]), player = winner)
                else -> null
            }
            val marked = markedEvent(clip, server, winner, ::popup)
            var after = if (rules.manualScoring) marked else saved ?: marked

            if (pointRow in POINT_STREAKS) {
                val key = if (pointRow == POINT_STREAKS.first()) "video.narrator.pointsInRow" else "video.narrator.pointsInRow.2"
                popup(65, tr(key, "count" to pointRow), DisplayFormats.integer(pointRow))
            }
            val lengthMs = clip.endMs - clip.startMs
            if (scored > MIN_POINTS_FOR_LONGEST && lengthMs >= LONG_POINT_MS && lengthMs >= longestPointMs * LONG_POINT_SHARE) {
                popup(55, tr("video.narrator.longestPoint"))
            }
            longestPointMs = maxOf(longestPointMs, lengthMs)

            if (gameEnded) gameResult(server, winner, ::popup)?.let { after = it }
            if (!setEnded && gameEnded) noteWorstSetScore(next)
            // A single tiebreak is a full match, so it has no set result.
            if (setEnded && (rally || rules.structure == MatchStructure.SETS)) after = setResult(sets, next, winner, ::popup)
            if (next.matchEnded) {
                if (!rally && rules.structure == MatchStructure.SETS) after = NarrationLine(tag("video.narrator.match"), player = winner)
                val won = sets.map { setScore(it, winner) }
                val value = won.singleOrNull() ?: score(next.sets(winner), next.sets(loser))
                popup(100, tr("video.narrator.winsMatch", "name" to names[winner]), value, won.joinToString(", ").ifEmpty { null })
            }
            if (gameEnded || setEnded) startGame()
            if (setEnded) startSet()
            return after to chosen(popups)
        }

        /** An ace or a double fault of the advanced markup, and the lines of the Pro level. */
        private fun markedEvent(
            clip: PointV1,
            server: Int?,
            winner: Int,
            popup: (Int, String, String?, String?, Int) -> Unit,
        ): NarrationLine? {
            val ending = details[clip.id]?.ending
            val pro = level == NarratorLevel.PRO
            if (packs.of(clip.id)?.kind == ClipKind.DOUBLE_FAULT) {
                if (server == null) return null
                return NarrationLine(tag("video.narrator.doubleFault"), countAndShare(doubleFaults.add(server), served[server]), player = server)
            }
            when (ending) {
                Ending.ACE -> {
                    val inGame = gameAces.add(winner)
                    if (pro && inGame >= 2) {
                        popup(61, tr("video.narrator.acesInGame", "count" to inGame), DisplayFormats.integer(inGame), names[winner], winner)
                    }
                    return NarrationLine(tag("video.narrator.ace"), countAndShare(aces.add(winner), served[winner]), player = winner)
                }
                Ending.WINNER -> {
                    val all = winners.add(winner)
                    if (pro && all % 5 == 0) popup(58, tr("video.narrator.winners", "count" to all), DisplayFormats.integer(all), names[winner], winner)
                }
                Ending.UNFORCED_ERROR -> {
                    val player = other(winner)
                    val inGame = gameErrors.add(player)
                    if (pro && inGame >= 3) {
                        popup(59, tr("video.narrator.errorsInGame", "count" to inGame), DisplayFormats.integer(inGame), names[player], player)
                    }
                }
                else -> Unit
            }
            return null
        }

        /** For example "3 · 12%": the number of aces, and their share of the service points. The first one has no number. */
        private fun countAndShare(count: Int, servicePoints: Int): String? {
            val number = count(count) ?: return null
            return if (servicePoints > 0) "$number · ${percent(count, servicePoints)}" else number
        }

        /** The end of a game that is not a tiebreak. Returns the tag, or null when the server won the game. */
        private fun gameResult(server: Int?, winner: Int, popup: (Int, String, String?, String?, Int) -> Unit): NarrationLine? {
            val loser = other(winner)
            val name = names[winner]
            val broken = server == loser
            games++
            gameRow = if (gameRowPlayer == winner) gameRow + 1 else 1
            gameRowPlayer = winner
            gameWorst[winner]?.let { popup(85, tr("video.narrator.gameFrom", "score" to it), it, name, winner) }
            if (gameRow >= GAME_STREAK) {
                val key = if (gameRow == GAME_STREAK) "video.narrator.gamesInRow" else "video.narrator.gamesInRow.2"
                popup(STRONG, tr(key, "count" to gameRow), DisplayFormats.integer(gameRow), name, winner)
            }
            if (gamePoints >= LONG_GAME_POINTS) {
                val detail = if (gamePoints > longestGame) tr("video.narrator.longestGame") else name
                popup(70, tr("video.narrator.longGame", "count" to gamePoints), DisplayFormats.integer(gamePoints), detail, 0)
            }
            longestGame = maxOf(longestGame, gamePoints)
            if (gamePoints == 4) {
                popup(60, tr(if (broken) "video.narrator.loveBreak" else "video.narrator.loveGame"), score(4, 0), name, winner)
            }
            if (server == null) return null
            if (!broken) {
                val saved = gameChances[loser]
                if (saved >= 2) popup(75, tr("video.narrator.savedInGame", "count" to saved), DisplayFormats.integer(saved), name, winner)
                val held = holds.add(winner)
                if (held >= HOLD_STREAK && held % 2 == 0) {
                    popup(50, tr("video.narrator.holds", "count" to held), DisplayFormats.integer(held), name, winner)
                }
                serveShare(winner, popup)
                breakOfLastGame = 0
                return null
            }
            holds[server] = 0
            val won = breaksWon.add(winner)
            if (breakChances[winner] >= 2) {
                popup(
                    62, tr("video.narrator.breakPoints", "won" to won, "total" to breakChances[winner]),
                    "${DisplayFormats.integer(won)}/${DisplayFormats.integer(breakChances[winner])}", name, winner,
                )
            }
            val back = breakOfLastGame == loser
            breakOfLastGame = winner
            return NarrationLine(tag(if (back) "video.narrator.breakBack" else "video.narrator.break"), player = winner, good = true)
        }

        /** The share of the points that [server] won on serve, and from one side of the court. */
        private fun serveShare(server: Int, popup: (Int, String, String?, String?, Int) -> Unit) {
            val deuceSide = sideServed[0][server]
            val adSide = sideServed[1][server]
            if (sideTold[server] == 0 && deuceSide >= MIN_SIDE_POINTS && adSide >= MIN_SIDE_POINTS) {
                val deuceShare = sideWon[0][server].toDouble() / deuceSide
                val adShare = sideWon[1][server].toDouble() / adSide
                val side = if (deuceShare > adShare) 0 else 1
                if (kotlin.math.abs(deuceShare - adShare) >= SIDE_DIFFERENCE) {
                    val share = percent(sideWon[side][server], sideServed[side][server])
                    val key = if (side == 0) "video.narrator.serveSide.deuce" else "video.narrator.serveSide.ad"
                    popup(45, tr(key, "percent" to share), share, names[server], server)
                    return
                }
            }
            if (served[server] < MIN_SHARE_POINTS || games - shareGame < SHARE_GAP_GAMES) return
            val share = percent(wonOnServe[server], served[server])
            popup(40, tr("video.narrator.servePoints", "percent" to share), share, names[server], server)
        }

        private fun setResult(
            sets: List<ScoringEngine.SetScore>,
            next: MatchState,
            winner: Int,
            popup: (Int, String, String?, String?, Int) -> Unit,
        ): NarrationLine {
            val set = sets.last()
            val result = setScore(set, winner)
            val number = sets.size
            if (rally) {
                popup(90, tr("video.narrator.winsGame", "name" to names[winner], "number" to number), result, score(next.sets(winner), next.sets(other(winner))), winner)
                return NarrationLine(tag("video.narrator.game", "number" to number), result, player = winner)
            }
            if (setWorst[winner] >= SET_COMEBACK_GAMES) {
                popup(95, tr("video.narrator.setFrom", "score" to setWorstScore[winner]), setWorstScore[winner], names[winner], winner)
            }
            val points = tr("video.narrator.setPoints", "score" to score(setPoints[winner], setPoints[other(winner)]))
            popup(90, tr("video.narrator.winsSet", "name" to names[winner], "number" to number), result, points, winner)
            return NarrationLine(tag("video.narrator.set", "number" to number), result, player = winner)
        }

        /** The score of a set from the side of [player]. A match tiebreak gives its points, for example 10–8. */
        private fun setScore(set: ScoringEngine.SetScore, player: Int): String {
            val points = set.tiebreak && set.p1 + set.p2 == 1
            val first = if (points) set.tiebreakP1 else set.p1
            val second = if (points) set.tiebreakP2 else set.p2
            return if (player == 1) score(first, second) else score(second, first)
        }

        /** The most important line, when the last pop-up is long enough ago. */
        private fun chosen(popups: List<Candidate>): NarrationLine? {
            if (!level.hasPopups) return null
            val best = popups.maxByOrNull { it.weight } ?: return null
            val gap = if (level == NarratorLevel.PRO) PRO_GAP else NARRATOR_GAP
            if (best.weight < STRONG && scored - lastPopup < gap) return null
            lastPopup = scored
            when (best.weight) {
                40 -> shareGame = games
                45 -> sideTold[best.line.player] = 1
            }
            return best.line
        }

        /** Keeps the worst score of [player] in this game when it is 0–40 or 15–40. */
        private fun noteWorstGameScore(player: Int, next: MatchState, ended: Boolean) {
            if (ended || rally || next.isTiebreak || rules.manualScoring) return
            val mine = next.points(player)
            if (next.points(other(player)) != 3 || mine > 1 || gameWorst[player] != null) return
            gameWorst[player] = if (mine == 0) "0–40" else "15–40"
        }

        private fun noteWorstSetScore(next: MatchState) {
            for (player in 1..2) {
                val behind = next.games(other(player)) - next.games(player)
                if (behind <= setWorst[player]) continue
                setWorst[player] = behind
                setWorstScore[player] = score(next.games(player), next.games(other(player)))
            }
        }

        private fun startGame() {
            gamePoints = 0
            gameChances.clear()
            gameErrors.clear()
            gameAces.clear()
            gameWorst.fill(null)
        }

        private fun startSet() {
            setChances.clear()
            setPoints.clear()
            setWorst.clear()
            sideTold.clear()
            breakOfLastGame = 0
        }

        private fun endRows() {
            pointRow = 0
            pointRowPlayer = 0
            gameRow = 0
            gameRowPlayer = 0
            holds.clear()
        }
    }
}
