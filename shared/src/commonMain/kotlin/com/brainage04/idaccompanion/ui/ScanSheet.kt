package com.brainage04.idaccompanion.ui

import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.brainage04.idaccompanion.app.AppController
import com.brainage04.idaccompanion.app.GarageSection
import com.brainage04.idaccompanion.app.Tab
import com.brainage04.idaccompanion.domain.LapTime
import com.brainage04.idaccompanion.platform.BlobStore
import com.brainage04.idaccompanion.platform.PhotoException
import com.brainage04.idaccompanion.platform.PENDING_PHOTO_RETENTION_MS
import com.brainage04.idaccompanion.platform.PhotoPicker
import com.brainage04.idaccompanion.platform.TextRecognizer
import com.brainage04.idaccompanion.platform.nowMs
import com.brainage04.idaccompanion.scan.carId
import com.brainage04.idaccompanion.scan.courseId
import com.brainage04.idaccompanion.scan.parseResult
import androidx.compose.runtime.remember
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal sealed interface ScanState
private data object Closed : ScanState
private class Restoring(val scanId: String) : ScanState
private class Reading(val scanId: String, val bytes: ByteArray) : ScanState
private class Failed(val message: String) : ScanState

@Serializable
internal data class ScannedTime(
    val courseId: Int?,
    val carId: Int?,
    val time: String,
    val driver: String,
    val grade: String,
    val splits: String,
) : ScanState

private const val PENDING_SCAN_PREFIX = "pending-"
private const val READING_PREFIX = "reading:"
private const val FAILED_PREFIX = "failed:"
private val PENDING_SCAN_KEY = Regex("""^pending-scan-\d+--?\d+(?:\.tmp)?$""")

private fun pendingKey(scanId: String) = "$PENDING_SCAN_PREFIX$scanId"

private object ActiveScans {
    val ids = mutableSetOf<String>()
}

internal suspend fun sweepInactivePendingScans(store: BlobStore) {
    val active = ActiveScans.ids.toSet()
    val cutoff = nowMs() - PENDING_PHOTO_RETENTION_MS
    store.keys()
        .filter { PENDING_SCAN_KEY.matches(it) && it.removePrefix(PENDING_SCAN_PREFIX) !in active }
        .forEach { key ->
            try {
                val savedAt = store.read(key)?.savedAtMs ?: return@forEach
                if (savedAt <= cutoff) store.delete(key)
            } catch (_: Exception) {
            }
        }
}

private fun scanSaver() = Saver<ScanState, String>(
    save = {
        when (it) {
            is ScannedTime -> Json.encodeToString(ScannedTime.serializer(), it)
            is Reading -> READING_PREFIX + it.scanId
            is Restoring -> READING_PREFIX + it.scanId
            is Failed -> FAILED_PREFIX + it.message
            Closed -> null
        }
    },
    restore = { text ->
        when {
            text.startsWith(READING_PREFIX) -> Restoring(text.removePrefix(READING_PREFIX))
            text.startsWith(FAILED_PREFIX) -> Failed(text.removePrefix(FAILED_PREFIX))
            else -> Json.decodeFromString(ScannedTime.serializer(), text)
        }
    },
)

private suspend fun savePending(store: BlobStore, scanId: String, bytes: ByteArray) {
    try {
        store.write(pendingKey(scanId), bytes, nowMs())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw PhotoException("That photo could not be saved.", e)
    }
}

private suspend fun loadPending(store: BlobStore, scanId: String): ByteArray {
    val stored = try {
        store.read(pendingKey(scanId))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw PhotoException("That photo could not be opened.", e)
    }
    return stored?.bytes ?: throw PhotoException("That photo could not be opened.")
}

private suspend fun clearPending(store: BlobStore, scanId: String) {
    withContext(NonCancellable) {
        try {
            store.delete(pendingKey(scanId))
        } catch (_: Exception) {
        }
    }
}

@Composable
internal fun scanTag(scan: ScannedTime?, role: String) = if (scan == null) Modifier else Modifier.uiTag(role)

