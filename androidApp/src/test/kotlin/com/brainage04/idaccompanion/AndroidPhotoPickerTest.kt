package com.brainage04.idaccompanion

import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.core.content.FileProvider
import com.brainage04.idaccompanion.platform.PENDING_PHOTO_RETENTION_MS
import com.brainage04.idaccompanion.platform.PhotoException
import com.brainage04.idaccompanion.platform.nowMs
import java.io.ByteArrayInputStream
import java.io.File
import org.junit.Assert.assertArrayEquals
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
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidPhotoPickerTest {
    @Test
    fun closingPickerDismissesItsSingleChooserWindow() {
        val owner = Robolectric.buildActivity(ComponentActivity::class.java).create()
        val picker = AndroidPhotoPicker(owner.get())
        owner.start().resume().visible()
        picker.choose()
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertTrue(dialog.isShowing)
        picker.choose()
        assertEquals(dialog, ShadowAlertDialog.getLatestAlertDialog())
        picker.close()
        assertFalse(dialog.isShowing)
        owner.pause().stop().destroy()
    }

    @Test
    fun abandonedCameraCapturesOlderThanADayAreRemoved() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).create().get()
        val directory = File(activity.cacheDir, "captures").apply { mkdirs() }
        val old = File(directory, "old.jpg").apply {
            writeBytes(byteArrayOf(1))
            setLastModified(nowMs() - PENDING_PHOTO_RETENTION_MS - 1000)
        }
        val recent = File(directory, "recent.jpg").apply { writeBytes(byteArrayOf(2)) }
        val keep = File(directory, "keep.jpg").apply {
            writeBytes(byteArrayOf(3))
            setLastModified(nowMs() - PENDING_PHOTO_RETENTION_MS - 1000)
        }
        assertEquals(1, cleanupCaptures(activity.cacheDir, keep, nowMs()))
        assertFalse(old.exists())
        assertTrue(recent.exists())
        assertTrue(keep.exists())
        val constructorOld = File(directory, "constructor-old.jpg").apply {
            writeBytes(byteArrayOf(4))
            setLastModified(nowMs() - PENDING_PHOTO_RETENTION_MS - 1000)
        }
        val picker = AndroidPhotoPicker(activity)
        assertFalse(constructorOld.exists())
        assertTrue(recent.exists())
        picker.close()
    }

    @Test
    fun photoStreamsOverLimitAndEmptyAreRefused() {
        assertThrows(PhotoException::class.java) { readLimitedPhoto(ByteArrayInputStream(ByteArray(9)), 8) }
        assertEquals(8, readLimitedPhoto(ByteArrayInputStream(ByteArray(8)), 8).size)
        assertThrows(PhotoException::class.java) { runBlocking { readPhotoBytes(8) { ByteArrayInputStream(ByteArray(0)) } } }
    }

    @Test
    fun `content URIs from send and view intents reach the scan reader`() = runBlocking {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).create().get()
        val folder = File(activity.cacheDir, "captures").apply { mkdirs() }
        val file = File(folder, "result.png").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", file)
        val picker = AndroidPhotoPicker(activity)
        picker.acceptIntent(Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri))
        val sendRead = withTimeout(2_000) { picker.photos.first() }
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), sendRead())
        picker.acceptIntent(Intent(Intent.ACTION_VIEW).setData(uri))
        val viewRead = withTimeout(2_000) { picker.photos.first() }
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), viewRead())
        val missing = Uri.parse("content://${activity.packageName}.fileprovider/not-there")
        picker.acceptIntent(Intent(Intent.ACTION_VIEW, missing))
        val missingRead = withTimeout(2_000) { picker.photos.first() }
        val error = try {
            missingRead()
            null
        } catch (e: PhotoException) {
            e
        }
        assertTrue(error?.message.orEmpty().contains("could not be opened"))
        picker.close()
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
