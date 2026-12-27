package com.brainage04.idaccompanion

import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import com.brainage04.idaccompanion.platform.PhotoException
import java.io.ByteArrayInputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidPhotoPickerTest {
    @Test
    fun `photo streams over the limit and empty photos are refused`() {
        assertThrows(PhotoException::class.java) { readLimitedPhoto(ByteArrayInputStream(ByteArray(9)), 8) }
        assertEquals(8, readLimitedPhoto(ByteArrayInputStream(ByteArray(8)), 8).size)
        assertThrows(PhotoException::class.java) { runBlocking { readPhotoBytes(8) { ByteArrayInputStream(ByteArray(0)) } } }
    }

    @Test
    fun `a non-content share URI is refused with a clear message`() = runBlocking {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).create().get()
        val picker = AndroidPhotoPicker(activity)
        picker.acceptIntent(Intent(Intent.ACTION_VIEW, Uri.fromFile(File("/tmp/result.jpg"))))
        val read = withTimeout(2_000) { picker.photos.first() }
        val error = try {
            read()
            null
        } catch (e: PhotoException) {
            e
        }
        assertTrue(error?.message.orEmpty().contains("Share a photo"))
        picker.close()
    }

    @Test
    fun `camera cancellation deletes the capture and a missing file reports the camera failure`() {
        val file = File.createTempFile("capture", ".jpg").apply { writeBytes(byteArrayOf(1)) }
        assertNull(captureOutcome(saved = false, file))
        assertFalse(file.exists())
        val missing = captureOutcome(saved = true, null)
        val failure = try {
            runBlocking { missing?.invoke() }
            null
        } catch (e: PhotoException) {
            e
        }
        assertTrue(failure?.message.orEmpty().contains("camera did not return a photo"))
    }

    @Test
    fun `pending capture state round-trips and finishing cleanup deletes the file`() {
        val file = File.createTempFile("capture", ".jpg").apply { writeBytes(byteArrayOf(1, 2)) }
        assertEquals(file, restoredCapture(captureState(file)))
        assertNull(restoredCapture(captureState(null)))

        val reader = captureOutcome(saved = true, file)
        assertEquals(2, runBlocking { reader?.invoke()?.size })
        assertFalse(file.exists())

        val finishing = File.createTempFile("capture", ".jpg").apply { writeBytes(byteArrayOf(1)) }
        assertNull(closeCapture(finishing, finishing = true))
        assertFalse(finishing.exists())

        val kept = File.createTempFile("capture", ".jpg").apply { writeBytes(byteArrayOf(1)) }
        assertNull(closeCapture(kept, finishing = false))
        assertTrue(kept.exists())
        kept.delete()
    }
}
