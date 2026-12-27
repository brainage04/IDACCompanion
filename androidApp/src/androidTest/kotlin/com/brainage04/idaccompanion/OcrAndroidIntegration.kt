package com.brainage04.idaccompanion

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.brainage04.idaccompanion.platform.recognizeText
import com.brainage04.idaccompanion.scan.parseResult
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OcrAndroidIntegrationTest {
    @Test
    fun realMlKitRecognizesRenderedResultScreen() = runBlocking {
        val bitmap = Bitmap.createBitmap(1400, 800, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val paint = Paint().apply {
            color = Color.BLACK
            textSize = 80f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("GOAL TIME", 80f, 160f, paint)
        canvas.drawText("3'21\"558", 80f, 320f, paint)
        canvas.drawText("GRADE E5", 80f, 460f, paint)
        val png = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val lines = recognizeText(png)
        val text = lines.joinToString("\n")
        val draft = parseResult(text)
        assertTrue(text, draft.lapTimeMs == 201_558)
        assertTrue(text, draft.grade == "E5")
    }
}
