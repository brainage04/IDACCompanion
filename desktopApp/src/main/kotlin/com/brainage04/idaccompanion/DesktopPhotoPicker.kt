package com.brainage04.idaccompanion

import com.brainage04.idaccompanion.platform.PhotoPicker
import com.brainage04.idaccompanion.platform.isDesktopPhotoFile
import com.brainage04.idaccompanion.platform.readDesktopPhotoFile
import java.awt.EventQueue
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.io.FilenameFilter
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

internal class DesktopPhotoPicker(private val owner: Frame) : PhotoPicker {
    private val channel = Channel<suspend () -> ByteArray>(Channel.BUFFERED)

    override val photos: Flow<suspend () -> ByteArray> = channel.receiveAsFlow()

    override fun choose() {
        EventQueue.invokeLater {
            val dialog = FileDialog(owner, "Choose a photo", FileDialog.LOAD)
            try {
                dialog.filenameFilter = FilenameFilter { _, name -> isDesktopPhotoFile(File(name)) }
                dialog.isVisible = true
                val file = dialog.files.singleOrNull() ?: return@invokeLater
                channel.trySend { readPhoto(file) }
            } finally {
                dialog.dispose()
            }
        }
    }

    private suspend fun readPhoto(file: File): ByteArray = readDesktopPhotoFile(file)
}
