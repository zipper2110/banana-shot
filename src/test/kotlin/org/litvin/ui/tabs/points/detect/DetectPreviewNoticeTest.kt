package org.litvin.ui.tabs.points.detect

import org.junit.jupiter.api.Test
import org.litvin.i18n.tr
import org.litvin.ui.commons.UserDialogService
import java.awt.Component
import java.util.prefs.AbstractPreferences
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A195: the popup at the first use of the detection in the release view. */
class DetectPreviewNoticeTest {
    private class Dialogs(private val answer: Boolean) : UserDialogService {
        val shown = mutableListOf<Pair<String, String>>()
        override fun showInfo(parent: Component?, message: String, title: String) = Unit
        override fun showError(parent: Component?, message: String, title: String) = Unit
        override fun confirm(parent: Component?, message: String, title: String): Boolean = answer.also { shown += title to message }
        override fun confirm(
            parent: Component?,
            message: String,
            title: String,
            confirmLabel: String,
            cancelLabel: String,
            destructive: Boolean,
            confirmKeys: Boolean,
        ): Boolean = answer.also { shown += title to confirmLabel }
    }

    @Test
    fun `the popup shows once, and Close opens the wizard and no feedback`() {
        val dialogs = Dialogs(answer = false)
        val sent = mutableListOf<String>()
        val notice = PreferencesDetectPreviewNotice(MemoryPreferences(), dialogs) { sent += it }
        assertFalse(notice.showOnce(null))
        assertFalse(notice.showOnce(null))
        assertEquals(listOf("“Detect points” is a preview" to "Send feedback"), dialogs.shown)
        assertEquals(emptyList(), sent)
    }

    @Test
    fun `send feedback opens the form with the start of the message, and not the wizard`() {
        val sent = mutableListOf<String>()
        val notice = PreferencesDetectPreviewNotice(MemoryPreferences(), Dialogs(answer = true)) { sent += it }
        assertTrue(notice.showOnce(null))
        assertEquals(listOf(tr("detect.preview.report") + " "), sent)
        assertFalse(notice.showOnce(null))
    }

    @Test
    fun `the popup says that the detection gives no winners`() {
        assertTrue(tr("detect.preview.text").contains("does not find the winners"))
    }

    private class MemoryPreferences : AbstractPreferences(null, "") {
        private val values = mutableMapOf<String, String>()
        override fun putSpi(key: String, value: String) { values[key] = value }
        override fun getSpi(key: String): String? = values[key]
        override fun removeSpi(key: String) { values.remove(key) }
        override fun removeNodeSpi() = Unit
        override fun keysSpi(): Array<String> = values.keys.toTypedArray()
        override fun childrenNamesSpi(): Array<String> = emptyArray()
        override fun childSpi(name: String) = MemoryPreferences()
        override fun syncSpi() = Unit
        override fun flushSpi() = Unit
    }

    /**
     * With -Ddetect.snapshot=<folder>: a PNG of the popup in English and in Russian. The message box of the app
     * (MessageDialog.build, the same box as dialogs.confirm) is built and painted, but never shown on the screen.
     */
    @Test
    fun `snapshot of the popup`() {
        val folder = System.getProperty("detect.snapshot") ?: System.getenv("DETECT_SNAPSHOT") ?: return
        if (java.awt.GraphicsEnvironment.isHeadless()) return
        try {
            for ((language, name) in listOf(org.litvin.i18n.AppLanguage.ENGLISH to "a195-preview-popup", org.litvin.i18n.AppLanguage.RUSSIAN to "a195-preview-popup-ru")) {
                org.litvin.i18n.I18n.install(org.litvin.i18n.Messages.of(language))
                javax.swing.SwingUtilities.invokeAndWait {
                    val dialog = org.litvin.ui.commons.MessageDialog.build(
                        null,
                        org.litvin.ui.commons.MessageKind.QUESTION,
                        tr("detect.preview.title"),
                        tr("detect.preview.text"),
                        listOf(
                            org.litvin.ui.commons.MessageButton(tr("common.close")),
                            org.litvin.ui.commons.MessageButton(tr("detect.preview.feedback"), org.litvin.ui.commons.UiButton.Kind.LIME),
                        ),
                        defaultIndex = 1,
                    ) {}
                    try {
                        val root = dialog.rootPane
                        val scale = root.graphicsConfiguration?.defaultTransform ?: java.awt.geom.AffineTransform()
                        val image = java.awt.image.BufferedImage(
                            kotlin.math.ceil(root.width * scale.scaleX).toInt().coerceAtLeast(1),
                            kotlin.math.ceil(root.height * scale.scaleY).toInt().coerceAtLeast(1),
                            java.awt.image.BufferedImage.TYPE_INT_RGB,
                        )
                        val g = image.createGraphics()
                        g.transform(java.awt.geom.AffineTransform.getScaleInstance(scale.scaleX, scale.scaleY))
                        root.printAll(g)
                        g.dispose()
                        java.io.File(folder).mkdirs()
                        javax.imageio.ImageIO.write(image, "png", java.io.File(folder, "$name.png"))
                    } finally {
                        dialog.dispose()
                    }
                }
            }
        } finally {
            org.litvin.i18n.I18n.install(org.litvin.i18n.Messages.english())
        }
    }
}
