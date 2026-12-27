package com.brainage04.idaccompanion

import com.brainage04.idaccompanion.platform.PhotoException
import com.brainage04.idaccompanion.platform.readDesktopPhotoFile
import com.brainage04.idaccompanion.platform.recognizeText
import com.brainage04.idaccompanion.scan.parseResult
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class OcrTest {
    private fun renderResultScreen(): ByteArray {
        val image = BufferedImage(1400, 800, BufferedImage.TYPE_INT_RGB)
        val graphics: Graphics2D = image.createGraphics()
        try {
            graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            graphics.color = Color.WHITE
            graphics.fillRect(0, 0, image.width, image.height)
            graphics.color = Color.BLACK
            graphics.font = Font(Font.SANS_SERIF, Font.BOLD, 64)
            graphics.drawString("GOAL TIME", 80, 160)
            graphics.drawString("3'21\"558", 80, 320)
            graphics.font = Font(Font.SANS_SERIF, Font.BOLD, 44)
            graphics.drawString("GRADE E5", 80, 460)
        } finally {
            graphics.dispose()
        }
        val bytes = ByteArrayOutputStream()
        ImageIO.write(image, "png", bytes)
        return bytes.toByteArray()
    }

    @Test
    fun readsLapTimeFromGeneratedResultScreen() = runBlocking {
        val lines = recognizeText(renderResultScreen())
        val text = lines.joinToString("\n")
        val draft = parseResult(text)
        assertEquals(201_558, draft.lapTimeMs, text)
        assertEquals("E5", draft.grade, text)
    }

    @Test
    fun corruptCachedModelIsReplacedOnNextScan() = runBlocking {
        val cacheRoot = Files.createTempDirectory("idac-cache-test").toFile()
        val previous = System.getProperty("idac.ocr.cache")
        System.setProperty("idac.ocr.cache", cacheRoot.absolutePath)
        try {
            val first = parseResult(recognizeText(renderResultScreen()).joinToString("\n"))
            assertEquals(201_558, first.lapTimeMs)
            val model = cacheRoot.walkTopDown().first { it.name == "jpn.traineddata" }
            assertEquals(File(cacheRoot, "idac-companion/tessdata"), model.parentFile.parentFile)
            assertTrue(!File(cacheRoot, "idac-companion/tessdata/idac-companion").exists())
            val goodSize = model.length()
            model.writeBytes(byteArrayOf(1, 2, 3, 4))
            val second = parseResult(recognizeText(renderResultScreen()).joinToString("\n"))
            assertEquals(201_558, second.lapTimeMs)
            assertTrue(model.length() == goodSize)
        } finally {
            if (previous == null) System.clearProperty("idac.ocr.cache") else System.setProperty("idac.ocr.cache", previous)
            cacheRoot.deleteRecursively()
        }
    }

    @Test
    fun downscalesLargeRotatedJpegBeforeRecognition() = runBlocking {
        val upright = ImageIO.read(ByteArrayInputStream(renderResultScreen()))
        val large = BufferedImage(2800, 1600, BufferedImage.TYPE_INT_RGB)
        val scale = large.createGraphics()
        try {
            scale.drawImage(upright, 0, 0, large.width, large.height, null)
        } finally {
            scale.dispose()
        }
        val stored = BufferedImage(large.height, large.width, BufferedImage.TYPE_INT_RGB)
        val graphics = stored.createGraphics()
        try {
            graphics.color = Color.WHITE
            graphics.fillRect(0, 0, stored.width, stored.height)
            graphics.translate(0.0, large.width.toDouble())
            graphics.rotate(-Math.PI / 2)
            graphics.drawImage(large, 0, 0, null)
        } finally {
            graphics.dispose()
        }
        val jpeg = ByteArrayOutputStream().also { ImageIO.write(stored, "jpg", it) }.toByteArray()
        val text = recognizeText(addExifOrientation(jpeg, 6)).joinToString("\n")
        val draft = parseResult(text)
        assertEquals(201_558, draft.lapTimeMs, text)
        assertEquals("E5", draft.grade, text)
    }

    @Test
    fun desktopPhotoReaderEnforcesExtensionAndSizeLimits(): Unit = runBlocking {
        val folder = Files.createTempDirectory("idac-photo-test").toFile()
        try {
            val atLimit = File(folder, "at-limit.png").apply { writeBytes(ByteArray(8) { it.toByte() }) }
            assertEquals(8, readDesktopPhotoFile(atLimit, 8).size)
            val overLimit = File(folder, "over-limit.png").apply { writeBytes(ByteArray(9)) }
            assertFailsWith<PhotoException> { readDesktopPhotoFile(overLimit, 8) }
            val unsupported = File(folder, "photo.webp").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            assertFailsWith<PhotoException> { readDesktopPhotoFile(unsupported, 8) }
        } finally {
            folder.deleteRecursively()
        }
        Unit
    }

    @Test
    fun rejectsUnsupportedFormatsAndCorruptImages() {
        val webp = byteArrayOf('R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte(), 0, 0, 0, 0, 'W'.code.toByte(), 'E'.code.toByte(), 'B'.code.toByte(), 'P'.code.toByte())
        assertFailsWith<PhotoException> { runBlocking { recognizeText(webp) } }
        val truncated = renderResultScreen().copyOf(120)
        assertFailsWith<PhotoException> { runBlocking { recognizeText(truncated) } }
    }

    @Test
    fun rejectsPhotosOverTheByteLimit() {
        val bytes = ByteArray(32 * 1024 * 1024 + 1)
        assertFailsWith<PhotoException> { runBlocking { recognizeText(bytes) } }
    }

    @Test
    fun readsRotatedJpegUsingExifOrientation() = runBlocking {
        val upright = ImageIO.read(ByteArrayInputStream(renderResultScreen()))
        val stored = BufferedImage(upright.height, upright.width, BufferedImage.TYPE_INT_RGB)
        val graphics = stored.createGraphics()
        try {
            graphics.color = Color.WHITE
            graphics.fillRect(0, 0, stored.width, stored.height)
            graphics.translate(0.0, upright.width.toDouble())
            graphics.rotate(-Math.PI / 2)
            graphics.drawImage(upright, 0, 0, null)
        } finally {
            graphics.dispose()
        }
        val jpeg = ByteArrayOutputStream().also { ImageIO.write(stored, "jpg", it) }.toByteArray()
        val lines = recognizeText(addExifOrientation(jpeg, 6))
        val text = lines.joinToString("\n")
        val draft = parseResult(text)
        assertEquals(201_558, draft.lapTimeMs, text)
        assertEquals("E5", draft.grade, text)
    }

    @Test
    fun rejectsUnreadableImage(): Unit = runBlocking {
        assertFailsWith<PhotoException> { recognizeText("not an image".encodeToByteArray()) }
    }

    private fun addExifOrientation(jpeg: ByteArray, orientation: Int): ByteArray {
        val app1 = byteArrayOf(
            0xFF.toByte(), 0xE1.toByte(), 0x00, 0x22,
            'E'.code.toByte(), 'x'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(), 0, 0,
            'I'.code.toByte(), 'I'.code.toByte(), 0x2A, 0x00,
            0x08, 0x00, 0x00, 0x00,
            0x01, 0x00,
            0x12, 0x01, 0x03, 0x00, 0x01, 0x00, 0x00, 0x00,
            orientation.toByte(), 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00,
        )
        return jpeg.copyOfRange(0, 2) + app1 + jpeg.copyOfRange(2, jpeg.size)
    }
}
