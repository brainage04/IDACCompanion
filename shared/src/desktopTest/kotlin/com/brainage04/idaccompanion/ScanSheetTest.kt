package com.brainage04.idaccompanion

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.brainage04.idaccompanion.app.AppController
import com.brainage04.idaccompanion.app.LaunchOptions
import com.brainage04.idaccompanion.app.Tab
import com.brainage04.idaccompanion.platform.PhotoException
import com.brainage04.idaccompanion.platform.PhotoPicker
import com.brainage04.idaccompanion.ui.AppEnvironment
import com.brainage04.idaccompanion.ui.IdacApp
import com.brainage04.idaccompanion.ui.ScannedTime
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.serialization.json.Json

private const val LOAD_LIMIT_MS = 30_000L
private const val WINDOW_WIDTH = 1600
private const val WINDOW_HEIGHT = 900

private class FakePhotoPicker : PhotoPicker {
    private val channel = Channel<suspend () -> ByteArray>(Channel.BUFFERED)
    override val photos: Flow<suspend () -> ByteArray> = channel.receiveAsFlow()

    fun send(lines: List<String>) {
        channel.trySend { lines.joinToString("\n").encodeToByteArray() }
    }

    override fun choose() = Unit
}

/** Drives the real scan sheet: picker channel, parser, editable confirm form and Garage save. */
@OptIn(ExperimentalTestApi::class)
class ScanSheetTest {
    private val folder: File = Files.createTempDirectory("idac-scan-test").toFile()

    @AfterTest
    fun removeFolder() {
        folder.deleteRecursively()
    }

    private fun window(
        picker: FakePhotoPicker,
        recognize: suspend (ByteArray) -> List<String>,
        use: ComposeUiTest.(AppController) -> Unit,
    ) = runDesktopComposeUiTest(WINDOW_WIDTH, WINDOW_HEIGHT) {
        lateinit var app: AppController
        setContent {
            IdacApp(
                AppEnvironment(
                    folder.path,
                    LaunchOptions(tab = Tab.Garage),
                    fetcher = RecordedFetcher(sampleFiles()),
                    photoPicker = picker,
                    recognizeText = recognize,
                ),
                onController = { app = it },
            )
        }
        waitUntil("the Garage scan action is shown", LOAD_LIMIT_MS) {
            onAllNodes(hasTestTag("idac.garage.scan-photo")).fetchSemanticsNodes().isNotEmpty()
        }
        use(app)
    }

    private val resultLines = listOf(
        "コース 秋名／下り",
        "使用車種 SPRINTER TRUENO GT-APEX (AE86)",
        "ドライバー タカシ",
        "走り屋グレード E5",
        "ゴールタイム 3'21\"558",
        "セクション",
        "1'02\"123",
        "2'05\"456",
    )

