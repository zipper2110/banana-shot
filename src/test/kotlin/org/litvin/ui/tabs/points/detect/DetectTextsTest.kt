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
}
