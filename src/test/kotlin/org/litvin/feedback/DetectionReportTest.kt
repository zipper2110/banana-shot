package org.litvin.feedback

import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.text.Normalizer
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** B-87: the error and the log of a failed detection go out with no personal path and no video name. */
class DetectionReportTest {
    @TempDir
    lateinit var dir: File

    private val home by lazy { File(dir, "Users/anna.berg") }
    private val videos by lazy { File(home, "Movies/Club final") }
    private val video by lazy { File(videos, "Anna vs Bea.MOV") }
    private val project by lazy { File(home, "Projects/Anna - Bea") }
    private val work by lazy { File(home, "Library/BananaShot/detect-work/Anna - Bea-1a2b3c4d") }

    private fun paths(vararg files: File = arrayOf(video)) = PersonalPaths(files.toList(), project, work, File(dir, "tmp"), home)

    @Test
    fun `the folders and the video name get labels, and the extension stays`() {
        assertEquals("bad-video <video>.MOV", paths().clean("bad-video ${video.name}"))
        val clean = paths().clean("open ${video.path}: no; ${project.path} | ${work.path}/run.log | ${home.path}/Library/x | ${dir.path}/tmp/a")
        val s = File.separator
        assertEquals("open <video folder>$s<video>.MOV: no; <project> | <work>/run.log | <home>/Library/x | <temp>/a", clean)
    }

    @Test
    fun `a path matches with other separators, double backslashes, other letters and decomposed accents`() {
        val forward = videos.path.replace('\\', '/')
        val escaped = videos.path.replace("\\", "\\\\")
        assertEquals("<video folder>/x <video folder>/x", paths().clean("$forward/x $escaped/x"))
        assertEquals("<video folder>", paths().clean(videos.path.uppercase()))
        val accent = File(videos, "José.mp4")
        val decomposed = Normalizer.normalize("José.mp4", Normalizer.Form.NFD)
        assertEquals("<video>.mp4", paths(accent).clean(decomposed))
        assertEquals("<video>.mp4", paths(File(videos, decomposed)).clean("José.mp4"))
    }

    @Test
    fun `the name of another user in a path is also out, and a longer name is not a part of the home folder`() {
        assertEquals("""C:\Users\<user>\AppData\Local\Temp\x.dll""", paths().clean("""C:\Users\ANNA~1\AppData\Local\Temp\x.dll"""))
        assertEquals("/Users/<user>/Library/a.dylib", paths().clean("/Users/anna berg/Library/a.dylib"))
        val clean = paths().clean("${home.path}son/secret")
        assertFalse("anna" in clean, clean)
    }

    @Test
    fun `a name with no real extension gives no part of the name, and several videos get numbers`() {
        assertEquals("<video>", paths(File(videos, "Anna vs. Bea Miller")).clean("Anna vs. Bea Miller"))
        assertEquals("<video 1>.mp4 <video 2>.mov", paths(File(videos, "a1.mp4"), File(videos, "b2.mov")).clean("a1.mp4 b2.mov"))
        assertEquals("data1.mp4", paths(File(videos, "a1.mp4")).clean("data1.mp4"), "only the full name")
    }

    @Test
    fun `a text with no personal part and a video in the root of a disk stay readable`() {
        val root = generateSequence(dir.absoluteFile) { it.parentFile }.last()
        val clean = PersonalPaths(listOf(File(root, "match.mp4")), home = home).clean("cpp-runtime 14.29 ${File(root, "Windows").path} ${File(root, "match.mp4").path}")
        assertEquals("cpp-runtime 14.29 ${File(root, "Windows").path} ${root.path}<video>.mp4", clean)
    }

    @Test
    fun `the error has the text of the run and the text on the screen`() {
        assertEquals("bad-video <video>.MOV\n\nOn the screen: Cannot read <video>.MOV.",
            DetectionReport.error("bad-video ${video.name}", "Cannot read ${video.name}.", paths()))
        assertEquals("exit code 3", DetectionReport.error("exit code 3", "exit code 3", paths()))
        assertEquals(FeedbackRules.MAX_MESSAGE, DetectionReport.error("x".repeat(20_000), "x", paths())!!.length)
    }

    @Test
    fun `the log has the end of run log and the stack trace, and it fits into a report`() {
        assertNull(DetectionReport.log(null, paths()))
        assertNull(DetectionReport.log(File(work, "run.log"), paths()), "no file")
        work.mkdirs()
        File(work, "run.log").writeText((1..5_000).joinToString("") { "@progress image $it\n" } + "@error bad-video ${video.name}\n")
        File(work, "error.log").writeText("org.litvin.autodetect.DetectProblem: bad-video ${video.name}\n\tat a.b(C.kt:1)\nCaused by: java.io.IOException: ${video.path}\n")
        val log = DetectionReport.log(File(work, "run.log"), paths())!!
        assertTrue(log.startsWith("run.log:\n@progress image "), log.take(60))
        assertTrue("@error bad-video <video>.MOV\n\nerror.log:\norg.litvin" in log)
        assertTrue(log.length < DetectionReport.RUN_LOG_BYTES + 1_000)
        listOf("anna", "bea", "club").forEach { assertFalse(it in log.lowercase(), it) }
        File(work, "error.log").writeText("y".repeat(1_000_000))
        val report = FeedbackReport(UUID.randomUUID(), FeedbackTopic.PROBLEM, "m", null, FeedbackSystemInfo("2.1.0", "Mac OS X", "15", "25"), "e",
            DetectionReport.log(File(work, "run.log"), paths()))
        assertTrue(report.toJson().length < 200_000, "the Worker takes 3 MB")
    }
}