    @Test
    fun `a scanned result is shown, validated and saved`() {
        val picker = FakePhotoPicker()
        window(picker, { it.decodeToString().lines() }) { app ->
            onNodeWithTag("idac.garage.scan-photo").performClick()
            picker.send(resultLines)
            waitUntil("the confirm sheet opens", LOAD_LIMIT_MS) { onAllNodes(hasTestTag("idac.scan.time")).fetchSemanticsNodes().isNotEmpty() }

            onNodeWithTag("idac.scan.time").assertTextContains("3:21.558")
            onNodeWithTag("idac.scan.splits").assertTextContains("1:02.123, 2:05.456")
            onNodeWithTag("idac.scan.car").assertTextContains("SPRINTER TRUENO GT-APEX (AE86)", substring = true)
            onNodeWithTag("idac.scan.course").assertTextContains("Mt. Akina – Downhill", substring = true)

            onNodeWithTag("idac.scan.splits").performTextReplacement("bad")
            onNodeWithTag("idac.scan.save").performClick()
            waitUntil("the split error is shown", LOAD_LIMIT_MS) { onAllNodes(hasText("Separate times with commas", substring = true)).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("idac.scan.driver").performTextReplacement("Edited driver")
            onNodeWithTag("idac.scan.grade").performTextReplacement("B6")
            onNodeWithTag("idac.scan.splits").performTextReplacement("1:02.123, 2:05.456")
            assertTrue(app.garage.garage.bests.isEmpty(), "an invalid split does not save")

            onNodeWithTag("idac.scan.save").performClick()
            waitUntil("the time is saved", LOAD_LIMIT_MS) { app.garage.garage.bests.size == 1 && onAllNodes(hasTestTag("idac.scan.time")).fetchSemanticsNodes().isEmpty() }
            val best = app.garage.garage.bests.single()
            assertEquals(201_558, best.timeMs)
            assertEquals(listOf(62_123, 125_456), best.sectionSplitsMs)
            assertEquals("Edited driver", best.driverName)
            assertEquals("B6", best.grade)
            assertEquals("Scanned photo", best.note)
        }
    }

    @Test
    fun `a result without a course cannot be saved until a course is chosen`() {
        val picker = FakePhotoPicker()
        window(picker, { it.decodeToString().lines() }) { app ->
            onNodeWithTag("idac.garage.scan-photo").performClick()
            picker.send(listOf("ゴールタイム 3'21\"558"))
            waitUntil("the confirm sheet opens", LOAD_LIMIT_MS) { onAllNodes(hasTestTag("idac.scan.time")).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("idac.scan.course").assertTextContains("Choose course")
            onNodeWithTag("idac.scan.save").assertIsNotEnabled()
            onNodeWithTag("idac.scan.course").performClick()
            waitUntil("the course picker opens", LOAD_LIMIT_MS) { onAllNodes(hasTestTag("idac.scan.picker-search")).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("idac.scan.picker-search").performTextInput("Akina")
            waitUntil("a matching course is listed", LOAD_LIMIT_MS) { onAllNodes(hasTestTag("idac.scan.picker-item.12")).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("idac.scan.picker-item.12").performClick()
            waitUntil("the course is filled in", LOAD_LIMIT_MS) { onAllNodes(hasText("Choose course")).fetchSemanticsNodes().isEmpty() }
            onNodeWithTag("idac.scan.save").performClick()
            waitUntil("the time is saved", LOAD_LIMIT_MS) { app.garage.garage.bests.size == 1 }
            assertEquals(201_558, app.garage.garage.bests.single().timeMs)
        }
    }

    @Test
    fun `an unreadable photo reports the reason and retrying closes the sheet`() {
        val picker = FakePhotoPicker()
        window(picker, { throw PhotoException("That photo could not be opened.") }) { app ->
            onNodeWithTag("idac.garage.scan-photo").performClick()
            picker.send(listOf("anything"))
            waitUntil("the failure message is shown", LOAD_LIMIT_MS) { onAllNodes(hasText("That photo could not be opened.")).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("idac.scan.save").performClick()
            waitUntil("the sheet closes", LOAD_LIMIT_MS) { onAllNodes(hasText("That photo could not be opened.")).fetchSemanticsNodes().isEmpty() }
            assertTrue(app.garage.garage.bests.isEmpty())
        }
    }

    @Test
    fun `cancelling a scanned result saves nothing`() {
        val picker = FakePhotoPicker()
        window(picker, { it.decodeToString().lines() }) { app ->
            onNodeWithTag("idac.garage.scan-photo").performClick()
            picker.send(resultLines)
            waitUntil("the confirm sheet opens", LOAD_LIMIT_MS) { onAllNodes(hasTestTag("idac.scan.time")).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("idac.scan.close").performClick()
            waitUntil("the sheet closes", LOAD_LIMIT_MS) { onAllNodes(hasTestTag("idac.scan.time")).fetchSemanticsNodes().isEmpty() }
            assertTrue(app.garage.garage.bests.isEmpty())
        }
    }

    @Test
    fun `relevant text without a time course or car is rejected with a retry`() {
        val picker = FakePhotoPicker()
        window(picker, { it.decodeToString().lines() }) { app ->
            onNodeWithTag("idac.garage.scan-photo").performClick()
            picker.send(listOf("CREDIT(S) : 0", "FREE PLAY"))
            waitUntil("the no-result message is shown", LOAD_LIMIT_MS) { onAllNodes(hasText("No time, course or car found", substring = true)).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("idac.scan.save").performClick()
            waitUntil("the sheet closes", LOAD_LIMIT_MS) { onAllNodes(hasText("No time, course or car found", substring = true)).fetchSemanticsNodes().isEmpty() }
            assertTrue(app.garage.garage.bests.isEmpty())
        }
    }

    @Test
    fun `an edited draft survives recreating the composition`() = runDesktopComposeUiTest(WINDOW_WIDTH, WINDOW_HEIGHT) {
        val picker = FakePhotoPicker()
        lateinit var app: AppController
        val shown = mutableStateOf(true)
        setContent {
            val holder = rememberSaveableStateHolder()
            if (shown.value) {
                holder.SaveableStateProvider("app") {
                    IdacApp(
                        AppEnvironment(
                            folder.path,
                            LaunchOptions(tab = Tab.Garage),
                            fetcher = RecordedFetcher(sampleFiles()),
                            photoPicker = picker,
                            recognizeText = { it.decodeToString().lines() },
                        ),
                        onController = { app = it },
                    )
                }
            }
        }
        waitUntil("the Garage scan action is shown", LOAD_LIMIT_MS) {
            onAllNodes(hasTestTag("idac.garage.scan-photo")).fetchSemanticsNodes().isNotEmpty()
        }
        onNodeWithTag("idac.garage.scan-photo").performClick()
        picker.send(resultLines)
        waitUntil("the confirm sheet opens", LOAD_LIMIT_MS) { onAllNodes(hasTestTag("idac.scan.time")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("idac.scan.time").performTextReplacement("3:33.333")
        onNodeWithTag("idac.scan.driver").performTextReplacement("Edited driver")
        waitForIdle()

        shown.value = false
        waitForIdle()
        shown.value = true
        waitForIdle()
        waitUntil("the restored sheet shows the edited fields", LOAD_LIMIT_MS) { onAllNodes(hasTestTag("idac.scan.time")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("idac.scan.time").assertTextContains("3:33.333")
        onNodeWithTag("idac.scan.driver").assertTextContains("Edited driver")
        onNodeWithTag("idac.scan.save").performClick()
        waitUntil("the edited time is saved", LOAD_LIMIT_MS) { app.garage.garage.bests.size == 1 }
        assertEquals(213_333, app.garage.garage.bests.single().timeMs)
        assertEquals("Edited driver", app.garage.garage.bests.single().driverName)
    }
}