@Composable
internal fun ScanSheet(app: AppController, picker: PhotoPicker, recognizeText: TextRecognizer, pendingStore: BlobStore) {
    val saver = remember { scanSaver() }
    var state by rememberSaveable(pendingStore, stateSaver = saver) { mutableStateOf<ScanState>(Closed) }
    var pendingScanId by rememberSaveable { mutableStateOf<String?>(null) }
    val dismiss = { state = Closed }
    DisposableEffect(pendingScanId) {
        val owned = pendingScanId
        onDispose {
            if (owned != null) ActiveScans.ids -= owned
        }
    }
    LaunchedEffect(Unit) {
        if (state !is Restoring) sweepInactivePendingScans(pendingStore)
    }
    LaunchedEffect(picker) {
        picker.photos.collect { read ->
            app.tab = Tab.Garage
            app.garage.section = GarageSection.Times
            val bytes = try {
                read()
            } catch (e: CancellationException) {
                throw e
            } catch (e: PhotoException) {
                state = Failed(e.message.orEmpty())
                return@collect
            } catch (_: Exception) {
                state = Failed("That photo could not be opened.")
                return@collect
            }
            val previousScanId = pendingScanId
            val scanId = "scan-${nowMs()}-${Random.nextInt()}"
            try {
                savePending(pendingStore, scanId, bytes)
                ActiveScans.ids += scanId
                pendingScanId = scanId
                state = Reading(scanId, bytes)
                if (previousScanId != null && previousScanId != scanId) {
                    clearPending(pendingStore, previousScanId)
                    ActiveScans.ids -= previousScanId
                }
            } catch (e: PhotoException) {
                clearPending(pendingStore, scanId)
                previousScanId?.let {
                    clearPending(pendingStore, it)
                    ActiveScans.ids -= it
                }
                pendingScanId = null
                state = Failed(e.message.orEmpty())
            }
        }
    }
    LaunchedEffect(state) {
        when (val current = state) {
            Closed, is ScannedTime, is Failed -> pendingScanId?.let {
                clearPending(pendingStore, it)
                ActiveScans.ids -= it
                pendingScanId = null
            }
            is Restoring -> {
                val bytes = try {
                    loadPending(pendingStore, current.scanId)
                } catch (e: PhotoException) {
                    state = Failed(e.message.orEmpty())
                    return@LaunchedEffect
                }
                ActiveScans.ids += current.scanId
                pendingScanId = current.scanId
                state = Reading(current.scanId, bytes)
            }
            is Reading -> {
                val result = try {
                    withContext(Dispatchers.Default) {
                        val draft = parseResult(recognizeText(current.bytes).joinToString("\n"), app.catalog)
                        val courseId = draft.courseId(app.catalog)
                        val carId = draft.carId(app.catalog)
                        if (draft.lapTimeMs == null && courseId == null && carId == null) {
                            Failed("No time, course or car found. Try a closer photo of the result screen.")
                        } else {
                            ScannedTime(courseId, carId, draft.lapTimeMs?.let(LapTime::format).orEmpty(),
                                draft.driverName, draft.grade, draft.sectionSplitsMs.joinToString(", ", transform = LapTime::format))
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: PhotoException) {
                    Failed(e.message.orEmpty())
                } catch (_: Exception) {
                    Failed("That photo could not be opened.")
                }
                if (state === current) state = result
            }
        }
    }
    CompositionLocalProvider(LocalScreen provides "scan") {
        when (val current = state) {
            Closed -> Unit
            is Restoring, is Reading -> FormDialog("Reading photo", "", onConfirm = dismiss, onDismiss = dismiss, scanning = true) { LinearProgressIndicator() }
            is Failed -> FormDialog("Scan photo", "Try again", onConfirm = { dismiss(); picker.choose() }, onDismiss = dismiss, scanning = true) {
                Text(current.message)
            }
            is ScannedTime -> AddTimeDialog(app, dismiss, current)
        }
    }
}
