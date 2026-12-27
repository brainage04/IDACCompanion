package com.brainage04.idaccompanion

import android.graphics.Bitmap
import android.graphics.Color
import androidx.exifinterface.media.ExifInterface
import com.brainage04.idaccompanion.platform.PhotoException
import com.brainage04.idaccompanion.platform.decodeBitmap
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OcrAndroidTest {
    @Test
    fun androidDecodeRejectsEmptyPhoto() {
        try {
            decodeBitmap(ByteArray(0))
            fail("empty photo must fail")
        } catch (e: PhotoException) {
            assertTrue(e.message.orEmpty().contains("empty"))
        }
    }

    @Test
    fun androidDecodeScalesLargePhotosWithinTheOcrLimit() {
        val large = Bitmap.createBitmap(4600, 120, Bitmap.Config.ARGB_8888)
        large.eraseColor(Color.WHITE)
        val out = ByteArrayOutputStream()
        large.compress(Bitmap.CompressFormat.PNG, 100, out)
        val decoded = decodeBitmap(out.toByteArray())
        assertTrue(maxOf(decoded.width, decoded.height) <= 2048)
        assertTrue(decoded.width > 0 && decoded.height > 0)
    }

    @Test
    fun androidDecodeAppliesExifRotation() {
        val upright = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888)
        upright.eraseColor(Color.WHITE)
        val file = File.createTempFile("idac-orientation", ".jpg")
        try {
            file.outputStream().use { upright.compress(Bitmap.CompressFormat.JPEG, 100, it) }
            val exif = ExifInterface(file.path)
            exif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            exif.saveAttributes()
            val decoded = decodeBitmap(file.readBytes())
            assertEquals(200, decoded.width)
            assertEquals(400, decoded.height)
        } finally {
            file.delete()
        }
    }
}
