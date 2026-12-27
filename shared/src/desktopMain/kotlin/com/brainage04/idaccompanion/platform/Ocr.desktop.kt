package com.brainage04.idaccompanion.platform

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.bytedeco.leptonica.PIX
import org.bytedeco.leptonica.global.leptonica
import org.bytedeco.tesseract.TessBaseAPI
import org.bytedeco.tesseract.global.tesseract

private const val LANGUAGE = "jpn+eng"
private const val TESSDATA_RESOURCE_DIR = "/tessdata"
private val TESSDATA_FILES = listOf("jpn.traineddata", "eng.traineddata")
actual val platformOcr: TextRecognizer? = ::recognizeText

private fun tessdataDirectory(): File {
    val cache = System.getenv("XDG_CACHE_HOME")?.takeIf { it.isNotBlank() }
        ?: "${System.getProperty("user.home")}/.cache"
    return File(cache, "idac-companion/tessdata")
}

private object OcrResources {
    val directory by lazy {
        val directory = tessdataDirectory()
        Files.createDirectories(directory.toPath())
        for (name in TESSDATA_FILES) {
            val target = File(directory, name)
            if (target.isFile && target.length() > 0L) continue
            val temporary = File.createTempFile(name, ".part", directory)
            try {
                val resource = javaClass.getResourceAsStream("$TESSDATA_RESOURCE_DIR/$name")
                    ?: throw PhotoException("The scanner is missing its language files.")
                resource.use { input -> temporary.outputStream().use { output -> input.copyTo(output) } }
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } finally {
                temporary.delete()
            }
        }
        directory
    }
}

suspend fun recognizeText(bytes: ByteArray): List<String> = withContext(Dispatchers.IO) {
    if (bytes.isEmpty()) throw PhotoException("That photo is empty.")
    try {
        val image = leptonica.pixReadMem(bytes, bytes.size.toLong())
        if (image == null || image.isNull) throw PhotoException("That photo could not be opened.")
        try {
            readLines(image)
        } finally {
            leptonica.pixDestroy(image)
        }
    } catch (e: LinkageError) {
        throw PhotoException("The scanner could not load its image libraries.", e)
    } catch (e: IOException) {
        throw PhotoException("The scanner could not open its language files.", e)
    } catch (e: RuntimeException) {
        throw PhotoException("The scanner could not read this image.", e)
    }
}

private fun readLines(image: PIX): List<String> = TessBaseAPI().use { api ->
    if (api.Init(OcrResources.directory.absolutePath, LANGUAGE) != 0) {
        throw PhotoException("The scanner could not load Japanese and English.")
    }
    api.SetPageSegMode(tesseract.PSM_SPARSE_TEXT)
    api.SetImage(image)
    val text = api.GetUTF8Text() ?: throw PhotoException("The scanner could not read this image.")
    try {
        text.getString(Charsets.UTF_8).lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
    } finally {
        tesseract.TessDeleteText(text)
    }
}
