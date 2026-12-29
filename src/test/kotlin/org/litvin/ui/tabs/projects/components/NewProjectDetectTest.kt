package org.litvin.ui.tabs.projects.components

import java.awt.Component
import java.awt.Container
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import javax.swing.AbstractButton
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import org.litvin.i18n.AppLanguage
import org.litvin.i18n.I18n
import org.litvin.i18n.Messages
import org.litvin.i18n.tr
import org.litvin.scoring.Sport
import org.litvin.ui.tabs.points.detect.WizardFit
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A150: "Create and detect points" in the New project window. */
class NewProjectDetectTest {
    private fun withVideos(block: (File, File) -> Unit) {
        val dir = Files.createTempDirectory("new-project-detect").toFile()
        try {
            val a = File(dir, "match.mp4").apply { writeText("video") }
            val b = File(dir, "match-2.mp4").apply { writeText("video") }
            block(a, b)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `the button shows only on a PC with the detection`() = withVideos { video, _ ->
        SwingUtilities.invokeAndWait {
            val offer = NewProjectDialog.build(NewProjectRequest("Final", video.path, offerDetection = true))
            val none = NewProjectDialog.build(NewProjectRequest("Final", video.path))
            try {
                val button = offer.find("new-project-create-detect") as AbstractButton
                assertTrue(button.isVisible)
                assertTrue(button.isEnabled)
                assertFalse(none.find("new-project-create-detect")!!.isVisible)
                snapshot(offer, "new-project-detect")
            } finally {
                offer.dispose()
                none.dispose()
            }
        }
    }

    @Test
    fun `only tennis has Create and detect points, and it comes back with tennis`() = withVideos { video, _ ->
        SwingUtilities.invokeAndWait {
            val dialog = NewProjectDialog.build(NewProjectRequest("Final", video.path, offerDetection = true))
            // The same window on a PC with no detection: the size to compare with
            val none = NewProjectDialog.build(NewProjectRequest("Final", video.path))
            try {
                val button = dialog.find("new-project-create-detect") as AbstractButton
                val tennis = dialog.size
                snapshot(dialog, "new-project-tennis")
                for (sport in Sport.entries.filter { it != Sport.TENNIS }) {
                    listOf(dialog, none).forEach { (it.find("new-project-sport-${sport.ordinal}") as AbstractButton).doClick() }
                    dialog.validate()
                    assertFalse(button.isVisible, "$sport")
                    assertTrue((dialog.find("new-project-create") as AbstractButton).isEnabled, "$sport")
                    assertEquals(none.size, dialog.size, "$sport")
                    val content = dialog.contentPane as Container
                    assertEquals(emptyList(), WizardFit.fitProblems(content) + WizardFit.buttonsOutOfView(content), "$sport")
                    // A click in code, as a key binding does it, starts no check of the video
                    button.doClick()
                    assertEquals(tr("projects.new.createDetect"), button.text, "$sport")
                    snapshot(dialog, "new-project-${sport.name.lowercase()}")
                    (dialog.find("new-project-sport-${Sport.TENNIS.ordinal}") as AbstractButton).doClick()
                    dialog.validate()
                    assertTrue(button.isVisible && button.isEnabled, "$sport")
                    assertEquals(tennis, dialog.size, "tennis after $sport")
                }
            } finally {
                dialog.dispose()
                none.dispose()
            }
        }
    }

    @Test
    fun `a window that opens with another sport has no Create and detect points until the user selects tennis`() = withVideos { video, _ ->
        SwingUtilities.invokeAndWait {
            val dialog = NewProjectDialog.build(NewProjectRequest("Final", video.path, sport = Sport.PADEL, offerDetection = true))
            val none = NewProjectDialog.build(NewProjectRequest("Final", video.path, sport = Sport.PADEL))
            try {
                assertFalse(dialog.find("new-project-create-detect")!!.isVisible)
                listOf(dialog, none).forEach { (it.find("new-project-sport-${Sport.TENNIS.ordinal}") as AbstractButton).doClick() }
                assertTrue(dialog.find("new-project-create-detect")!!.isVisible)
                // On a PC with no detection, tennis does not show it
                assertFalse(none.find("new-project-create-detect")!!.isVisible)
            } finally {
                dialog.dispose()
                none.dispose()
            }
        }
    }

    @Test
    fun `a match of several files can use the detection too`() = withVideos { a, b ->
        SwingUtilities.invokeAndWait {
            val dialog = NewProjectDialog.build(
                NewProjectRequest("Final", a.path, sourceVideoPaths = listOf(a.path, b.path), offerDetection = true),
            )
            try {
                assertTrue((dialog.find("new-project-create") as AbstractButton).isEnabled)
                // The release runner reads a match of several files (A197 item 29), so the button is on.
                assertTrue((dialog.find("new-project-create-detect") as AbstractButton).isEnabled)
            } finally {
                dialog.dispose()
            }
        }
    }

    @Test
    fun `an empty name keeps both create buttons off`() = withVideos { video, _ ->
        SwingUtilities.invokeAndWait {
            val dialog = NewProjectDialog.build(NewProjectRequest("", video.path, offerDetection = true))
            try {
                assertEquals(false, (dialog.find("new-project-create-detect") as AbstractButton).isEnabled)
                assertEquals(false, (dialog.find("new-project-create") as AbstractButton).isEnabled)
            } finally {
                dialog.dispose()
            }
        }
    }

    @Test
    fun `the New project window with the detect button fits in each language (A153)`() = withVideos { video, _ ->
        val languages = AppLanguage.entries.map { it.code to Messages.of(it) } + ("qps" to Messages.of(AppLanguage.ENGLISH, pseudo = true))
        val problems = mutableListOf<String>()
        try {
            for ((code, messages) in languages) {
                I18n.install(messages)
                SwingUtilities.invokeAndWait {
                    val dialog = NewProjectDialog.build(NewProjectRequest("Final", video.path, offerDetection = true))
                    try {
                        dialog.pack()
                        dialog.validate()
                        val content = dialog.contentPane as Container
                        problems += (WizardFit.fitProblems(content) + WizardFit.buttonsOutOfView(content)).map { "$code: $it" }
                        snapshot(dialog, "a153/new-project/$code")
                    } finally {
                        dialog.dispose()
                    }
                }
            }
        } finally {
            I18n.install(Messages.english())
        }
        assertTrue(problems.isEmpty(), "${problems.size} fit problems:\n" + problems.joinToString("\n"))
    }

    /** Writes a picture of the packed [dialog] when the property `detect.snapshot` names a folder. For a check by eye. */
    private fun snapshot(dialog: NewProjectDialog, name: String) {
        val folder = System.getProperty("detect.snapshot") ?: System.getenv("DETECT_SNAPSHOT") ?: return
        val root = dialog.rootPane
        val scale = root.graphicsConfiguration?.defaultTransform ?: java.awt.geom.AffineTransform()
        val image = BufferedImage(
            kotlin.math.ceil(root.width * scale.scaleX).toInt().coerceAtLeast(1),
            kotlin.math.ceil(root.height * scale.scaleY).toInt().coerceAtLeast(1),
            BufferedImage.TYPE_INT_RGB,
        )
        val g = image.createGraphics()
        g.transform(java.awt.geom.AffineTransform.getScaleInstance(scale.scaleX, scale.scaleY))
        root.printAll(g)
        g.dispose()
        ImageIO.write(image, "png", File(folder, "$name.png").apply { parentFile.mkdirs() })
    }

    private fun Container.find(name: String): Component? {
        for (child in components) {
            if (child.name == name) return child
            if (child is Container) child.find(name)?.let { return it }
        }
        return null
    }
}
