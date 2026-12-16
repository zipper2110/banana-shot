package org.litvin.ui.tabs.points.detect

import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import javax.swing.JFrame
import javax.swing.WindowConstants

/**
 * For the tests and the snapshot tools: the wizard panel ([RoughWizard.build]) in a window of its own, with the caption
 * of the step as the window title. The close of the window disposes the wizard. The app shows the panel in the Detect
 * tab ([DetectTab]).
 */
internal fun RoughWizard.window(): JFrame {
    val frame = JFrame(caption)
    frame.defaultCloseOperation = WindowConstants.DISPOSE_ON_CLOSE
    onCaption = { frame.title = it }
    frame.contentPane = build()
    frame.title = caption
    frame.addWindowListener(object : WindowAdapter() {
        override fun windowClosed(event: WindowEvent?) = dispose()
    })
    frame.pack()
    return frame
}
