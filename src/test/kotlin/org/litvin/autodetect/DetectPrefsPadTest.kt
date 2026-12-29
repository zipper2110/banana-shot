package org.litvin.autodetect

import org.litvin.ui.tabs.points.detect.WizardPages
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/** The clip times of the wizard (the user, 2026-12-22): 0.5 s before and 0 s after for a new user only. */
class DetectPrefsPadTest {
    private fun <T> withRoot(block: (File) -> T): T {
        val root = Files.createTempDirectory("detect-pad").toFile()
        try {
            return block(root)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `a user with no saved settings sees 0_5 s before and 0 s after in the wizard`() = withRoot { root ->
        val settings = DetectPrefs(root).loadSettings()
        assertEquals(500 to 0, settings.padBeforeMs to settings.padAfterMs)
        // The drop-downs of the wizard select these values
        assertEquals(500, WizardPages.padChoice("detect-pad-before", settings.padBeforeMs).selectedItem)
        assertEquals(0, WizardPages.padChoice("detect-pad-after", settings.padAfterMs).selectedItem)
    }

    @Test
    fun `a saved value stays, also a saved 0`() = withRoot { root ->
        val prefs = DetectPrefs(root)
        prefs.saveSettings(DetectSettings(padBeforeMs = 0, padAfterMs = 0))
        assertEquals(0 to 0, prefs.loadSettings().let { it.padBeforeMs to it.padAfterMs })
        prefs.saveSettings(DetectSettings(padBeforeMs = 2_000, padAfterMs = 1_500))
        assertEquals(2_000 to 1_500, prefs.loadSettings().let { it.padBeforeMs to it.padAfterMs })
    }

    @Test
    fun `an old run file with no clip times still reads 0`() = withRoot { root ->
        // The import record of an old run: its settings have no padBeforeMs and no padAfterMs
        val file = File(root, "import-old.json")
        file.writeText("""{"created":"2026-11-01T10:00:00","resultFile":"result.json","settings":{"ballPass":true},"rows":[]}""")
        val record = DetectJson.mapper.readValue(file, ImportRecord::class.java)
        assertEquals(0 to 0, record.settings.padBeforeMs to record.settings.padAfterMs)
        // The settings file of an earlier app version with no clip times is a saved file: it also reads 0
        File(root, DetectSettings.FILE_NAME).writeText("""{"ballPass":true}""")
        assertEquals(0 to 0, DetectPrefs(root).loadSettings().let { it.padBeforeMs to it.padAfterMs })
    }
}
