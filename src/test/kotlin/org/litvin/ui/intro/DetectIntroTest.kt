package org.litvin.ui.intro

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.litvin.i18n.tr
import org.litvin.media.PlayerStatus
import org.litvin.media.ReplaySound
import org.litvin.ui.commons.HintController
import org.litvin.ui.commons.HintId
import org.litvin.ui.commons.HintRegistry
import java.awt.GraphicsEnvironment
import java.io.File
import javax.swing.JButton
import javax.swing.JFrame
import javax.swing.SwingUtilities
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The intro video of the Detect tab (the author, 2026-12-19). */
class DetectIntroTest {
    private class Memory : IntroMemory {
        var shown = false
        override fun isShown() = shown
        override fun shown() {
            shown = true
        }
    }

    private class Hints : HintRegistry {
        val closed = HashSet<HintId>()
        override fun isDismissed(hint: HintId) = hint in closed
        override fun dismiss(hint: HintId) {
            closed += hint
        }
        override fun resetAll() = closed.clear()
    }

    private var frame: JFrame? = null
    private lateinit var anchor: JButton
    private val memory = Memory()
    private val hints = HintController(Hints()).apply { dialogShowing = { modal } }
    private var modal = false
    private var opened = 0
    private var closeIntro: (() -> Unit)? = null
    private val intro = StartupIntro(memory, hints) { onClosed ->
        opened++
        closeIntro = onClosed
    }

    @BeforeEach
    fun setUp() {
        assumeFalse(GraphicsEnvironment.isHeadless())
        SwingUtilities.invokeAndWait {
            anchor = JButton("Projects")
            frame = JFrame().apply {
                contentPane.add(anchor)
                setSize(400, 300)
                isVisible = true
            }
        }
    }

    @AfterEach
    fun tearDown() {
        SwingUtilities.invokeAndWait {
            hints.close()
            frame?.dispose()
        }
    }

    private fun onEdt(block: () -> Unit) = SwingUtilities.invokeAndWait(block)

    @Test
    fun `the intro opens once at the first start, after the statistics question, and What's new waits for it`() {
        val order = mutableListOf<String>()
        modal = true                                              // the statistics question is open
        onEdt {
            intro.start(anchor) { order += "overview help" }
            intro.afterIntro { order += "what's new" }
        }
        assertEquals(0, opened, "Not over the statistics question")
        modal = false
        onEdt { hints.dismiss(HintId.HELP_BUTTON) }               // the question closes: the queue runs again
        assertEquals(1, opened)
        assertTrue(memory.shown, "Got it, X and Esc all end it: the memory keeps the first open")
        assertEquals(emptyList(), order, "What's new waits until the intro closes")
        onEdt { closeIntro!!() }
        assertEquals(listOf("what's new", "overview help"), order)

        // The next start: no intro, What's new at once
        val next = StartupIntro(memory, hints) { opened++ }
        val later = mutableListOf<String>()
        onEdt {
            next.afterIntro { later += "what's new" }
            next.start(anchor) { later += "overview help" }
            hints.resetAll()                                       // "Show all hints again" does not reset it
        }
        assertEquals(listOf("what's new", "overview help"), later)
        assertEquals(1, opened)
        assertFalse(next.pending)
    }

    @Test
    fun `the captions are styled ASS with the times of the cues, and the key words in lime (the author, 2026-12-19)`() {
        val ass = DetectIntroMedia.ass()
        assertTrue("Style: Caption,Inter,84,&H00E0E4E6," in ass, ass)
        val lime = "{\\c&H46ECC8&}"
        val white = "{\\c&HE0E4E6&}"
        // The same text as S7's BananaShot-2.0-detect-intro.en.ass
        assertTrue("Dialogue: 0,0:00:00.30,0:00:02.00,Caption,,0,0,0,,{\\blur6}Your ${lime}match.$white\n" in ass, ass)
        assertTrue("Dialogue: 0,0:00:17.00,0:00:18.90,Caption,,0,0,0,,{\\blur6}Takes ${lime}10–50 min$white for each hour of video.\n" in ass, ass)
        assertTrue(ass.endsWith("Dialogue: 0,0:00:20.00,0:00:22.60,Caption,,0,0,0,,{\\blur6}Let's find your ${lime}points.$white\n"), ass)
        assertEquals("a (b) c", DetectIntroMedia.assText("a {b} c"), "A text cannot start an ASS tag")
        // Each catalog marks its key words in pairs
        for (language in org.litvin.i18n.AppLanguage.entries) {
            val messages = org.litvin.i18n.Messages.of(language)
            for ((_, _, key) in DetectIntroMedia.CUES) {
                val text = messages.text(key, emptyMap())
                assertEquals(0, text.count { it == '*' } % 2, "${language.code} $key: $text")
            }
        }
        val dir = kotlin.io.path.createTempDirectory("intro-").toFile()
        try {
            val file = assertNotNull(DetectIntroMedia.subtitles(dir, "en"))
            assertEquals(ass, file.readText())
            assertNotNull(DetectIntroMedia.video(dir), "The app has the intro video")
            assertNotNull(DetectIntroMedia.still(), "The app has the first frame")
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `the window opens on the poster, and play starts the video with sound and subtitles`() {
        val player = IntroFakePlayer()
        val subtitles = File("intro-en.ass")
        var made: DetectIntroDialog? = null
        onEdt {
            val dialog = DetectIntroDialog(frame, player, File("detect-intro.mp4"), subtitles, DetectIntroMedia.still())
            made = dialog
            dialog.isVisible = false
            assertEquals(emptyList(), player.calls, "No autoplay")
            assertFalse(dialog.muteButton.isVisible)
            assertFalse(dialog.replayButton.isVisible)
            dialog.play()
            assertEquals(listOf("load detect-intro.mp4"), player.calls)
            assertTrue(dialog.muteButton.isVisible)
            assertTrue(dialog.replayButton.isVisible)
            player.onReady!!.invoke()
        }
        onEdt { }   // the ready event runs on the EDT
        onEdt {
            val dialog = made!!
            assertEquals(subtitles, player.subtitles)
            assertEquals(ReplaySound(1.0, false, 50), player.sound, "With sound, at half of the full volume")
            assertEquals("play", player.calls.last())
            dialog.muteButton.doClick()
            assertEquals(ReplaySound(1.0, true, 50), player.sound)
            assertEquals(tr("intro.unmute"), dialog.muteButton.text)
            player.calls.clear()
            dialog.replayButton.doClick()
            assertEquals(listOf("seek 0", "play"), player.calls)
            dialog.close()
            assertTrue("close" in player.calls)
            assertEquals(null, player.onReady)
            assertFalse(dialog.isDisplayable)
        }
    }

    @Test
    fun `an error of the player or no video keeps the poster frame`() {
        val player = IntroFakePlayer()
        var made: DetectIntroDialog? = null
        onEdt {
            made = DetectIntroDialog(frame, player, File("detect-intro.mp4"), null, DetectIntroMedia.still())
            made!!.play()
            player.onStatusChanged!!.invoke(PlayerStatus.ERROR)
        }
        onEdt { }
        onEdt {
            val dialog = made!!
            assertTrue(dialog.showsStill)
            assertFalse(dialog.muteButton.isVisible)
            dialog.close()
            val without = DetectIntroDialog(frame, null, null, null, DetectIntroMedia.still())
            assertTrue(without.showsStill, "No video file")
            without.close()
        }
    }
}
