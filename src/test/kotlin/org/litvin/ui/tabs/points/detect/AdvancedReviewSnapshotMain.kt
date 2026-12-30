package org.litvin.ui.tabs.points.detect

import org.litvin.adjustments.AdjustmentsV1
import org.litvin.autodetect.ChainShot
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectJson
import org.litvin.autodetect.DetectResult
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.DetectedFault
import org.litvin.autodetect.DetectedRally
import org.litvin.autodetect.EndsRecord
import org.litvin.autodetect.ImportRecord
import org.litvin.autodetect.ImportRow
import org.litvin.autodetect.ShotChain
import org.litvin.i18n.AppLanguage
import org.litvin.i18n.I18n
import org.litvin.i18n.Messages
import org.litvin.media.MediaScreen
import org.litvin.media.OverlayShape
import org.litvin.points.AutoKind
import org.litvin.points.AutoMarkV1
import org.litvin.points.EdlIO
import org.litvin.points.PointV1
import org.litvin.scoring.Outcome
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoreV1
import org.litvin.scoring.ScoringMode
import org.litvin.ui.commons.AppLook
import org.litvin.ui.commons.AppTheme
import org.litvin.ui.flow.fakes.FakeMediaPlayer
import org.litvin.ui.tabs.points.PointsScoring
import org.litvin.ui.tabs.points.ui.ScoreSettingsEditor
import java.awt.Component
import java.awt.Container
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.Rectangle2D
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import javax.swing.JFrame
import javax.swing.SwingUtilities

/**
 * Step 5 of the advanced plan (layout A): the review of a made-up Advanced result in the paid app, as the user sees it.
 * 20 points of "Player 1" and "Player 2"; the first 8 are reviewed. Each point has shots (a serve and 2 to 5 more), a
 * winner probability, and point 9 comes after a serve fault. The selected point is 9, with the playhead after its third
 * shot: the list with the sure bars and the count "winners not sure", the line of the point (near end, Swap players,
 * detected winner, Court image), the court image and the chips on the video, and the shot marks under the bar.
 *
 * The fake player has no video and no mpv overlay: the program paints a plain picture as the video, and paints the chips
 * and the court image with Java2D. It writes `<out>/advanced-review-<size>-<lang>.png` and prints the fit problems
 * ([WizardFit]).
 *
 * Usage: AdvancedReviewSnapshotMain <out>; -Dwizard.languages=en,de,ru (default en), -Dreview.size=1441x830; the
 * smallest review area is 1280x700 (as in ReviewOptionBSnapshotMain).
 *
 * With -Dreview.real=<project copy>, the program imports the newest result-*.json of `<copy>/autodetect` into a
 * temporary copy of the project ([DetectImport.apply], default settings) and shows that result. It reads the copy
 * only. It selects the first point with a winner that is not sure and 3 bounces, and writes
 * `<out>/advanced-review-real-<size>-<lang>.png`. Use a COPY of a project of the user, never the project itself. With
 * -Dreview.start=true the review selects its own start point (the first open point of a game to check).
 * -Dreview.swapped and -Dreview.lookSwaps give the players of the import of the project (its import-*.json).
 * Step B: -Dreview.row=<i> selects the point of row i of the result. With -Dreview.moveEnd=<ms> and
 * -Dreview.lab=<python>;<detect.py>, the review moves the end of the selected point there and judges it again with the
 * lab script ([org.litvin.autodetect.ClipJudge]); the picture shows the new outcome. The "work" folder of the result
 * must be a COPY.
 */
object AdvancedReviewSnapshotMain {
    @JvmStatic
    fun main(args: Array<String>) {
        System.setProperty(org.litvin.shared.util.Edition.PROPERTY, "true")
        SwingUtilities.invokeAndWait { AppLook.start(AppTheme.DEFAULT) }
        val out = File(args[0]).apply { mkdirs() }
        val (w, h) = (System.getProperty("review.size") ?: "1441x830").split('x').map(String::toInt)
        val languages = System.getProperty("wizard.languages")?.split(",")?.map(String::trim) ?: listOf("en")
        val real = System.getProperty("review.real")?.let(::File)
        var problems = 0
        for (code in languages) {
            I18n.install(Messages.of(AppLanguage.entries.first { it.code == code }))
            val asIs = System.getProperty("review.asIs") == "true"
            problems += page(out, code, w, h, if (real == null) ::madeUp else if (asIs) { dir -> asIsScene(real, dir) } else { dir -> realScene(real, dir) })
        }
        println(if (problems == 0) "ALL FITS" else "$problems FIT PROBLEMS")
        System.exit(if (problems == 0) 0 else 1)
    }

