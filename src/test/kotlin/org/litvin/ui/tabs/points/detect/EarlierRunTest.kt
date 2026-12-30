package org.litvin.ui.tabs.points.detect

import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectPlan
import org.litvin.autodetect.DetectStage
import org.litvin.autodetect.PlanStage
import org.litvin.autodetect.PlanState
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The facts of an earlier run for step 0 of the Detect tab ([EarlierRun]). The tests were in DetectWizardFlowTest; they
 * moved here when the old lab wizard window was deleted (auto-detect, 2026-12-30): the release wizard uses EarlierRun.
 */
class EarlierRunTest {
    private class Root(val root: File) {
        val project = File(root, "project").apply { mkdirs() }
        val workRoot = File(root, "work").apply { mkdirs() }
        val work get() = File(workRoot, "match-0123abcd")

        fun result(json: String, name: String = "result-20261209-010203.json"): File =
            File(project, DetectImport.FOLDER).apply { mkdirs() }.resolve(name).apply { writeText(json) }
    }

    private fun withRoot(block: (Root) -> Unit) {
        val root = Files.createTempDirectory("earlier-run").toFile()
        try {
            block(Root(root))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `the facts of an earlier run come from its log, its stage times and the result of the project`() = withRoot { root ->
        assertNull(EarlierRun.read(root.project, root.work))
        val work = root.work.apply { mkdirs() }
        File(work, "settings.json").writeText("""{"ballPass": true, "range": [12.5, 480]}""")
        File(work, "run.log").writeText("@stage media start\n@stage media done 5\n@stage court start\n@stage court done 9\n@stage court2 start\n")
        EarlierRun.read(root.project, work)!!.let { run ->
            assertFalse(run.finished)
            assertNull(run.error)
            assertEquals(DetectStage.COURT, run.openStage)                       // court2 is a part of the court step
            assertEquals(listOf(DetectStage.MEDIA), run.doneStages)
            assertEquals(12_500L..480_000L, run.rangeMs)
        }
        File(work, "run.log").appendText("@stage court2 done 2\n@result ${File(work, "result.json")}\n")
        val result = root.result("""{"videoSeconds": 600, "rallies": [{"start": 1, "end": 2}], "partial": true}""")
        File(root.project, "${DetectImport.FOLDER}/import-20261209-020000.json")
            .writeText("""{"created": "x", "resultFile": "${result.name}", "settings": {}, "rows": []}""")
        EarlierRun.read(root.project, work)!!.let { run ->
            assertTrue(run.finished)
            assertNull(run.openStage)
            assertEquals(1, run.rallies)
            assertTrue(run.partial)
            assertTrue(run.imported)
        }
        // A lab work folder with no log of the app is finished when it has its result.
        File(work, "run.log").delete()
        File(work, "result.json").writeText("{}")
        assertTrue(EarlierRun.read(root.project, work)!!.finished)
    }

    @Test
    fun `an unfinished run never has all steps done, also with stage times of an older full run (A152)`() = withRoot { root ->
        val work = root.work.apply { mkdirs() }
        File(work, "stage_times.json").writeText(
            """{"media": 5.0, "audio": 2.0, "image": 3.0, "court": 3.0, "ball": 9.0, "flights": 6.0, "pose": 9.0, "rallies": 1.0, "winners": 1.0}""",
        )
        val all = DetectStage.entries.joinToString("") { "@stage ${it.code} skip\n" }
        File(work, "run.log").writeText(all)                                                // no @result: not finished
        EarlierRun.read(root.project, work)!!.let { run ->
            assertFalse(run.finished)
            assertNull(run.openStage)
            // all steps but rally detection and winners, which run in each run (the count changed with the serve and deep steps)
            assertEquals(DetectStage.entries.filter { it != DetectStage.RALLIES && it != DetectStage.WINNERS }, run.doneStages)
            assertEquals(DetectStage.RALLIES, run.nextStage)
        }
    }

    @Test
    fun `a stopped sub-stage names the step of the progress, and the run time is of the last run only (S5, 12-10)`() = withRoot { root ->
        val work = root.work.apply { mkdirs() }
        // The times of an older full run, and the court times of this run.
        File(work, "stage_times.json").writeText(
            """{"media": 5.0, "audio": 2.0, "image": 3.0, "court": 1800.0, "court2": 240.0, "ball": 7000.0, "netmask": 20.0, "flights": 60.0}""",
        )
        File(work, "run.log").writeText(
            "@stage media skip\n@stage audio skip\n@stage image skip\n@stage court start\n@stage court done 1800\n" +
                "@stage court2 start\n@stage court2 done 240\n@stage ball start\n@stage ball done 7000\n@stage netmask start\n",
        )
        val run = EarlierRun.read(root.project, work)!!
        assertEquals(DetectStage.BALL, run.openStage)                    // netmask is in "Ball detection", as in the progress
        assertEquals(9040L, run.runSeconds)                              // court + court2 + ball of this run, no media/audio/image
        assertEquals(DetectStage.FLIGHTS, EarlierRun.stage("wasbf"))
        assertEquals(DetectStage.FLIGHTS, EarlierRun.stage("netevents"))
        assertEquals(DetectStage.BALL, EarlierRun.stage("netband"))
        // With a plan, the step of the open stage is the "step" of its plan line.
        val plan = DetectPlan(listOf(
            PlanStage("media", DetectStage.MEDIA, PlanState.VALID, PlanStage.Reason.CACHE),
            PlanStage("ball", DetectStage.BALL, PlanState.VALID, PlanStage.Reason.CACHE),
            PlanStage("netmask", DetectStage.BALL, PlanState.MISSING, PlanStage.Reason.NO_FILE),
        ))
        run.withPlan(plan).let { planned ->
            assertEquals(DetectStage.BALL, planned.openStage)
            assertEquals(9040L, planned.runSeconds)                      // the plan keeps the time of the last run
        }
    }

    @Test
    fun `the erase deletes only a work folder directly in the work root`() = withRoot { root ->
        val work = File(root.workRoot, "p-1234").apply { mkdirs() }
        File(work, "kf").mkdirs()
        File(work, "kf/00001.jpg").writeText("x")
        assertFalse(EarlierRun.clearWork(root.workRoot, root.project))          // not in the work root
        assertTrue(root.project.isDirectory)
        assertTrue(EarlierRun.clearWork(root.workRoot, work))
        assertFalse(work.exists())
    }
}
