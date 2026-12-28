package org.litvin.ui.tabs.points.ui

import org.litvin.ui.tabs.points.AutosaveState
import org.litvin.ui.tabs.points.CommentDto
import org.litvin.ui.tabs.points.PointDto
import org.litvin.ui.tabs.points.PointEventDto
import org.litvin.ui.tabs.points.PointPatch
import org.litvin.ui.tabs.points.PointsActions
import org.litvin.ui.tabs.points.PointsViewState
import org.litvin.ui.tabs.points.ReplayRowDto
import org.litvin.ui.tabs.points.TimelineEventDto
import org.litvin.points.PointV1
import org.litvin.scoring.Outcome
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoreOverrideV1
import org.litvin.scoring.ScorePairV1
import org.litvin.scoring.ScoreV1
import org.litvin.ui.tabs.points.detect.ReviewGameMarks
import java.awt.Component
import java.awt.Container
import java.awt.Point
import java.awt.event.MouseEvent
import javax.swing.JViewport
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PointsTableViewTest {
    @Test
    fun eventsAreOrderedBySourceTimeAndCommentRowShowsStableNumberAndText() {
        SwingUtilities.invokeAndWait {
            val view = PointsTableView(NoOpActions)
            view.setState(
                state(
                    PointEventDto(PointDto("pt-a", 1_000, 2_000, null)),
                    CommentDto(4, 500, 2_000, "Call was in", "#FFFFFF"),
                ),
            )

            assertEquals(listOf("Comment #4", "#1"), view.visibleTitles())
            assertTrue(view.visibleText().contains("Call was in"))
        }
    }

    @Test
    fun everyRowIs45PixelsHigh() {
        SwingUtilities.invokeAndWait {
            val view = PointsTableView(NoOpActions)
            view.setState(
                state(
                    PointEventDto(PointDto("pt-a", 1_000, 2_000, null)),
                    CommentDto(4, 3_000, 2_000, "Call was in", "#FFFFFF"),
                ),
            )
            view.setSize(360, 400)
            view.layoutRecursively()

            val rows = view.descendants().filterIsInstance<TableRow>()
            assertEquals(2, rows.size)
            assertTrue(rows.all { it.height == 45 }, "row heights: ${rows.map { it.height }}")
        }
    }

    @Test
    fun theSelectionShowsOnPointRowsOnly() {
        SwingUtilities.invokeAndWait {
            val view = PointsTableView(NoOpActions)
            view.setState(
                state(
                    PointEventDto(PointDto("pt-a", 1_000, 2_000, null)),
                    CommentDto(4, 3_000, 2_000, "Call was in", "#FFFFFF"),
                ),
            )

            view.updateSelection(0)
            assertEquals("#1", view.selectedTitle())
            view.updateSelection(1)
            assertNull(view.selectedTitle(), "a comment row has no selected state")
            // The pending point has no row, so its index selects nothing.
            view.updateSelection(2)
            assertNull(view.selectedTitle())
        }
    }

    @Test
    fun favoriteStarIsVisibleWithoutHoveringTheRow() {
        SwingUtilities.invokeAndWait {
            val view = PointsTableView(NoOpActions)
            view.setState(
                state(
                    PointEventDto(PointDto("pt-fav", 1_000, 2_000, null, favorite = true)),
                    PointEventDto(PointDto("pt-plain", 3_000, 4_000, null)),
                ),
            )

            assertTrue(findByName(view, "favorite-point-pt-fav")!!.isVisible, "favorite star should show at rest")
            assertFalse(findByName(view, "favorite-point-pt-plain")!!.isVisible, "plain point shows its star on hover only")
            assertFalse(findByName(view, "edit-point-pt-fav")!!.isVisible, "edit shows on hover only")
        }
    }

    @Test
    fun hoverButtonsMoveToTheRowUnderThePointer() {
        SwingUtilities.invokeAndWait {
            val view = PointsTableView(NoOpActions)
            view.setState(
                state(
                    PointEventDto(PointDto("pt-a", 1_000, 2_000, null)),
                    PointEventDto(PointDto("pt-b", 3_000, 4_000, null)),
                ),
            )
            val rows = view.descendants().filterIsInstance<PointRow>()
            val starA = findByName(view, "favorite-point-pt-a")!!
            val starB = findByName(view, "favorite-point-pt-b")!!

            dispatch(rows[0], MouseEvent.MOUSE_ENTERED)
            assertTrue(starA.isVisible, "row A shows its buttons on hover")
            assertTrue(findByName(view, "delete-point-pt-a")!!.isVisible)

            // The pointer goes from row A into row B. Row A gets no exit event of its own.
            dispatch(rows[1], MouseEvent.MOUSE_ENTERED)
            assertTrue(starB.isVisible, "row B shows its buttons on hover")
            assertFalse(starA.isVisible, "row A hides its buttons when row B gets the hover")
        }
    }

    @Test
    fun aClickOnARowSelectsItAndSeeksToItsStart() {
        val calls = mutableListOf<String>()
        val actions = object : PointsActions by NoOpActions {
            override fun selectByVisualIndex(index: Int) { calls += "select $index" }
            override fun seekTo(ms: Long) { calls += "seek $ms" }
        }
        SwingUtilities.invokeAndWait {
            val view = PointsTableView(actions)
            view.setState(state(PointEventDto(PointDto("pt-a", 1_000, 2_000, null)), CommentDto(4, 3_000, 2_000, "In", "#FFFFFF")))
            // A release outside the row is not a click, so the rows must have a size.
            view.setSize(360, 400)
            view.layoutRecursively()
            val rows = view.descendants().filterIsInstance<TableRow>()

            click(rows[1])

            assertEquals(listOf("select 1", "seek 3000"), calls)
        }
    }

    @Test
    fun aReplayWithManyDetailsHasTwoLines() {
        SwingUtilities.invokeAndWait {
            val few = ReplayRowDto(0, speed = 0.5, zoomFactor = null, muted = false, addedMs = 4_000)
            val many = ReplayRowDto(0, speed = 0.25, zoomFactor = 2.5, muted = true, freezeMs = 1_500, commentCount = 3, addedMs = 24_500)
            assertEquals(ReplayRow.REPLAY_HEIGHT, ReplayRow("p", few, 2_000, onOpen = {}, onDelete = {}).rowHeight)
            assertEquals(ReplayRow.TWO_LINES_HEIGHT, ReplayRow("p", many, 2_000, onOpen = {}, onDelete = {}).rowHeight)
        }
    }

    @Test
    fun eachReplayIsALowRowUnderItsPointAndKeepsTheVisualIndexes() {
        val calls = mutableListOf<String>()
        val actions = object : PointsActions by NoOpActions {
            override fun selectByVisualIndex(index: Int) { calls += "select $index" }
            override fun seekTo(ms: Long) { calls += "seek $ms" }
            override fun openReplays(id: String, replayIndex: Int?) { calls += "open $id $replayIndex" }
            override fun deleteReplay(id: String, replayIndex: Int) { calls += "delete $id $replayIndex" }
            override fun moveReplay(id: String, replayIndex: Int, delta: Int) { calls += "move $id $replayIndex $delta" }
        }
        SwingUtilities.invokeAndWait {
            val view = PointsTableView(actions)
            val replays = listOf(
                ReplayRowDto(0, speed = 0.5, zoomFactor = 2.0, muted = false, addedMs = 4_000),
                ReplayRowDto(1, speed = 0.25, zoomFactor = null, muted = true, addedMs = 4_000),
            )
            view.setState(
                state(
                    PointEventDto(PointDto("pt-a", 1_000, 2_000, null, replays = replays)),
                    CommentDto(4, 1_500, 2_000, "In", "#FFFFFF"),
                    PointEventDto(PointDto("pt-b", 3_000, 4_000, null)),
                ),
            )
            view.setSize(360, 400)
            view.layoutRecursively()

            // The replay rows come right after their point, also before a comment inside the point.
            assertEquals(listOf("#1", "Replay 1", "Replay 2", "Comment #4", "#2"), view.visibleTitles())
            val rows = view.descendants().filterIsInstance<TableRow>()
            // The second replay can have two lines: it depends on the width of its details in the font of the PC.
            val second = rows[2].rowHeight
            assertTrue(second == ReplayRow.REPLAY_HEIGHT || second == ReplayRow.TWO_LINES_HEIGHT)
            assertEquals(listOf(45, 30, second, 45, 45), rows.map { it.height })
            assertEquals(listOf(0, 45, 75, 75 + second, 120 + second), rows.map { it.y })
            assertEquals(listOf(0, TableRow.NO_INDEX, TableRow.NO_INDEX, 1, 2), rows.map { it.visualIndex })
            val replayRows = rows.filterIsInstance<ReplayRow>()
            assertEquals("0.5× · 2×", replayRows[0].details)
            assertEquals("0.25× · Muted", replayRows[1].details)

            click(replayRows[1])
            (findByName(view, "delete-replay-pt-a-0") as javax.swing.AbstractButton).doClick()
            click(rows[4])
            assertEquals(listOf("open pt-a 1", "delete pt-a 0", "select 2", "seek 3000"), calls)

            // On hover, the first replay can move down only, and the last replay can move up only.
            dispatch(replayRows[0], MouseEvent.MOUSE_ENTERED)
            assertFalse(replayRows[0].upButton.isVisible)
            assertTrue(replayRows[0].downButton.isVisible)
            dispatch(replayRows[1], MouseEvent.MOUSE_ENTERED)
            assertTrue(replayRows[1].upButton.isVisible)
            assertFalse(replayRows[1].downButton.isVisible)
            calls.clear()
            replayRows[0].downButton.doClick()
            replayRows[1].upButton.doClick()
            assertEquals(listOf("move pt-a 0 1", "move pt-a 1 -1"), calls)

            // A selection by visual index never marks a replay row.
            view.updateSelection(2)
            assertEquals("#2", view.selectedTitle())
            assertTrue(replayRows.none { it.selected })
        }
    }

    @Test
    fun aScrollAfterARebuildKeepsTheListAtTheEditedRow() {
        SwingUtilities.invokeAndWait {
            val view = PointsTableView(NoOpActions)
            val points = (0 until 20).map { PointDto("pt-$it", it * 10_000L, it * 10_000L + 5_000, null) }
            view.setState(state(*points.map(::PointEventDto).toTypedArray()))
            view.setSize(360, 200)
            view.layoutRecursively()
            val viewport = view.descendants().filterIsInstance<JViewport>().single()
            viewport.viewPosition = Point(0, 15 * 45)

            // Save of an edited point rebuilds the rows, then scrolls to the point before the next layout.
            val edited = points.mapIndexed { i, p -> if (i == 16) p.copy(label = "Edited") else p }
            view.setState(state(*edited.map(::PointEventDto).toTypedArray()))
            view.scrollToVisualIndex(16)

            assertEquals(15 * 45, viewport.viewPosition.y, "the list stays at the edited row")
        }
    }

    // ---- The game rows (the user, 2026-12-15, "Game rows on the Points tab")

    private val game = ReviewGameMarks.Mark(1, 1, 0)
    private val set = ReviewGameMarks.Mark(2, 6, 4, set = 1)

    private fun gameView(actions: PointsActions = NoOpActions, marks: () -> Map<String, ReviewGameMarks.Mark>) =
        PointsTableView(actions).apply {
            gameMarks = marks
            sideName = { if (it == 1) "Dima" else "Yana" }
            setState(
                state(
                    PointEventDto(PointDto("p1", 1_000, 2_000, null)),
                    PointEventDto(PointDto("p2", 3_000, 4_000, null, replays = listOf(ReplayRowDto(0, speed = 0.5, zoomFactor = null, muted = false, addedMs = 2_000)))),
                    CommentDto(4, 5_000, 1_000, "Call was in", "#FFFFFF"),
                    PointEventDto(PointDto("p3", 6_000, 7_000, null)),
                    PointEventDto(PointDto("p4", 8_000, 9_000, null)),
                ),
            )
        }

    @Test
    fun aGameRowFollowsTheLastPointOfItsGameAfterItsReplaysAndTheNumbersSkipIt() {
        SwingUtilities.invokeAndWait {
            val view = gameView { mapOf("p2" to game, "p3" to set) }
            assertEquals(
                listOf("#1", "#2", "Replay 1", "Game · Dima 1–0", "Comment #4", "#3", "Set 1 · Yana 6–4", "#4"),
                view.visibleTitles(),
            )
            assertEquals(listOf("Game · Dima 1–0", "Set 1 · Yana 6–4"), view.gameRowTexts())
            view.setSize(360, 600)
            view.layoutRecursively()
            val rows = view.descendants().filterIsInstance<GameRow>()
            assertEquals(listOf(GameRowPaint.GAME_HEIGHT, GameRowPaint.SET_HEIGHT), rows.map { it.height })
            assertEquals(listOf("game-row-p2", "game-row-p3"), rows.map { it.name })
        }
    }

    @Test
    fun theSelectionAndAClickSkipTheGameRows() {
        val calls = mutableListOf<String>()
        val actions = object : PointsActions by NoOpActions {
            override fun selectByVisualIndex(index: Int) { calls += "select $index" }
            override fun seekTo(ms: Long) { calls += "seek $ms" }
        }
        SwingUtilities.invokeAndWait {
            val view = gameView(actions) { mapOf("p2" to game, "p3" to set) }
            view.setSize(360, 600)
            view.layoutRecursively()
            val gameRows = view.descendants().filterIsInstance<GameRow>()
            assertTrue(gameRows.all { it.visualIndex == TableRow.NO_INDEX && !it.selectable })
            // The visual indexes are those of the events: p1 0, p2 1, the comment 2, p3 3, p4 4
            view.updateSelection(3)
            assertEquals("#3", view.selectedTitle())
            assertTrue(gameRows.none { it.selected })
            view.updateSelection(4)
            assertEquals("#4", view.selectedTitle())
            click(gameRows.first())
            assertEquals(emptyList<String>(), calls, "a click on a game row selects nothing and does not seek")
        }
    }

    @Test
    fun aScoreChangeBuildsTheGameRowsAgainAtOnce() {
        var marks = mapOf("p2" to game)
        SwingUtilities.invokeAndWait {
            val view = gameView { marks }
            assertEquals(listOf("Game · Dima 1–0"), view.gameRowTexts())
            val before = view.descendants().filterIsInstance<PointRow>().first()
            view.scoreChanged()                                          // the same game ends: no new rows
            assertTrue(before === view.descendants().filterIsInstance<PointRow>().first())
            marks = mapOf("p1" to game, "p4" to set)                  // a new winner moves the game end
            view.scoreChanged()
            assertEquals(listOf("#1", "Game · Dima 1–0", "#2", "Replay 1", "Comment #4", "#3", "#4", "Set 1 · Yana 6–4"), view.visibleTitles())
        }
    }

    /** A real project score: the rows come from [org.litvin.ui.tabs.points.PointsScoring.listGameMarks]. */
    private fun withScore(outcomes: String, overrides: Map<String, ScoreOverrideV1> = emptyMap(), block: (PointsTableView, org.litvin.ui.tabs.points.PointsScoring) -> Unit) {
        val points = outcomes.indices.map { PointV1(id = "p${it + 1}", startMs = (it + 1) * 10_000, endMs = (it + 1) * 10_000 + 2_000) }
        val score = ScoreV1(
            outcomes = points.zip(outcomes.toList()).mapNotNull { (p, c) -> if (c == '1') p.id to Outcome.P1 else if (c == '2') p.id to Outcome.P2 else null }.toMap(),
            scoreOverrides = overrides,
            scoreSettingsReviewed = true,
        )
        val dir = java.nio.file.Files.createTempDirectory("points-game-rows").toFile()
        try {
            ScoreIO.writeForProjectDir(dir.path, score)
            SwingUtilities.invokeAndWait {
                lateinit var view: PointsTableView
                val scoring = org.litvin.ui.tabs.points.PointsScoring(
                    onStep = {}, onToggleFavorite = {}, onScoreChanged = { view.scoreChanged() }, onError = {}, onOverlayChanged = {},
                    onScoreRequest = {}, loadFrame = {},
                )
                scoring.load(dir.path)
                scoring.setPoints(points)
                view = PointsTableView(NoOpActions).apply {
                    gameMarks = scoring::listGameMarks
                    sideName = scoring::sideName
                    sideColor = scoring::sideColor
                    setState(state(*points.map { PointEventDto(PointDto(it.id, it.startMs.toLong(), it.endMs.toLong(), null)) }.toTypedArray()))
                }
                block(view, scoring)
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun PointsTableView.titleAfter(): Map<String, String> {
        val titles = pointAndGameTitles()
        return titles.zipWithNext().filter { (a, b) -> a.startsWith("#") && !b.startsWith("#") }.associate { it }
    }

    @Test
    fun theProjectScoreGivesTheGameRowsAndAPointWithNoWinnerDoesNotEndAGame() {
        // p3 has no winner: it does not change the score, so the game of player 1 ends after p5
        withScore("11.11" + "2222") { view, scoring ->
            val p1 = scoring.sideName(1)
            val p2 = scoring.sideName(2)
            assertEquals(mapOf("#5" to "Game · $p1 1–0", "#9" to "Game · $p2 1–1"), view.titleAfter())
            assertEquals(null, scoring.pointMarks("p5")?.milestone, "no GAME badge on the row")
            scoring.setWinner("p3", Outcome.P1)                       // now the game ends after p4, at once
            assertEquals("Game · $p1 1–0", view.titleAfter()["#4"])
        }
    }

    @Test
    fun aSetEndIsASetRowAndTheGamesBeforeItAreGameRows() {
        withScore("1111".repeat(6) + "2222") { view, scoring ->
            val p1 = scoring.sideName(1)
            val after = view.titleAfter()
            assertEquals("Game · $p1 5–0", after["#20"])
            assertEquals("Set 1 · $p1 6–0", after["#24"])
            assertEquals("Game · ${scoring.sideName(2)} 1–0", after["#28"])
            assertEquals(7, view.gameRowTexts().size)
        }
    }

    @Test
    fun anOverrideMovesTheGameRows() {
        // After p2 the user typed the games 5–0: p3 and p4 then win the set 6–0
        withScore("1111", mapOf("p2" to ScoreOverrideV1(games = ScorePairV1(5, 0)))) { view, scoring ->
            val p1 = scoring.sideName(1)
            assertEquals("Set 1 · $p1 6–0", view.titleAfter()["#4"])
            // The typed games are a new game count after p2, so a game row follows p2 (the same rule as the review window)
            assertEquals("Game · $p1 5–0", view.titleAfter()["#2"])
        }
    }

    private fun state(vararg events: TimelineEventDto) = PointsViewState(
        isPlaying = false,
        currentTimeMs = 0,
        selectedVisualIndex = null,
        pendingDraftStartMs = null,
        events = events.toList(),
        autosave = AutosaveState(false, null),
    )

    private fun dispatch(target: Component, id: Int, modifiers: Int = 0) {
        target.dispatchEvent(MouseEvent(target, id, System.currentTimeMillis(), modifiers, 1, 1, 1, false, MouseEvent.BUTTON1))
    }

    /** A press and a release. The rows do not use the click event of Swing. */
    private fun click(target: Component) {
        dispatch(target, MouseEvent.MOUSE_PRESSED, MouseEvent.BUTTON1_DOWN_MASK)
        dispatch(target, MouseEvent.MOUSE_RELEASED)
    }

    private fun findByName(root: Component, name: String): Component? =
        root.descendants().firstOrNull { it.name == name }

    private fun Component.descendants(): List<Component> {
        val children = if (this is Container) components.flatMap { it.descendants() } else emptyList()
        return listOf(this) + children
    }

    private fun Component.layoutRecursively() {
        if (this is Container) {
            doLayout()
            components.forEach { it.layoutRecursively() }
        }
    }

    private object NoOpActions : PointsActions {
        override fun togglePlayPause() = Unit
        override fun seekTo(ms: Long) = Unit
        override fun jumpToSelected() = Unit
        override fun setStartAtPlayhead() = Unit
        override fun createPointAt(ms: Long) = Unit
        override fun editPoint(id: String, patch: PointPatch) = Unit
        override fun deletePoint(id: String) = Unit
        override fun toggleFavorite(id: String) = Unit
        override fun selectByVisualIndex(index: Int) = Unit
        override fun saveNow() = Unit
    }
}
