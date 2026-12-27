package com.brainage04.idaccompanion

import com.brainage04.idaccompanion.platform.PhotoException
import com.brainage04.idaccompanion.platform.recognizeText
import com.brainage04.idaccompanion.scan.parseResult
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertEquals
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
    fun rejectsUnreadableImage(): Unit = runBlocking {
        assertFailsWith<PhotoException> { recognizeText("not an image".encodeToByteArray()) }
    }
}
