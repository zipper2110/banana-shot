package org.litvin.ui.tabs.points.ui

import org.litvin.i18n.AppLanguage
import org.litvin.i18n.I18n
import org.litvin.i18n.Messages
import org.litvin.points.PointV1
import org.litvin.scoring.Outcome
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoreOverrideV1
import org.litvin.scoring.ScorePairV1
import org.litvin.scoring.ScoreV1
import org.litvin.scoring.Sport
import org.litvin.ui.tabs.points.AutosaveState
import org.litvin.ui.tabs.points.PointDto
import org.litvin.ui.tabs.points.PointEventDto
import org.litvin.ui.tabs.points.PointsActions
import org.litvin.ui.tabs.points.PointsScoring
import org.litvin.ui.tabs.points.PointsViewState
import java.awt.Container
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.io.File
import java.lang.reflect.Proxy
import java.nio.file.Files
import javax.imageio.ImageIO
import javax.swing.JFrame
import javax.swing.SwingUtilities
import kotlin.math.ceil

/**
 * The points list of the Points tab with game rows (the user, 2026-12-15, "Game rows on the Points tab"), as a PNG at
 * the display scale of this JVM. Start it once with -Dsun.java2d.uiScale=1.0 and once with 1.25. No window shows on the
 * screen. The tennis score has 12 points: a game of Dima, a typed score of 5–3, a game of Yana, and the set of Dima
 * (6–4). The table tennis score ("tt") has 6 points: a game of Dima (11–0) and a game of Yana (11–9), with typed points.
 *
 * The program also compiles on a commit before the game rows: it sets the game row parts of [PointsTableView] only
 * when they exist. Thus the same program makes the "before" picture (with the GAME and SET badges) and the "after"
 * picture.
 *
 * Usage: PointsGameRowsSnapshotMain <out folder> <name> [tt]; -Dsnapshot.language=ru (default: the language of the JVM).
 */
object PointsGameRowsSnapshotMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val out = File(args[0]).apply { mkdirs() }
        val name = args.getOrElse(1) { "points" }
        val tableTennis = args.getOrNull(2) == "tt"
        System.getProperty("snapshot.language")?.let { code -> I18n.install(Messages.of(AppLanguage.entries.first { it.code == code })) }
        val winners = if (tableTennis) "111" + "222" else "1111" + "2222" + "1111"
        val points = winners.indices.map { PointV1(id = "p${it + 1}", startMs = (it + 1) * 20_000, endMs = (it + 1) * 20_000 + 9_000) }
        val outcomes = points.zip(winners.toList()).associate { (p, c) -> p.id to if (c == '1') Outcome.P1 else Outcome.P2 }
        val score = if (tableTennis) {
            ScoreV1(
                sport = Sport.TABLE_TENNIS,
                rules = Sport.TABLE_TENNIS.defaultRules(),
                player1Name = "Dima",
                player2Name = "Yana",
                outcomes = outcomes,
                // The user typed the points 10–0 after p2, and 9–10 after p5 (in the second game)
                scoreOverrides = mapOf("p2" to ScoreOverrideV1(points = ScorePairV1(10, 0)), "p5" to ScoreOverrideV1(points = ScorePairV1(9, 10))),
                scoreSettingsReviewed = true,
            )
        } else {
            ScoreV1(
                player1Name = "Dima",
                player2Name = "Yana",
                outcomes = outcomes,
                serverMarks = mapOf("p1" to Outcome.P1),
                // After the first game, the user typed the games 5–3
                scoreOverrides = mapOf("p4" to ScoreOverrideV1(games = ScorePairV1(5, 3))),
                scoreSettingsReviewed = true,
            )
        }
        val dir = Files.createTempDirectory("points-game-rows").toFile()
        try {
            ScoreIO.writeForProjectDir(dir.path, score)
            SwingUtilities.invokeAndWait {
                val scoring = PointsScoring(
                    onStep = {}, onToggleFavorite = {}, onScoreChanged = {}, onError = {}, onOverlayChanged = {},
                    onScoreRequest = {}, loadFrame = {},
                )
                scoring.load(dir.path)
                scoring.setPoints(points)
                val view = PointsTableView(noActions())
                view.winnerColor = scoring::winnerColor
                view.pointMarks = scoring::pointMarks
                setIfPresent(view, "setGameMarks", scoring, "listGameMarks")
                setIfPresent(view, "setSideName", scoring, "sideName")
                setIfPresent(view, "setSideColor", scoring, "sideColor")
                view.setState(
                    PointsViewState(
                        isPlaying = false, currentTimeMs = 0, selectedVisualIndex = 5, pendingDraftStartMs = null,
                        events = points.map { PointEventDto(PointDto(it.id, it.startMs.toLong(), it.endMs.toLong(), null)) },
                        autosave = AutosaveState(false, null),
                    ),
                )
                val frame = JFrame()
                frame.contentPane = view
                frame.addNotify()
                frame.setSize(TableColumns.SIDE_COLUMN_WIDTH, HEIGHT)
                frame.validate()
                lay(frame.contentPane)
                snapshot(frame, File(out, "$name-${(frame.graphicsConfiguration.defaultTransform.scaleX * 100).toInt()}.png"))
                println("game rows: " + names(view).count { it.startsWith("game-row-") })
                frame.dispose()
            }
        } finally {
            dir.deleteRecursively()
        }
        System.exit(0)
    }

    /**
     * Sets the property of [view] with the setter [setter] (Kotlin adds a module suffix to an internal setter) to a
     * function that calls [method] of [scoring]. Does nothing when the view has no such property (before the game rows).
     */
    private fun setIfPresent(view: PointsTableView, setter: String, scoring: PointsScoring, method: String) {
        val set = view.javaClass.methods.firstOrNull { it.name == setter || it.name.startsWith("$setter$") } ?: return
        val target = scoring.javaClass.methods.first { it.name == method }
        val none: () -> Any? = { target.invoke(scoring) }
        val oneSide: (Int) -> Any? = { side -> target.invoke(scoring, side) }
        set.invoke(view, if (target.parameterCount == 0) none else oneSide)
    }

    /** Actions that do nothing: the picture needs no click. */
    private fun noActions(): PointsActions = Proxy.newProxyInstance(
        PointsActions::class.java.classLoader, arrayOf(PointsActions::class.java),
    ) { _, method, _ -> if (method.returnType == java.lang.Boolean.TYPE) false else null } as PointsActions

    private fun names(c: java.awt.Component): List<String> =
        listOfNotNull(c.name) + ((c as? Container)?.components?.flatMap(::names) ?: emptyList())

    private fun lay(c: Container) {
        c.doLayout()
        c.components.filterIsInstance<Container>().forEach(::lay)
    }

    /** Paints the window at the scale of the display, as the screen shows it. */
    private fun snapshot(frame: JFrame, file: File) {
        val pane = frame.contentPane
        val t = frame.graphicsConfiguration?.defaultTransform ?: AffineTransform()
        val image = BufferedImage(ceil(pane.width * t.scaleX).toInt().coerceAtLeast(1), ceil(pane.height * t.scaleY).toInt().coerceAtLeast(1), BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.transform(AffineTransform.getScaleInstance(t.scaleX, t.scaleY))
        pane.printAll(g)
        g.dispose()
        ImageIO.write(image, "png", file)
        println("wrote $file")
    }

    private const val HEIGHT = 720
}
