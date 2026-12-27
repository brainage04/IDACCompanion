package com.brainage04.idaccompanion.platform

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val DESKTOP_PHOTO_EXTENSIONS = setOf("jpg", "jpeg", "png")

fun isDesktopPhotoFile(file: File): Boolean = file.extension.lowercase(Locale.ROOT) in DESKTOP_PHOTO_EXTENSIONS

suspend fun readDesktopPhotoFile(file: File): ByteArray = readDesktopPhotoFile(file, MAX_PHOTO_BYTES)

internal suspend fun readDesktopPhotoFile(file: File, limit: Int): ByteArray {
    if (!isDesktopPhotoFile(file)) throw PhotoException("Choose a JPEG or PNG photo.")
    if (file.length() > limit) throw PhotoException("Choose a photo smaller than 32 MB.")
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
                    if (total > limit) throw PhotoException("Choose a photo smaller than 32 MB.")
                    out.write(buffer, 0, count)
                }
                out.toByteArray()
            }
        }
    } catch (e: IOException) {
        throw PhotoException("That photo could not be opened.", e)
    }
}