    /** 20 made-up points of about 6 to 12 s, with gaps of 8 to 14 s. */
    private fun points(): List<PointV1> {
        val random = java.util.Random(11)
        var t = 12_000
        return (1..20).map { n ->
            val length = 6_000 + random.nextInt(7) * 1_000
            PointV1(id = "p$n", startMs = t, endMs = t + length, auto = AutoMarkV1(AutoKind.RALLY, 90, false, nearPlayer = 1)).also {
                t += length + 8_000 + random.nextInt(7) * 1_000
            }
        }
    }

    /** The made-up rally of each point: shots at 1.2 s steps that alternate the ends, and a winner probability. */
    private fun rally(point: PointV1, n: Int): DetectedRally {
        val start = point.startMs / 1000.0
        val count = 3 + n % 4
        val confidence = listOf(0.97, 0.93, 0.62, 0.91, 0.88, 0.79, 0.96, 0.9, 0.94, 0.71)[n % 10]
        val shots = (0 until count).map { i ->
            val near = i % 2 == 0
            val last = i == count - 1
            ChainShot(
                t = start + 1.0 + i * 1.2,
                near = near,
                end = if (last) (if (n % 2 == 0) "out" else "net") else "in",
                kmh = if (i == 0) 150.0 + n * 2 else 95.0 + (i * 13 + n * 7) % 40,
                court = if (last && n % 2 == 1) null else listOf((i * 1.7 + n) % 6.0 - 3.0, if (near) 5.5 + (i % 3) else -5.5 - (i % 3)),
                tEnd = start + 1.0 + i * 1.2 + 0.7,
            )
        }
        return DetectedRally(
            start = start, end = point.endMs / 1000.0, winner = if (n % 3 == 1) "P2" else "P1", confidence = confidence,
            confidentLevel = listOf(4, 3, 0, 3, 2, 1, 4, 3, 4, 0)[n % 10],
            p1Near = true, serverNear = n % 4 < 2, chain = ShotChain(shots = shots),
            fault = if (n == 8) DetectedFault(t = start - 4.0) else null,
        )
    }

    /** What a page shows: the points, the players, the keys before the picture, the selected point and the time. */
    private class Scene(
        val points: List<PointV1>,
        val select: String,
        val timeMs: Long,
        val name: String,
        val keys: ((String) -> Unit) -> Unit = {},
    )

    /** The made-up result in [dir]: point 9 selected, the first 8 reviewed. */
    private fun madeUp(dir: File): Scene {
        val points = points()
        val rallies = points.mapIndexed { i, p -> rally(p, i) }
        // The import gave each point the detected winner
        val outcomes = points.indices.associate { i -> points[i].id to if (rallies[i].winner == "P2") Outcome.P2 else Outcome.P1 }
        ScoreIO.writeForProjectDir(dir.path, ScoreV1(outcomes = outcomes, scoreSettingsReviewed = true, scoringMode = ScoringMode.ADVANCED))
        EndsRecord.write(dir, EndsRecord(skipped = true))
        val folder = File(dir, DetectImport.FOLDER).apply { mkdirs() }
        DetectJson.mapper.writeValue(File(folder, "result-1.json"), DetectResult(settings = mapOf("level" to "advanced"), rallies = rallies))
        DetectJson.mapper.writeValue(
            File(folder, "import-1.json"),
            ImportRecord("2026-12-30T10:00:00", "result-1.json", DetectSettings(), rallies.indices.map { ImportRow(it, pointId = points[it].id) }),
        )
        // The playhead after the bounce of the third shot of point 9: the court shows 3 bounces
        return Scene(points, "p9", points[8].startMs + 4_500L, "advanced-review") { key ->
            // The first 8 points: the detected winner with an ending (winner, unforced error of the other, ace), and R
            rallies.take(8).forEachIndexed { i, r ->
                key(if (r.winner == "P2") listOf("0", "8", "7")[i % 3] else listOf("1", "3", "4")[i % 3])
                key("R")
            }
        }
    }

