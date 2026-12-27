package com.brainage04.idaccompanion.platform

import com.brainage04.idaccompanion.scan.OcrLine
import com.brainage04.idaccompanion.scan.orderOcrLines
import com.drew.imaging.ImageMetadataReader
import com.drew.metadata.exif.ExifIFD0Directory
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import javax.imageio.ImageIO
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

private const val CACHE_DIR_PROPERTY = "idac.ocr.cache"
private const val MAX_PHOTO_BYTES = 32 * 1024 * 1024
private const val MAX_OCR_SIDE = 2048

private fun tessdataDirectory(): File {
    System.getProperty(CACHE_DIR_PROPERTY)?.takeIf { it.isNotBlank() }?.let { return File(it, "idac-companion/tessdata") }
    val cache = System.getenv("XDG_CACHE_HOME")?.takeIf { it.isNotBlank() }
        ?: "${System.getProperty("user.home")}/.cache"
    return File(cache, "idac-companion/tessdata")
}

private fun sha256Bytes(bytes: ByteArray): String =
    java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

private object OcrResources {
    private val bundleDigests by lazy {
        TESSDATA_FILES.associateWith { name ->
            val resource = javaClass.getResourceAsStream("$TESSDATA_RESOURCE_DIR/$name")
                ?: throw PhotoException("The scanner is missing its language files.")
            resource.use { sha256Bytes(it.readBytes()) }
        }
    }

    private val bundleId by lazy {
        sha256Bytes(TESSDATA_FILES.joinToString("") { bundleDigests.getValue(it) }.encodeToByteArray()).take(16)
    }

    private val directory: File get() = File(tessdataDirectory(), "idac-companion/tessdata/$bundleId")

    fun ensure(): File {
        val directory = directory
        Files.createDirectories(directory.toPath())
        for (name in TESSDATA_FILES) {
            val target = File(directory, name)
            if (target.isFile && target.length() > 0L && sha256Bytes(target.readBytes()) == bundleDigests.getValue(name)) continue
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
        return directory
    }
}

suspend fun recognizeText(bytes: ByteArray): List<String> = withContext(Dispatchers.IO) {
    if (bytes.isEmpty()) throw PhotoException("That photo is empty.")
    try {
        val prepared = prepareImage(bytes)
        val image = leptonica.pixReadMem(prepared, prepared.size.toLong())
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

private fun prepareImage(bytes: ByteArray): ByteArray {
    if (bytes.size > MAX_PHOTO_BYTES) throw PhotoException("That photo is too large.")
    val orientation = if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()) {
        try {
            val metadata = ImageMetadataReader.readMetadata(ByteArrayInputStream(bytes))
            metadata.getFirstDirectoryOfType(ExifIFD0Directory::class.java)?.getInteger(ExifIFD0Directory.TAG_ORIENTATION)
        } catch (_: Exception) {
            null
        }
    } else {
        null
    }
    val stream = ImageIO.createImageInputStream(ByteArrayInputStream(bytes))
        ?: throw PhotoException("That photo format is not supported.")
    val readers = ImageIO.getImageReaders(stream)
    if (!readers.hasNext()) {
        stream.close()
        throw PhotoException("That photo format is not supported.")
    }
    val reader = readers.next()
    try {
        reader.setInput(stream, true, true)
        val width = reader.getWidth(0)
        val height = reader.getHeight(0)
        val longest = maxOf(width, height)
        val rotate = orientation != null && orientation in 2..8
        if (!rotate && longest <= MAX_OCR_SIDE) return bytes
        val sample = if (longest > MAX_OCR_SIDE) (longest + MAX_OCR_SIDE - 1) / MAX_OCR_SIDE else 1
        val param = reader.defaultReadParam
        if (sample > 1) param.setSourceSubsampling(sample, sample, 0, 0)
        val decoded = reader.read(0, param)
        val displayed = if (rotate) applyOrientation(decoded, orientation!!) else decoded
        val out = ByteArrayOutputStream()
        ImageIO.write(displayed, "png", out)
        return out.toByteArray()
    } catch (e: PhotoException) {
        throw e
    } catch (e: Exception) {
        throw PhotoException("That photo could not be opened.", e)
    } finally {
        reader.dispose()
        stream.close()
    }
}

private fun applyOrientation(source: BufferedImage, orientation: Int): BufferedImage {
    val w = source.width
    val h = source.height
    val swap = orientation >= 5
    val out = BufferedImage(if (swap) h else w, if (swap) w else h, BufferedImage.TYPE_INT_ARGB)
    for (y in 0 until h) {
        for (x in 0 until w) {
            val rgb = source.getRGB(x, y)
            val (xd, yd) = when (orientation) {
                2 -> (w - 1 - x) to y
                3 -> (w - 1 - x) to (h - 1 - y)
                4 -> x to (h - 1 - y)
                5 -> y to x
                6 -> (h - 1 - y) to x
                7 -> (h - 1 - y) to (w - 1 - x)
                8 -> y to (w - 1 - x)
                else -> x to y
            }
            out.setRGB(xd, yd, rgb)
        }
    }
    return out
}

private fun readLines(image: PIX): List<String> = TessBaseAPI().use { api ->
    if (api.Init(OcrResources.ensure().absolutePath, LANGUAGE) != 0) {
        throw PhotoException("The scanner could not load Japanese and English.")
    }
    api.SetPageSegMode(tesseract.PSM_SPARSE_TEXT)
    api.SetImage(image)
    if (api.Recognize(null) != 0) {
        throw PhotoException("The scanner could not read this image.")
    }
    val iterator = api.GetIterator()
    if (iterator == null || iterator.isNull) return emptyList()
    val lines = mutableListOf<OcrLine>()
    try {
        do {
            if (iterator.IsAtBeginningOf(tesseract.RIL_TEXTLINE)) {
                val text = iterator.GetUTF8Text(tesseract.RIL_TEXTLINE)
                if (text != null) {
                    val line = try {
                        text.getString(Charsets.UTF_8).trim()
                    } finally {
                        tesseract.TessDeleteText(text)
                    }
                    if (line.isNotEmpty()) {
                        val left = IntArray(1)
                        val top = IntArray(1)
                        val right = IntArray(1)
                        val bottom = IntArray(1)
                        if (iterator.BoundingBox(tesseract.RIL_TEXTLINE, left, top, right, bottom)) {
                            lines += OcrLine(line, left[0], top[0], right[0], bottom[0])
                        } else {
                            lines += OcrLine(line, 0, 0, 0, 0)
                        }
                    }
                }
            }
        } while (iterator.Next(tesseract.RIL_WORD))
    } finally {
        tesseract.TessResultIteratorDelete(iterator)
    }
    orderOcrLines(lines).map { it.text }
}
