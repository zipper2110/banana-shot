package org.litvin.autodetect

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A134: the app starts the guard in place of detect.py, and a guarded run that stays silent fails with a clear text. */
class DetectGuardRunTest {
    private fun python(): String? = listOf("python", "python3").firstOrNull { exe ->
        runCatching { ProcessBuilder(exe, "--version").redirectErrorStream(true).start().waitFor(10, TimeUnit.SECONDS) }.getOrDefault(false)
    }

    private fun lab(guard: String): Pair<DetectRunner, File> {
        val exe = python()
        assumeTrue(exe != null, "no python on the PATH")
        val root = Files.createTempDirectory("detect-guard").toFile()
        File(root, "detect.py").writeText("print('@error the app must start the guard')\n")
        File(root, GUARD_SCRIPT).writeText(guard)
        val runner = DetectRunner(DetectLab(exe!!, File(root, "detect.py").path, File(root, "work").path), File(root, "appdata").apply { mkdirs() })
        return runner to root
    }

    private fun runToEnd(runner: DetectRunner, root: File): DetectState {
        val ended = CountDownLatch(1)
        runner.listen { if (it is DetectState.Failed || it is DetectState.Finished) ended.countDown() }
        val project = File(root, "project").apply { mkdirs() }
        val video = File(root, "v.mp4").apply { writeText("") }
        assertTrue(runner.startWithPlan(project, "w", video, DetectSettings(ballPass = true), plan = DetectPlan(emptyList(), 0.0, null, 0.0)))
        assertTrue(ended.await(60, TimeUnit.SECONDS), "the run must end")
        return runner.state
    }

    @Test
    fun `a guarded run with no line for the time limit fails with a clear text`() {
        val (runner, root) = lab("import time\nprint('@stage media start', flush=True)\ntime.sleep(60)\n")
        runner.silenceLimitMs = 1_500
        val t = System.currentTimeMillis()
        val end = runToEnd(runner, root) as DetectState.Failed
        assertTrue(System.currentTimeMillis() - t < 30_000)
        assertEquals("The detection stopped: no message from it for 0 min.", end.message)
    }

    @Test
    fun `the app starts the guard, and the guard lines do not stop the run`() {
        val (runner, root) = lab(
            "import os, sys\nwork = sys.argv[sys.argv.index('--work') + 1]\n" +
                "print('@guard restart 1 ball exit code 3', flush=True)\nprint('@guard alive 30', flush=True)\n" +
                "open(os.path.join(work, 'result.json'), 'w').write('{}')\n" +
                "print('@result ' + os.path.join(work, 'result.json'), flush=True)\n",
        )
        assertTrue(runToEnd(runner, root) is DetectState.Finished)
        assertTrue(File(root, "work/w/run.log").readText().contains("@guard alive 30"))
    }

    @Test
    fun `the app gives the guard the level file in its app data`() {
        val (runner, root) = lab(
            "import os, sys\nwork = sys.argv[sys.argv.index('--work') + 1]\n" +
                "open(os.path.join(work, 'level.txt'), 'w').write(sys.argv[sys.argv.index('--level-file') + 1])\n" +
                "open(os.path.join(work, 'result.json'), 'w').write('{}')\n" +
                "print('@result ' + os.path.join(work, 'result.json'), flush=True)\n",
        )
        assertTrue(runToEnd(runner, root) is DetectState.Finished)
        assertEquals(File(root, "appdata/$LEVEL_FILE").absolutePath, File(root, "work/w/level.txt").readText())
    }
}
