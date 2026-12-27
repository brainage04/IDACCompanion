package com.brainage04.idaccompanion

import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import com.brainage04.idaccompanion.platform.PhotoException
import java.io.ByteArrayInputStream
import java.io.File
import org.junit.Assert.assertEquals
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
}
