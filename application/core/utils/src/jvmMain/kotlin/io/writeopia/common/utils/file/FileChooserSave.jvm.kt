package io.writeopia.common.utils.file

import androidx.compose.ui.awt.ComposeWindow
import java.awt.FileDialog
import java.io.File
import javax.swing.JFileChooser

/**
 * Asks for a folder with the system's picker and answers its path ending with the separator,
 * or null when cancelled. On macOS the native panel picks folders only when asked by the
 * `apple.awt.fileDialogForDirectories` property; elsewhere AWT's dialog can't pick folders, so
 * Swing's chooser does it.
 */
actual fun directoryChooserSave(title: String): String? {
    val isMac = System.getProperty("os.name").orEmpty().lowercase().contains("mac")

    val folder = if (isMac) {
        val previous = System.getProperty(MAC_DIRECTORIES_PROPERTY)
        System.setProperty(MAC_DIRECTORIES_PROPERTY, "true")
        try {
            val dialog = FileDialog(ComposeWindow(), title, FileDialog.LOAD).apply {
                isMultipleMode = false
                isVisible = true
            }
            val directory = dialog.directory
            val file = dialog.file
            if (directory != null && file != null) File(directory, file) else null
        } finally {
            if (previous == null) {
                System.clearProperty(MAC_DIRECTORIES_PROPERTY)
            } else {
                System.setProperty(MAC_DIRECTORIES_PROPERTY, previous)
            }
        }
    } else {
        val chooser = JFileChooser().apply {
            dialogTitle = title
            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            isAcceptAllFileFilterUsed = false
        }
        if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
    }

    // Swing's chooser approves a typed name that is no folder: only an existing folder is an answer.
    return folder?.takeIf { it.isDirectory }?.absolutePath?.let { path ->
        if (path.endsWith(File.separator)) path else path + File.separator
    }
}

actual fun fileChooserSave(title: String): String? {
    val dialog = FileDialog(ComposeWindow(), title, FileDialog.SAVE).apply {
        isMultipleMode = false
        isVisible = true
    }

    return (dialog.directory + dialog.file).takeIf { it.isNotEmpty() }
}

private const val MAC_DIRECTORIES_PROPERTY = "apple.awt.fileDialogForDirectories"
