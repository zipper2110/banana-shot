package org.litvin.autodetect

import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** A194: the shared state of a run (DetectFeed) and the lab switch of the lab file. */
class DetectFeedTest {
    private val dir = File("project")

    @Test
    fun `the events of a runner give the same states as the lines of the lab script`() {
        fun run(apply: (DetectFeed) -> Unit): List<DetectState> {
            var now = 0L
            val feed = DetectFeed().apply { nowMs = { now } }
            val states = ArrayList<DetectState>()
            feed.listen { states += it }
            feed.begin(DetectState.Running(dir, startedAtMs = 0, stageStartedAtMs = 0, videoSeconds = 600.0, ballPass = false))
            now = 1_000
            apply(feed)
            return states
        }
        val lines = run { feed ->
            feed.line("@stage media start")
            feed.line("@progress media 0.5")
            feed.line("@stage audio start")
            feed.line("@stage image skip")
            feed.line("@stage rallies done 3.5")
        }
        val events = run { feed ->
            feed.stageStart("media")
            feed.progress("media", 0.5)
            feed.stageStart("audio")
            feed.stageSkip("image")
            feed.stageDone("rallies", 3.5)
        }
        assertEquals(lines, events)
        val last = assertIs<DetectState.Running>(events.last())
        assertEquals(DetectStage.AUDIO, last.stage)
        assertEquals(setOf("image"), last.skipped)
    }

    @Test
    fun `the file of a run of several files shows in its stage only`() {
        val feed = DetectFeed()
        feed.begin(DetectState.Running(dir))
        feed.stageStart("audio")
        feed.filePart(2, 2)
        assertEquals(2 to 2, (feed.state as DetectState.Running).let { it.fileNumber to it.fileCount })
        feed.stageStart("rallies")
        assertEquals(null to null, (feed.state as DetectState.Running).let { it.fileNumber to it.fileCount })
    }

    @Test
    fun `the end of a run and the reset reach the listeners`() {
        val feed = DetectFeed()
        val states = ArrayList<DetectState>()
        val stop = feed.listen { states += it }
        feed.begin(DetectState.Running(dir))
        feed.finished(dir, File(dir, "result.json"))
        feed.failed(dir, null, null)
        stop()
        feed.idle()
        assertEquals(3, states.size)
        assertIs<DetectState.Finished>(states[1])
        assertIs<DetectState.Failed>(states[2])
        assertEquals(DetectState.Idle, feed.state)
    }

    @Test
    fun `the Rough stages are the stages of a run with no ball pass`() {
        assertEquals(listOf("media", "audio", "image", "rallies", "serve"), DetectStage.ROUGH.map { it.code })
    }

    private fun quote(file: File) = "\"" + file.absolutePath.replace("\\", "\\\\") + "\""
}
