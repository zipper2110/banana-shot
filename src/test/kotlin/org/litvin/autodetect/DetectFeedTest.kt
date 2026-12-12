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
    fun `the lab file shows the lab tools by default, and labTools false gives the release view`() {
        val root = Files.createTempDirectory("detect-lab").toFile()
        try {
            val python = File(root, "python.exe").apply { writeText("") }
            val script = File(root, "detect.py").apply { writeText("") }
            fun lab(extra: String): DetectLab? {
                val json = """{"python": ${quote(python)}, "script": ${quote(script)}, "workRoot": ${quote(root)}$extra}"""
                File(root, DetectLab.FILE_NAME).writeText(json)
                return DetectLab.load(root)
            }
            val lab = lab("")!!
            assertTrue(lab.labTools)
            assertFalse(lab.roughOnly)
            assertTrue(lab(""", "labTools": false""")!!.roughOnly)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `the Rough stages are the stages of a run with no ball pass`() {
        assertEquals(listOf("media", "audio", "image", "rallies"), DetectStage.ROUGH.map { it.code })
    }

    private fun quote(file: File) = "\"" + file.absolutePath.replace("\\", "\\\\") + "\""
}
