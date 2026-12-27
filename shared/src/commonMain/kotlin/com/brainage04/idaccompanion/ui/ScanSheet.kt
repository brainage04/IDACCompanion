package com.brainage04.idaccompanion.ui

import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import com.brainage04.idaccompanion.platform.PhotoException
import com.brainage04.idaccompanion.platform.PhotoPicker
import com.brainage04.idaccompanion.platform.TextRecognizer
import com.brainage04.idaccompanion.scan.carId
import com.brainage04.idaccompanion.scan.courseId
import com.brainage04.idaccompanion.scan.parseResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal sealed interface ScanState
private data object Closed : ScanState
private class Reading(val read: suspend () -> ByteArray) : ScanState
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

private val scanSaver = Saver<ScanState, String>(
    save = { if (it is ScannedTime) Json.encodeToString(ScannedTime.serializer(), it) else null },
    restore = { Json.decodeFromString(ScannedTime.serializer(), it) },
)

@Composable
internal fun scanTag(scan: ScannedTime?, role: String) = if (scan == null) Modifier else Modifier.uiTag(role)

@Composable
internal fun ScanSheet(app: AppController, picker: PhotoPicker, recognizeText: TextRecognizer) {
    var state by rememberSaveable(stateSaver = scanSaver) { mutableStateOf<ScanState>(Closed) }
    val dismiss = { state = Closed }
    LaunchedEffect(picker) {
        picker.photos.collect { read ->
            app.tab = Tab.Garage
            app.garage.section = GarageSection.Times
            state = Reading(read)
        }
    }
    CompositionLocalProvider(LocalScreen provides "scan") {
        when (val current = state) {
            Closed -> Unit
            is Reading -> {
                LaunchedEffect(current) {
                    val result = try {
                        withContext(Dispatchers.Default) {
                            val draft = parseResult(recognizeText(current.read()).joinToString("\n"))
                            val courseId = draft.courseId(app.catalog)
                            val carId = draft.carId(app.catalog)
                            if (draft.lapTimeMs == null && courseId == null && carId == null) {
                                Failed("No time, course or car found. Try a closer photo of the result screen.")
                            } else {
                                ScannedTime(courseId, carId, draft.lapTimeMs?.let(LapTime::format).orEmpty(),
                                    draft.driverName, draft.grade, draft.sectionSplitsMs.joinToString(", ", transform = LapTime::format))
                            }
                        }
                    } catch (e: PhotoException) {
                        Failed(e.message.orEmpty())
                    }
                    if (state === current) state = result
                }
                FormDialog("Reading photo", "", onConfirm = dismiss, onDismiss = dismiss, scanning = true) { LinearProgressIndicator() }
            }
            is Failed -> FormDialog("Scan photo", "Try again", onConfirm = { dismiss(); picker.choose() }, onDismiss = dismiss, scanning = true) {
                Text(current.message)
            }
            is ScannedTime -> AddTimeDialog(app, dismiss, current)
        }
    }
}