    /** A copy of a real project: its newest result is imported into [dir], a temporary copy of the project files. */
    /**
     * -Dreview.asIs=true: the project copy as it is, with its own import records (no new import). -Dreview.row=<i> selects
     * the point of row i of the newest import record.
     */
    private fun asIsScene(copy: File, dir: File): Scene {
        copy.copyRecursively(dir, overwrite = true)
        val record = DetectImport.newestRun(dir)!!.first
        val wanted = System.getProperty("review.row")!!.toInt()
        val id = record.rows.first { it.rally == wanted }.pointId!!
        val points = EdlIO.readForProjectDir(dir.path).points
        val point = points.first { it.id == id }
        println("as is: ${points.size} points, record ${record.created}; selected $id ${point.startMs}..${point.endMs}")
        return Scene(points, id, point.startMs + 1500L, "advanced-review-asis")
    }

    private fun realScene(copy: File, dir: File): Scene {
        listOf("score.json", "edl.json", "adjustments.json").map { File(copy, it) }.filter { it.isFile }.forEach { it.copyTo(File(dir, it.name)) }
        // -Dreview.asIs=true: a copy of a project after its import; the review opens it as it is, with no new import
        val asIs = System.getProperty("review.asIs") == "true"
        if (asIs) File(copy, DetectImport.FOLDER).copyRecursively(File(dir, DetectImport.FOLDER))
        val source = File(copy, DetectImport.FOLDER).listFiles { f -> f.name.startsWith("result-") && f.name.endsWith(".json") }!!.maxBy { it.name }
        val resultFile = File(File(dir, DetectImport.FOLDER).apply { mkdirs() }, source.name)
        if (!asIs) source.copyTo(resultFile)
        // The ball data of the same run, for the ball on the video
        File(source.parentFile, source.name.replaceFirst("result-", "overlay-")).takeIf { it.isFile }
            ?.takeIf { !asIs }?.let { it.copyTo(File(resultFile.parentFile, it.name)) }
        // -Dreview.swapped=true and -Dreview.lookSwaps=true,true: the players of the import of the user's project
        val swapped = System.getProperty("review.swapped") == "true"
        val lookSwaps = System.getProperty("review.lookSwaps")?.split(",")?.map { it.trim() == "true" }
        if (!asIs) DetectImport.apply(dir, resultFile, DetectSettings(), swapped = swapped, lookSwaps = lookSwaps)
        val result = DetectResult.read(resultFile)
        val record = DetectImport.newestRun(dir)!!.first
        val points = EdlIO.readForProjectDir(dir.path).points
        // The first row with a winner that is not sure and 3 bounces on the court, or the row -Dreview.row
        val wanted = System.getProperty("review.row")?.toInt()
        val row = record.rows.first { row ->
            if (wanted != null) return@first row.rally == wanted && row.pointId != null
            val rally = result.rallies[row.rally]
            row.pointId != null && rally.winner != null && (rally.confidence ?: 1.0) < AdvancedReview.NOT_SURE_BELOW &&
                (rally.chain?.shots?.take(3)?.count { it.court != null } ?: 0) == 3
        }
        val third = result.rallies[row.rally].chain!!.shots[2]
        val sure = result.rallies.count { it.winner != null && (it.confidence ?: 1.0) < AdvancedReview.NOT_SURE_BELOW }
        println("real: ${points.size} points, ${result.rallies.count { it.winner != null }} winners, $sure not sure; selected ${row.pointId} at ${third.tEnd} s")
        return Scene(points, row.pointId!!, ((third.tEnd ?: third.t) * 1000 + 400).toLong(), "advanced-review-real")
    }

    /** The fake player, with a video of 2 hours: the fake alone stops at 10 s, before the made-up points. */
    private class LongPlayer(private val fake: FakeMediaPlayer) : org.litvin.media.SwingMediaPlayer by fake {
        private var timeMs = 0L
        override fun seek(ms: Long) {
            timeMs = ms.coerceIn(0L, totalDurationMs())
        }
        override fun currentTimeMs(): Long = timeMs
        override fun totalDurationMs(): Long = 7_200_000L
    }

