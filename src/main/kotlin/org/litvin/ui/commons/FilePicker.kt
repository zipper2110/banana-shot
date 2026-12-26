package org.litvin.ui.commons

import com.formdev.flatlaf.util.SystemFileChooser
import org.litvin.projects.NewProjectRules
import java.awt.Component
import java.io.File
import org.litvin.i18n.tr

interface FilePicker {
    fun chooseSourceVideo(
        parent: Component?,
        title: String,
        initialDirectory: File? = null,
        suggestedFile: File? = null,
    ): File?

    /**
     * Asks for one or more video files of one match (B-49). The default asks for one file.
     * Returns null when the user cancels.
     */
    fun chooseSourceVideos(
        parent: Component?,
        title: String,
        initialDirectory: File? = null,
        suggestedFile: File? = null,
    ): List<File>? = chooseSourceVideo(parent, title, initialDirectory, suggestedFile)?.let(::listOf)

    /**
     * Asks where to save an export. The extension of [suggestedFile] is the file type of the export.
     * When the user selects a file that exists, the picker asks to replace it, so the caller does not ask again.
     */
    fun chooseExportDestination(
        parent: Component?,
        title: String,
        initialDirectory: File? = null,
        suggestedFile: File? = null,
    ): File?

    /** Asks for the folder of an export of separate videos (B-91). Returns null when the user cancels. */
    fun chooseExportFolder(
        parent: Component?,
        title: String,
        initialDirectory: File? = null,
    ): File? = null
}

/**
 * The file dialog of the operating system: the Explorer dialog on Windows, the Finder panel on macOS, and the GTK dialog on Linux.
 * If the native dialog is not available, FlatLaf shows its Swing file chooser.
 */
class SystemFilePicker : FilePicker {
    override fun chooseSourceVideo(
        parent: Component?,
        title: String,
        initialDirectory: File?,
        suggestedFile: File?,
    ): File? {
        val chooser = chooser(title, initialDirectory, suggestedFile).apply {
            fileSelectionMode = SystemFileChooser.FILES_ONLY
            isAcceptAllFileFilterUsed = false
            fileFilter = SystemFileChooser.FileNameExtensionFilter(tr("filePicker.videoFiles"), *NewProjectRules.VIDEO_EXTENSIONS.toTypedArray())
        }
        return if (chooser.showOpenDialog(parent) == SystemFileChooser.APPROVE_OPTION) chooser.selectedFile else null
    }

    override fun chooseSourceVideos(
        parent: Component?,
        title: String,
        initialDirectory: File?,
        suggestedFile: File?,
    ): List<File>? {
        val chooser = chooser(title, initialDirectory, suggestedFile).apply {
            fileSelectionMode = SystemFileChooser.FILES_ONLY
            isMultiSelectionEnabled = true
            isAcceptAllFileFilterUsed = false
            fileFilter = SystemFileChooser.FileNameExtensionFilter(tr("filePicker.videoFiles"), *NewProjectRules.VIDEO_EXTENSIONS.toTypedArray())
        }
        if (chooser.showOpenDialog(parent) != SystemFileChooser.APPROVE_OPTION) return null
        return chooser.selectedFiles?.toList()?.takeIf { it.isNotEmpty() } ?: chooser.selectedFile?.let(::listOf)
    }

    override fun chooseExportDestination(
        parent: Component?,
        title: String,
        initialDirectory: File?,
        suggestedFile: File?,
    ): File? {
        val chooser = chooser(title, initialDirectory, suggestedFile)
        val extension = suggestedFile?.extension?.lowercase()?.takeIf { it.isNotBlank() }
        if (extension != null) {
            // The dialog adds the extension when the user types a name without it, and then asks to replace an existing file.
            chooser.fileFilter = SystemFileChooser.FileNameExtensionFilter(tr("filePicker.typedVideo", "type" to extension.uppercase()), extension)
            chooser.putPlatformProperty(SystemFileChooser.WINDOWS_DEFAULT_EXTENSION, extension)
        }
        return if (chooser.showSaveDialog(parent) == SystemFileChooser.APPROVE_OPTION) chooser.selectedFile else null
    }

    override fun chooseExportFolder(parent: Component?, title: String, initialDirectory: File?): File? {
        val chooser = chooser(title, initialDirectory, null).apply {
            fileSelectionMode = SystemFileChooser.DIRECTORIES_ONLY
        }
        return if (chooser.showOpenDialog(parent) == SystemFileChooser.APPROVE_OPTION) chooser.selectedFile else null
    }

    private fun chooser(title: String, initialDirectory: File?, suggestedFile: File?): SystemFileChooser =
        SystemFileChooser(initialDirectory?.takeIf { it.isDirectory }).apply {
            dialogTitle = title
            if (suggestedFile != null) selectedFile = suggestedFile
        }
}
