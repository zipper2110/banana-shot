package org.litvin.ui.tabs.points.detect

import org.litvin.autodetect.DetectResult
import org.litvin.autodetect.DetectStage
import org.litvin.i18n.AppLanguage
import org.litvin.i18n.DisplayFormats
import org.litvin.i18n.I18n
import org.litvin.i18n.Messages
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The texts of a result: all warnings, and the partial result (chain-inventory G13). */
class DetectTextsTest {
    private val locale = DisplayFormats.formatLocale.also { DisplayFormats.formatLocale = Locale.US }

    @AfterTest
    fun tearDown() {
        I18n.install(Messages.english())
        DisplayFormats.formatLocale = locale
    }

    /** The progress text of a run: the tooltip of the Detect button in the sidebar (before: the Points tab bar). */
    @Test
    fun `the run text has the percent`() {
        I18n.install(Messages.english())
        assertEquals("Detecting points · 0 %", DetectTexts.runButton(0.0))
        assertEquals("Detecting points · 37 %", DetectTexts.runButton(0.379))
        assertEquals("Detecting points · 100 %", DetectTexts.runButton(1.2))
        assertEquals("Detect points", DetectTexts.DETECT)
    }

    @Test
    fun `the few-courts warning of the runner gets the catalog text with the counts`() {
        val warning = "${org.litvin.autodetect.rough.OnnxRoughRunner.FEW_COURTS_WARNING} 5 of 49"
        I18n.install(Messages.english())
        assertEquals(
            "The court was found on only 5 of 49 points of this doubles match. Most points have no server and no serve side.",
            DetectTexts.warning(warning),
        )
        I18n.install(Messages.of(AppLanguage.RUSSIAN))
        assertTrue(DetectTexts.warning(warning).startsWith("Корт найден только в 5 из 49 розыгрышей"))
        // a start with no counts stays the text of the runner
        assertEquals(org.litvin.autodetect.rough.OnnxRoughRunner.FEW_COURTS_WARNING, DetectTexts.warning(org.litvin.autodetect.rough.OnnxRoughRunner.FEW_COURTS_WARNING))
    }

    @Test
    fun `the dialog shows all warnings, not only the first one`() {
        val warnings = listOf("No refined court model.", "The shot chain failed on 2 rallies.")
        assertEquals("• No refined court model.\n• The shot chain failed on 2 rallies.", DetectTexts.warnings(warnings))
        assertEquals("One.", DetectTexts.warnings(listOf("One.")))
        assertNull(DetectTexts.warnings(emptyList()))
    }

    @Test
    fun `a partial result says so`() {
        assertEquals("Result ready (partial, see the warnings) · rallies: 0", DetectTexts.result(DetectResult(partial = true)))
        assertEquals("Result ready · rallies: 0", DetectTexts.result(DetectResult()))
    }

    @Test
    fun `the disk code of a run gets a text with the step name`() {
        assertEquals(
            "Not enough free disk space: 0.5\u00a0GB is free, and the step \"Ball detection\" needs about 3.1\u00a0GB. " +
                "Make free space on the disk of the detection files, then try again. The done steps are kept.",
            DetectTexts.error("disk 0.5 3.1 ball"),
        )
        assertTrue(DetectTexts.error("disk 0.5 3.1 netmask").contains("\"Ball detection\""), "a sub-stage has the name of its step")
        assertTrue(DetectTexts.error("disk 1.0 7.2 -").contains("the detection needs about 7.2\u00a0GB"))
        assertTrue(DetectTexts.error("disk - - media").startsWith("The disk is full, so the step \"Reading the video\" stopped."))
        assertEquals("ValueError: disk", DetectTexts.error("ValueError: disk"))
        assertEquals("disk 1 2", DetectTexts.error("disk 1 2"))
    }

    @Test
    fun `an earlier run with a disk stop shows the disk text`() {
        val root = java.nio.file.Files.createTempDirectory("earlier-disk").toFile()
        try {
            val work = java.io.File(root, "work").apply { mkdirs() }
            java.io.File(work, "run.log").writeText("@stage media start\n@error disk 0.5 3.1 media\n")
            val run = EarlierRun.read(java.io.File(root, "project").apply { mkdirs() }, work)
            assertTrue(run?.error.orEmpty().startsWith("Not enough free disk space: 0.5\u00a0GB is free, and the step \"Reading the video\""), "${run?.error}")
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `the disk text and the step names are in the language of the app`() {
        assertEquals("Reading the video", DetectTexts.stage(DetectStage.MEDIA))
        assertEquals("Starting", DetectTexts.stage(null))
        I18n.install(Messages.of(AppLanguage.GERMAN))
        assertEquals("Video wird gelesen", DetectTexts.stage(DetectStage.MEDIA))
        assertTrue(DetectTexts.error("disk 0.5 3.1 ball").let { it.startsWith("Nicht genug freier Speicherplatz: ") && it.contains("„Ballerkennung“") })
    }

    @Test
    fun `the import text counts the clips that an import filled`() {
        // A159: a Medium import after a Basic import fills the clips of the Basic import.
        val plan = org.litvin.autodetect.ImportPlan(
            emptyList(), emptyMap(), emptyMap(),
            listOf(
                org.litvin.autodetect.ImportRow(0, pointId = "a", updated = true),
                org.litvin.autodetect.ImportRow(1, pointId = "b", updated = true),
                org.litvin.autodetect.ImportRow(2, pointId = "c"),
                org.litvin.autodetect.ImportRow(3, skipped = org.litvin.autodetect.SkipReason.OVERLAP),
            ),
        )
        assertEquals(
            "Added 1 point. Filled 2 clips of the earlier detection with their winners and servers. Skipped 1: a clip is already there.",
            DetectTexts.imported(plan),
        )
        I18n.install(Messages.of(AppLanguage.RUSSIAN))
        assertTrue(DetectTexts.imported(plan).contains("2 клипа прошлого поиска получили победителей и подающих."), DetectTexts.imported(plan))
    }

    @Test
    fun `in the release view a Rough clip with no winner is not weak and its mark has no winner text (A195)`() {
        val rally = org.litvin.points.AutoMarkV1(org.litvin.points.AutoKind.RALLY, null, false)
        val short = org.litvin.points.AutoMarkV1(org.litvin.points.AutoKind.SHORT, null, false)
        assertTrue(rally.isWeak())
        kotlin.test.assertFalse(rally.isWeak(rough = true))
        assertTrue(short.isWeak(rough = true))
        assertEquals("Automatic point · no winner detected", DetectTexts.rowNote(rally))
        assertEquals("Automatic point", DetectTexts.rowNote(rally, rough = true))
    }

    @Test
    fun `a result that does not import has a catalog text (A197)`() {
        val newer = org.litvin.autodetect.ImportProblem.NewerVersion(3, 2)
        val other = org.litvin.autodetect.ImportProblem.OtherVideo("match.mp4")
        assertEquals("The result file has version 3. This app reads version 2 or lower: update the app.", DetectTexts.importProblem(newer))
        assertEquals("The result is for another video (match.mp4). Start a new detection for this video.", DetectTexts.importProblem(other))
        I18n.install(Messages.of(AppLanguage.RUSSIAN))
        assertEquals("Результат относится к другому видео (match.mp4). Запустите новый поиск для этого видео.", DetectTexts.importProblem(other))
    }
}