    /** The players come from the score of the project, with their colors, as in the app (SwingPointsPanel). */
    private class Host(var list: List<PointV1>, val scoring: PointsScoring) : ReviewPoints {
        override val players get() = scoring.scorePlayers
        override fun points() = list.sortedBy { it.startMs }
        override val matchRangeMs: LongRange? = null
        override fun winnerOf(pointId: String) = scoring.outcomeSet(pointId) ?: Outcome.NONE
        override fun winnerSet(pointId: String) = scoring.outcomeSet(pointId)
        override fun scoreboardAt(timeMs: Long) = scoring.scoreboardAt(timeMs)
        override fun markup(onScoreChanged: () -> Unit): ReviewMarkup {
            val markup = ReviewMarkup(scoring.reviewScoring {})
            scoring.reviewShown(ReviewRenderer { markup.render(); onScoreChanged() })
            return markup
        }
        override fun switchServer(pointId: String) = scoring.switchServerOf(pointId)
        override fun setServer(pointId: String, player: Int) = scoring.setServerOf(pointId, player)
        override fun gameMarks() = scoring.gameMarks()
        override fun scoreSetIds() = scoring.scoreSetIds()
        override fun serverOf(pointId: String) = scoring.serverOf(pointId)
        override fun gamePlaces() = scoring.gamePlaces()
        override fun serveSideOf(pointId: String) = scoring.serveSideOf(pointId)
        override fun matchRules() = scoring.matchRules
        override fun setBounds(pointId: String, startMs: Long, endMs: Long): Boolean {
            // As the app (PointsDispatcher.updatePoint): the project keeps the bounds in steps of 10 ms
            val s = org.litvin.shared.util.Timecode.roundTo10ms(startMs)
            val e = org.litvin.shared.util.Timecode.roundTo10ms(endMs)
            list = list.map { if (it.id == pointId) it.copy(startMs = s, endMs = e) else it }
            scoring.setPoints(list)
            return true
        }
        override fun setDetectedWinner(pointId: String, winner: Outcome, percent: Int?) = scoring.setDetectedWinner(pointId, winner)
        override fun deletePoint(pointId: String) {
            list = list.filter { it.id != pointId }
        }
        override fun addPoint(startMs: Long, endMs: Long): String? = null
        override fun markChecked(pointIds: Collection<String>) {
            list = list.map { if (it.id in pointIds && it.auto != null) it.copy(auto = it.auto.copy(checked = true)) else it }
        }
    }

