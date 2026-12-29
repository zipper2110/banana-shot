package org.litvin.ui.tabs.export

import org.litvin.RenderJob
import org.litvin.media.MediaScreen
import org.litvin.points.PointV1
import org.litvin.ui.flow.fakes.FakeMediaPlayer
import java.awt.Container
import java.io.File
import javax.swing.AbstractButton
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * B-88: in the Export preview, Space plays and pauses. The focus started on the button "Previous", and a focused button
 * takes Space. Now the focus starts on the video, and a click on a button does not take the focus.
 */
class ExportPreviewFocusTest {
    @Test
    fun `the focus starts on the video and a click on a button does not take it`() {
        SwingUtilities.invokeAndWait {
            val job = RenderJob(
                projectName = "Club final",
                sourcePath = "D:/src.mp4",
                edlSnapshot = listOf(PointV1(id = "p1", startMs = 0, endMs = 1_000), PointV1(id = "p2", startMs = 2_000, endMs = 3_000)),
                presetId = "fast",
                outWidth = 1920,
                outHeight = 1080,
                outputFrameRate = "30",
                videoBitrateK = 6_000,
                expectedBytes = 1,
                encoderLabel = "H.264",
                idleTrim = true,
                includeScoreboard = false,
                outputPath = "D:/exports/final.mp4",
            )
            val window = ExportPreviewWindow(null, FakeMediaPlayer(MediaScreen.EXPORT_PREVIEW), job, File("D:/src.mp4"), 10_000L,
                job.edlSnapshot, "Preview")
            try {
                assertEquals(window.videoHost, window.focusTraversalPolicy.getInitialComponent(window))
                assertTrue(window.videoHost.isFocusable)
                val buttons = buttons(window.contentPane)
                assertTrue(buttons.any { it.name == "export-preview-previous" }, "the window has the button Previous")
                buttons.forEach { assertFalse(it.isRequestFocusEnabled, "a click on ${it.name} takes the focus") }
                listOf("export-preview-previous", "export-preview-next", "export-preview-go-to-point", "export-preview-close").forEach { name ->
                    assertTrue(buttons.first { it.name == name }.isFocusable, "Tab does not go to $name")
                }
            } finally {
                window.dispose()
            }
        }
    }

    private fun buttons(root: Container): List<AbstractButton> = root.components.flatMap { child ->
        listOfNotNull(child as? AbstractButton) + ((child as? Container)?.let(::buttons) ?: emptyList())
    }
}
