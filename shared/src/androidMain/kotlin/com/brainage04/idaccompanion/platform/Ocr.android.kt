package com.brainage04.idaccompanion.platform

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer as MlKitTextRecognizer
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.brainage04.idaccompanion.scan.OcrLine
import com.brainage04.idaccompanion.scan.reconcileOcrLines
import java.io.ByteArrayInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

private const val MAX_OCR_SIDE = 2048

actual val platformOcr: TextRecognizer? = ::recognizeText

suspend fun recognizeText(bytes: ByteArray): List<String> {
    val bitmap = try {
        withContext(Dispatchers.Default) { decodeBitmap(bytes) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: PhotoException) {
        throw e
    } catch (e: Exception) {
        throw PhotoException("That photo could not be opened.", e)
    }
    return try {
        val image = InputImage.fromBitmap(bitmap, 0)
        val primary = readLines(image, TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS))
        val secondary = readLines(image, TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build()))
        reconcileOcrLines(primary, secondary)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw PhotoException("Text could not be read from that photo. Try a clearer photo.", e)
    }
}

private suspend fun readLines(image: InputImage, client: MlKitTextRecognizer): List<OcrLine> = try {
    client.process(image).await().textBlocks.flatMap { block ->
        block.lines.map { line ->
            val box = line.boundingBox
            OcrLine(line.text, box?.left ?: 0, box?.top ?: 0, box?.right ?: 0, box?.bottom ?: 0)
        }
    }
} finally {
    client.close()
}

private fun decodeBitmap(bytes: ByteArray): Bitmap {
    if (bytes.isEmpty()) throw PhotoException("That photo is empty.")
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
        throw PhotoException("That photo could not be opened.")
    }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_OCR_SIDE) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        ?: throw PhotoException("That photo could not be opened.")
    val exif = ExifInterface(ByteArrayInputStream(bytes))
    if (exif.rotationDegrees == 0 && !exif.isFlipped) return decoded
    val matrix = Matrix().apply {
        if (exif.isFlipped) postScale(-1f, 1f)
        postRotate(exif.rotationDegrees.toFloat())
    }
    return Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        .also { if (it !== decoded) decoded.recycle() }
}
