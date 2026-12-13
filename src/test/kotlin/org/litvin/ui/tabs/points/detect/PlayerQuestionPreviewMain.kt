package org.litvin.ui.tabs.points.detect

import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectImportLab
import org.litvin.autodetect.DetectResult
import org.litvin.ui.commons.AppTheme
import org.litvin.ui.commons.DialogKit
import org.litvin.ui.commons.Theme
import org.litvin.ui.tabs.points.ui.ScorePlayers
import java.awt.image.BufferedImage
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import javax.swing.SwingUtilities

/**
 * A115: saves the player questions ("Who is at the near end?") of a detection result as images, one image for each
 * look of the players (`question-1.png`, ...). No window shows: each dialog paints off the screen. The pictures come
 * from the work folder of the result (`work` in result.json, `kf/<picture+1>.jpg`).
 *
 * Run it from the repository root:
 * ```
 * mvn -q test-compile exec:java -Dexec.classpathScope=test -Dapp.mainClass=org.litvin.ui.tabs.points.detect.PlayerQuestionPreviewMainKt -Dexec.args="--result=D:/path/result.json"
 * ```
 * Options:
 * - `--result=<result.json>`: the detection result.
 * - `--out=<folder>`: the folder of the images. The default is `target/player-question-preview`.
 * - `--players=<name 1>,<name 2>`: the player names. The default is "Player 1,Player 2".
 */
fun main(args: Array<String>) {
    Locale.setDefault(Locale.US)
    val options = args.associate { arg ->
        require(arg.startsWith("--") && "=" in arg) { "Unknown argument: $arg. Use --result=, --out=, or --players=." }
        arg.removePrefix("--").substringBefore('=') to arg.substringAfter('=')
    }
    val unknown = options.keys - setOf("result", "out", "players")
    require(unknown.isEmpty()) { "Unknown options: $unknown. Use --result=, --out=, or --players=." }
    val result = DetectResult.read(File(requireNotNull(options["result"]) { "Give the result with --result=<result.json>." }))
    val out = File(options["out"] ?: "target/player-question-preview").apply { mkdirs() }
    val names = (options["players"] ?: "Player 1,Player 2").split(',')
    require(names.size == 2) { "Give two player names: --players=<name 1>,<name 2>." }
    val work = requireNotNull(result.work) { "The result has no work folder." }

    val questions = DetectImportLab.questionRallies(result, null)
    SwingUtilities.invokeAndWait {
        Theme.start(AppTheme.DARK)
        questions.forEachIndexed { k, (look, rally) ->
            val picture = File(work, "kf/%05d.jpg".format(Locale.ROOT, (rally.view?.pictureIndex() ?: rally.start.toInt()) + 1))
            val part = look?.let { PlayerQuestion.Part(k + 1, questions.size, result.looks[it].start) }
            // A136, A147: the question is the players step of the wizard, with the large answers in the page; this
            // window shows only that step.
            val body = org.litvin.ui.commons.Stack(gap = 18).apply {
                add(PlayerQuestion.body(picture.takeIf { it.isFile }, rally, part))
                add(PlayerQuestion.bigAnswers(ScorePlayers(names[0], names[1])) {})
            }
            val dialog = javax.swing.JDialog().apply {
                contentPane = DialogKit.content(DetectWizard.BODY_WIDTH + 2 * DialogKit.PAD_X, null, body, null)
                pack()
            }
            try {
                dialog.addNotify()
                dialog.validate()
                val pane = dialog.contentPane
                val image = BufferedImage(pane.width.coerceAtLeast(1), pane.height.coerceAtLeast(1), BufferedImage.TYPE_INT_RGB)
                val g = image.createGraphics()
                pane.printAll(g)
                g.dispose()
                val file = File(out, "question-${k + 1}.png")
                ImageIO.write(image, "png", file)
                println("${PlayerQuestion.title(part)}: rally at ${rally.start} s, picture ${picture.name} -> $file")
            } finally {
                dialog.dispose()
            }
        }
    }
    println("${questions.size} question(s), ${result.looks.size} look(s)")
}