    private fun page(out: File, code: String, width: Int, height: Int, prepare: (File) -> Scene): Int {
        val dir = Files.createTempDirectory("advanced-review").toFile()
        var found = 0
        try {
            val scene = prepare(dir)
            val points = scene.points
            lateinit var review: RoughReview
            lateinit var fake: LongPlayer
            lateinit var host: Host
            val start = System.getProperty("review.start") == "true"
            val moveEnd = System.getProperty("review.moveEnd")?.toLong()
            val judge = System.getProperty("review.lab")?.split(";")?.let { (python, script) ->
                org.litvin.autodetect.ClipJudge(org.litvin.autodetect.DetectLab(python = python, script = script, workRoot = dir.path))
            }
            SwingUtilities.invokeAndWait {
                val scoring = PointsScoring(
                    onStep = {}, onToggleFavorite = {}, onScoreChanged = {}, onError = {}, onOverlayChanged = {},
                    onScoreRequest = {}, loadFrame = {}, scoreSettingsEditor = ScoreSettingsEditor { _, current -> current },
                )
                scoring.load(dir.path)
                scoring.setPoints(points)
                host = Host(points, scoring)
                fake = LongPlayer(FakeMediaPlayer(MediaScreen.REPLAY_EDITOR))
                // -Dreview.start=true: the review selects its start point itself (the games list: a game to check)
                review = RoughReview(fake, File("video.mp4"), AdjustmentsV1(), host, if (start) null else points.first().id, dir, labelMode = false,
                    paid = { true }, clipJudge = judge) {}
                fun key(k: String) {
                    review.actionMap.get("review.$k")?.actionPerformed(null) ?: println("no key $k")
                }
                scene.keys(::key)
                if (!start) review.selectPoint(scene.select)
                // -Dreview.pick=N: with review.start, the review selects point N (1 is the first point)
                System.getProperty("review.pick")?.toInt()?.let { review.selectPoint(host.points()[it - 1].id) }
                if (moveEnd != null) {
                    val p = host.points().first { it.id == scene.select }
                    review.moveBoundsForTest(p.startMs.toLong(), moveEnd)
                }
            }
            // Step B: the judge answers on its own thread, then on the UI thread
            val t0 = System.nanoTime()
            while (moveEnd != null && judge != null && (System.nanoTime() - t0) < 30_000_000_000L) {
                Thread.sleep(100)
                var busy = true
                SwingUtilities.invokeAndWait { busy = review.judgingForTest }
                if (!busy) break
            }
            if (moveEnd != null) {
                println("judge: ${(System.nanoTime() - t0) / 1_000_000} ms; winner now ${host.winnerOf(scene.select)}")
                println("bounds-outcomes.json: " + File(File(dir, DetectImport.FOLDER), "bounds-outcomes.json").let { if (it.isFile) it.readText() else "none" })
            }
            SwingUtilities.invokeAndWait {
                review.readBallNowForTest()
                review.pointsChanged()
                fake.seek(scene.timeMs)
                review.onTime(fake.currentTimeMs())
                val frame = JFrame().apply {
                    contentPane = review
                    setSize(width, height)
                    addNotify()
                    validate()
                }
                fun lay(c: Container) {
                    c.doLayout()
                    c.components.filterIsInstance<Container>().forEach(::lay)
                }
                lay(review)
                frame.validate()
                // The scroll to the selected row waits for the layout of the list ([RoughReview.scrollForTest])
                review.scrollForTest()
                lay(review)
                if (start) {
                    review.gameHeadTexts.forEach { println("game: $it") }
                    val number = { id: String? -> id?.let { host.points().indexOfFirst { p -> p.id == it } + 1 } }
                    review.checkGamesForTest.forEach { (n, game) ->
                        println("facts: Game $n: ${game.reason} point=${number(game.pointId)} newWinner=${game.newWinner} " +
                            "suspects=${game.suspects.map(number)} probable=${game.probable.map(number)} " +
                            "changes=${game.changes.map { "${number(it.pointId)}->${it.newWinner}" }} gameWinner=${game.gameWinner} lastFirst=${game.lastPointFirst}")
                    }
                    // -Dreview.listStart=true: the list from its first row (the first game headers)
                    if (System.getProperty("review.listStart") == "true") {
                        review.scrollListToStartForTest()
                        lay(review)
                    }
                }
                // -Dreview.longDetected=true: the longest text beside the winner buttons (a changed winner, counting again,
                // and "The game fits if …"), to check that the line keeps one row
                if (System.getProperty("review.longDetected") == "true") {
                    review.setDetectedTextForTest(
                        org.litvin.i18n.tr("detect.review.winnerChanged", "from" to host.players.name(1), "to" to host.players.name(2)) +
                            " · " + org.litvin.i18n.tr("detect.review.judging") +
                            " · " + org.litvin.i18n.tr("review.games.fitsIf", "name" to host.players.name(1)),
                    )
                    lay(review)
                }
                val line = review.advancedLinePanelForTest
                val parts = line.components.filter { it.isVisible }
                println("line: height=${line.height} tops=${parts.map { it.y }} widths=${parts.map { "${it.width}/${it.preferredSize.width}" }}")
                val problems = WizardFit.fitProblems(review)
                found = problems.size
                println("$code ${review.width}x${review.height}: " + if (problems.isEmpty()) "all fits" else problems.joinToString("; "))
                val scale = frame.graphicsConfiguration.defaultTransform.scaleX
                val image = BufferedImage((review.width * scale).toInt(), (review.height * scale).toInt(), BufferedImage.TYPE_INT_RGB)
                val g = image.createGraphics()
                g.scale(scale, scale)
                review.printAll(g)
                paintVideo(g, review, fake.component)
                g.dispose()
                ImageIO.write(image, "png", File(out, "${if (start) "games-" else ""}${scene.name}-${width}x$height-$code.png"))
                review.close()
                frame.dispose()
            }
        } finally {
            dir.deleteRecursively()
        }
        return found
    }

