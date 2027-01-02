package com.brainage04.idaccompanion

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.core.content.IntentCompat
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import com.brainage04.idaccompanion.platform.MAX_PHOTO_BYTES
import com.brainage04.idaccompanion.platform.PENDING_PHOTO_RETENTION_MS
import com.brainage04.idaccompanion.platform.PhotoException
import com.brainage04.idaccompanion.platform.nowMs
import com.brainage04.idaccompanion.platform.PhotoPicker
import java.io.File
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.withContext

private const val CAPTURES_FOLDER = "captures"
internal const val CAPTURE_KEY = "photoCapture"
private const val CHOOSE_PHOTO = 0
private const val TAKE_PHOTO = 1

class AndroidPhotoPicker(private val activity: ComponentActivity) : PhotoPicker {
    private val results = Channel<suspend () -> ByteArray>(Channel.BUFFERED)
    override val photos: Flow<suspend () -> ByteArray> = results.receiveAsFlow()
    private var pendingCapture = restoredCapture(activity.savedStateRegistry.consumeRestoredStateForKey(CAPTURE_KEY))
    private var chooser: AlertDialog? = null

    init {
        cleanupCaptures(activity.cacheDir, pendingCapture)
        activity.savedStateRegistry.registerSavedStateProvider(CAPTURE_KEY) {
            captureState(pendingCapture)
        }
    }

    private val pickPhoto = activity.registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) results.trySend(uriReader(uri))
    }

    private val takePhoto = activity.registerForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val file = pendingCapture
        pendingCapture = null
        captureOutcome(saved, file)?.let { results.trySend(it) }
    }

    override fun choose() {
        if (activity.isFinishing || activity.isDestroyed || chooser?.isShowing == true) return
        chooser = AlertDialog.Builder(activity)
            .setTitle("Scan photo")
            .setItems(arrayOf("Choose photo", "Take photo")) { _, choice ->
                when (choice) {
                    CHOOSE_PHOTO -> openPicker()
                    TAKE_PHOTO -> openCamera()
                }
            }
            .setNegativeButton("Cancel", null)
            .setOnDismissListener { if (chooser === it) chooser = null }
            .show()
    }

    fun acceptIntent(intent: Intent) {
        val uri = when (intent.action) {
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            Intent.ACTION_VIEW -> intent.data
            else -> return
        }
        if (uri == null || uri.scheme != "content") {
            results.trySend { throw PhotoException("Share a photo from your gallery.") }
        } else {
            results.trySend(uriReader(uri))
        }
    }

    fun close() {
        chooser?.dismiss()
        chooser = null
        activity.savedStateRegistry.unregisterSavedStateProvider(CAPTURE_KEY)
        pendingCapture = closeCapture(pendingCapture, activity.isFinishing)
        results.close()
    }

    private fun openPicker() {
        try {
            pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (e: Exception) {
            results.trySend { throw PhotoException("No photo picker is available on this device.", e) }
        }
    }

    private fun openCamera() {
        try {
            val directory = File(activity.cacheDir, CAPTURES_FOLDER)
            if (!directory.isDirectory && !directory.mkdirs()) {
                throw PhotoException("The camera could not be opened.")
            }
            val file = File.createTempFile("scan-", ".jpg", directory)
            pendingCapture?.delete()
            pendingCapture = file
            val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", file)
            takePhoto.launch(uri)
        } catch (e: Exception) {
            pendingCapture?.delete()
            pendingCapture = null
            val failure = e as? PhotoException ?: PhotoException("The camera could not be opened.", e)
            results.trySend { throw failure }
        }
    }

    private fun uriReader(uri: Uri): suspend () -> ByteArray = {
        readPhotoBytes {
            activity.contentResolver.openInputStream(uri)
                ?: throw PhotoException("That photo could not be opened.")
        }
    }

}

internal fun captureState(file: File?): Bundle = Bundle().apply { putString(CAPTURE_KEY, file?.path) }

internal fun restoredCapture(state: Bundle?): File? = state?.getString(CAPTURE_KEY)?.let(::File)

internal fun fileReader(file: File): suspend () -> ByteArray = {
    try {
        readPhotoBytes { file.inputStream() }
    } finally {
        file.delete()
    }
}

internal fun captureOutcome(saved: Boolean, file: File?): (suspend () -> ByteArray)? {
    if (!saved) {
        file?.delete()
        return null
    }
    if (file == null) return { throw PhotoException("The camera did not return a photo.") }
    return fileReader(file)
}

internal fun cleanupCaptures(cacheDir: File, keep: File? = null, now: Long = nowMs()): Int {
    val directory = File(cacheDir, CAPTURES_FOLDER)
    val cutoff = now - PENDING_PHOTO_RETENTION_MS
    var removed = 0
    for (file in directory.listFiles().orEmpty()) {
        if (!file.isFile || file == keep) continue
        if (file.lastModified() in 1..cutoff && file.delete()) removed++
    }
    return removed
}

internal fun closeCapture(file: File?, finishing: Boolean): File? {
    if (finishing) file?.delete()
    return null
}

internal fun readLimitedPhoto(input: InputStream, maxBytes: Int = MAX_PHOTO_BYTES): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    input.use { stream ->
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) return output.toByteArray()
            if (output.size() + count > maxBytes) throw PhotoException("Choose a photo under 32 MB.")
            output.write(buffer, 0, count)
        }
    }
}

internal suspend fun readPhotoBytes(maxBytes: Int = MAX_PHOTO_BYTES, read: () -> InputStream): ByteArray = try {
    val bytes = withContext(Dispatchers.IO) { readLimitedPhoto(read(), maxBytes) }
    if (bytes.isEmpty()) throw PhotoException("That photo is empty.")
    bytes
} catch (e: CancellationException) {
    throw e
} catch (e: PhotoException) {
    throw e
} catch (e: Exception) {
    throw PhotoException("That photo could not be opened.", e)
}
