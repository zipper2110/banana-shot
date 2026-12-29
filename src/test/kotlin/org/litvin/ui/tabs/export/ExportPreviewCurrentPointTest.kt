package org.litvin.ui.tabs.export

import org.litvin.RenderJob
import org.litvin.i18n.tr
import org.litvin.media.MediaScreen
import org.litvin.points.PointV1
import org.litvin.ui.flow.fakes.FakeMediaPlayer
import java.awt.Component
import java.awt.Container
import java.io.File
import javax.swing.AbstractButton
import javax.swing.JLabel
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The label of the current point of the export preview, and the button "Go to point" (decisions 20 and 21 of B-75). */
class ExportPreviewCurrentPointTest {
    private val points = listOf(
        PointV1(id = "p1", startMs = 1_000, endMs = 2_000),
        PointV1(id = "p2", startMs = 3_000, endMs = 4_000),
        PointV1(id = "p3", startMs = 5_000, endMs = 6_000),
    )

    @Test
    fun `the label shows the number of the point in the Points list`() = withWindow(points.drop(1), idleTrim = true) { window ->
        assertEquals(tr("export.preview.item.point", "number" to 2), label(window).text)
        button(window, "export-preview-next").doClick()
        assertEquals(tr("export.preview.item.point", "number" to 3), label(window).text)
        assertTrue(button(window, "export-preview-go-to-point").isEnabled)
    }

    @Test
    fun `Go to point closes the window and gives the current point`() = withWindow(points, idleTrim = true) { window ->
        button(window, "export-preview-next").doClick()
        button(window, "export-preview-go-to-point").doClick()
        assertEquals("p2", window.pointToOpen)
        assertFalse(window.isDisplayable, "the window is closed")
    }

    @Test
    fun `Close gives no point`() = withWindow(points, idleTrim = true) { window ->
        button(window, "export-preview-close").doClick()
        assertEquals(null, window.pointToOpen)
    }

    @Test
    fun `a full video outside the points has an empty label and no jump`() = withWindow(points, idleTrim = false) { window ->
        assertEquals("", label(window).text)
        assertFalse(button(window, "export-preview-go-to-point").isEnabled)
    }

    private fun withWindow(kept: List<PointV1>, idleTrim: Boolean, check: (ExportPreviewWindow) -> Unit) {
        SwingUtilities.invokeAndWait {
            val job = RenderJob(
                projectName = "Club final",
                sourcePath = "D:/src.mp4",
                edlSnapshot = kept,
                presetId = "fast",
                outWidth = 1920,
                outHeight = 1080,
                outputFrameRate = "30",
                videoBitrateK = 6_000,
                expectedBytes = 1,
                encoderLabel = "H.264",
                idleTrim = idleTrim,
                includeScoreboard = false,
                outputPath = "D:/exports/final.mp4",
            )
            val window = ExportPreviewWindow(
                null, FakeMediaPlayer(MediaScreen.EXPORT_PREVIEW), job, File("D:/src.mp4"), 10_000L, points, "Preview",
            )
            try {
                check(window)
            } finally {
                window.dispose()
            }
        }
    }

    private fun label(window: ExportPreviewWindow) = find(window.contentPane, "export-preview-current") as JLabel

    private fun button(window: ExportPreviewWindow, name: String) = find(window.contentPane, name) as AbstractButton

    private fun find(root: Container, name: String): Component = findOrNull(root, name) ?: error("No component $name")

    private fun findOrNull(root: Container, name: String): Component? = root.components.firstNotNullOfOrNull { child ->
        if (child.name == name) child else (child as? Container)?.let { findOrNull(it, name) }
    }
}