    /** A plain picture as the 16:9 video, the chips of the review ([ReviewChipsAss]) and the court image over it. */
    private fun paintVideo(g: Graphics2D, review: RoughReview, video: Component) {
        val box = SwingUtilities.convertRectangle(video.parent, video.bounds, review)
        val w = minOf(box.width.toDouble(), box.height * 16.0 / 9.0)
        val h = w * 9.0 / 16.0
        val area = Rectangle2D.Double(box.x + (box.width - w) / 2, box.y + (box.height - h) / 2, w, h)
        g.color = java.awt.Color(0x6E7F8C)
        g.fill(area)
        g.color = java.awt.Color(0x3E6E9E)
        g.fill(Rectangle2D.Double(area.x + w * 0.12, area.y + h * 0.42, w * 0.76, h * 0.52))
        g.color = java.awt.Color(0xE8E8E8)
        g.stroke = java.awt.BasicStroke(2f)
        g.draw(Rectangle2D.Double(area.x + w * 0.2, area.y + h * 0.48, w * 0.6, h * 0.42))
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        // The ball and its bounces first: the chips, the board and the court image are over them
        drawShapes(g, review.ballShapesForTest(area))
        g.font = org.litvin.ui.commons.UiKit.font(12f, org.litvin.ui.commons.UiKit.Weight.SEMIBOLD)
        val metrics = g.fontMetrics
        ReviewChipsAss.place(review.chipsForTest, area, board = review.boardBoxForTest(area)).forEach { p ->
            val fill = p.chip.fill
            g.color = java.awt.Color(fill.red, fill.green, fill.blue, (p.chip.fillOpacity * 255).toInt())
            g.fill(java.awt.geom.RoundRectangle2D.Double(p.x, p.y, p.width, p.height, p.height, p.height))
            g.color = p.chip.ink
            g.drawString(p.chip.text, (p.x + (p.width - metrics.stringWidth(p.chip.text)) / 2).toFloat(), (p.y + (p.height + metrics.ascent - metrics.descent) / 2).toFloat())
        }
        // The scoreboard of the project, where the app puts it: the chips and the court image keep away from it
        review.boardForTest?.let { (scene, style) ->
            val at = org.litvin.export.scoreboard.ScoreboardAss.place(scene, style, area.x, area.y, area.width, area.height)
            org.litvin.ui.commons.ScoreboardSceneImage.draw(g, scene, at.x, at.y, at.scale)
        }
        drawShapes(g, review.courtShapesForTest(area))
    }

    /** Draws overlay shapes with Java2D, close to the libass result of the app (as in ReviewIphoneSnapshotTest). */
    private fun drawShapes(g: Graphics2D, shapes: List<OverlayShape>) {
        shapes.forEach { shape ->
            when (shape) {
                is OverlayShape.Rect -> {
                    val r = java.awt.geom.RoundRectangle2D.Double(shape.x, shape.y, shape.width, shape.height, 2 * shape.radius, 2 * shape.radius)
                    shape.fill?.let { g.color = it; g.fill(r) }
                    shape.stroke?.let { g.color = it; g.stroke = java.awt.BasicStroke(shape.strokeWidth.toFloat()); g.draw(r) }
                }
                is OverlayShape.Circle -> {
                    val c = java.awt.geom.Ellipse2D.Double(shape.centerX - shape.radius, shape.centerY - shape.radius, 2 * shape.radius, 2 * shape.radius)
                    shape.fill?.let { g.color = it; g.fill(c) }
                    shape.stroke?.let { g.color = it; g.stroke = java.awt.BasicStroke(shape.strokeWidth.toFloat()); g.draw(c) }
                }
                is OverlayShape.Line -> {
                    g.color = shape.color
                    g.stroke = java.awt.BasicStroke(shape.width.toFloat(), java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND)
                    g.draw(java.awt.geom.Line2D.Double(shape.x1, shape.y1, shape.x2, shape.y2))
                }
                is OverlayShape.Text -> {
                    var font = java.awt.Font(shape.font, if (shape.bold) java.awt.Font.BOLD else java.awt.Font.PLAIN, 100)
                    val m = g.getFontMetrics(font)
                    font = font.deriveFont((100.0 * shape.size / (m.ascent + m.descent)).toFloat())
                    g.font = font
                    g.color = shape.color
                    g.drawString(shape.text, shape.x.toFloat(), (shape.y + g.fontMetrics.ascent).toFloat())
                }
            }
        }
    }
}
