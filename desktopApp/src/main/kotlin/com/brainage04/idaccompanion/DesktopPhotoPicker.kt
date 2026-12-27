package com.brainage04.idaccompanion

import com.brainage04.idaccompanion.platform.PhotoException
import com.brainage04.idaccompanion.platform.PhotoPicker
import java.awt.EventQueue
import java.awt.FileDialog
import java.awt.Frame
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilenameFilter
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.withContext

private val PHOTO_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
private const val MAX_PHOTO_BYTES = 32 * 1024 * 1024

private fun isPhotoFile(file: File): Boolean = file.extension.lowercase(Locale.ROOT) in PHOTO_EXTENSIONS

internal class DesktopPhotoPicker(private val owner: Frame) : PhotoPicker {
    private val channel = Channel<suspend () -> ByteArray>(Channel.BUFFERED)

    override val photos: Flow<suspend () -> ByteArray> = channel.receiveAsFlow()

    override fun choose() {
        EventQueue.invokeLater {
            val dialog = FileDialog(owner, "Choose a photo", FileDialog.LOAD)
            try {
                dialog.filenameFilter = FilenameFilter { _, name -> isPhotoFile(File(name)) }
                dialog.isVisible = true
                val file = dialog.files.singleOrNull() ?: return@invokeLater
                channel.trySend { readPhoto(file) }
            } finally {
                dialog.dispose()
            }
        }
    }

    private suspend fun readPhoto(file: File): ByteArray {
        if (!isPhotoFile(file)) throw PhotoException("Choose a JPEG, PNG or WebP photo.")
        if (file.length() > MAX_PHOTO_BYTES) throw PhotoException("Choose a photo smaller than 32 MB.")
        return try {
            withContext(Dispatchers.IO) {
                file.inputStream().use { input ->
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_PHOTO_BYTES) throw PhotoException("Choose a photo smaller than 32 MB.")
                        out.write(buffer, 0, count)
                    }
                    out.toByteArray()
                }
            }
        } catch (e: IOException) {
            throw PhotoException("That photo could not be opened.", e)
        }
    }
}
