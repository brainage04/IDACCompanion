package com.brainage04.idaccompanion

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.brainage04.idaccompanion.app.AppController
import com.brainage04.idaccompanion.app.LaunchOptions
import com.brainage04.idaccompanion.app.Tab
import com.brainage04.idaccompanion.catalog.EntryKind
import com.brainage04.idaccompanion.platform.BlobStore
import com.brainage04.idaccompanion.platform.PhotoException
import com.brainage04.idaccompanion.platform.PhotoPicker
import com.brainage04.idaccompanion.platform.StoredBlob
import com.brainage04.idaccompanion.platform.fileBlobStore
import com.brainage04.idaccompanion.ui.AppEnvironment
import com.brainage04.idaccompanion.ui.IdacApp
import com.brainage04.idaccompanion.ui.ScannedTime
import com.brainage04.idaccompanion.ui.sweepInactivePendingScans
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.serialization.json.Json

private const val LOAD_LIMIT_MS = 55_000L
private const val WINDOW_WIDTH = 1600
private const val WINDOW_HEIGHT = 900

private class FakePhotoPicker : PhotoPicker {
    private val channel = Channel<suspend () -> ByteArray>(Channel.BUFFERED)
    override val photos: Flow<suspend () -> ByteArray> = channel.receiveAsFlow()
    private val queue = ArrayDeque<suspend () -> ByteArray>()
    var chooseCalls = 0
        private set

    fun enqueue(lines: List<String>) {
        queue.addLast { lines.joinToString("\n").encodeToByteArray() }
    }

    override fun choose() {
        chooseCalls++
        queue.removeFirstOrNull()?.let { channel.trySend(it) }
    }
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
        scanStore: BlobStore? = null,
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
                    scanStore = scanStore,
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
    fun scannedResultIsShownValidatedAndSaved() {
        val picker = FakePhotoPicker()
        window(picker, { it.decodeToString().lines() }) { app ->
            picker.enqueue(resultLines)
            onNodeWithTag("idac.garage.scan-photo").performClick()
            waitUntil("the confirm sheet opens", LOAD_LIMIT_MS) { onAllNodes(hasTestTag("idac.scan.time")).fetchSemanticsNodes().isNotEmpty() }
            assertEquals(1, picker.chooseCalls)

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
    fun scannedUphillCoursePreselectsMatchingClass() {
        val picker = FakePhotoPicker()
        val lines = listOf(
            "コース 秋名／上り",
            "使用車種 SPRINTER TRUENO GT-APEX (AE86)",
            "走り屋グレード E5",
            "ゴールタイム 3'21\"558",
        )
        window(picker, { it.decodeToString().lines() }) { app ->
            assertTrue(app.catalog.entries.first { it.kind == EntryKind.Course && it.id == 14 }.classCodes.contains("HC"))
            picker.enqueue(lines)
            onNodeWithTag("idac.garage.scan-photo").performClick()
            waitUntil("the confirm sheet opens", LOAD_LIMIT_MS) {
                onAllNodes(hasTestTag("idac.scan.time")).fetchSemanticsNodes().isNotEmpty()
            }
            waitUntil("the uphill class is selected", LOAD_LIMIT_MS) {
                onAllNodes(hasText("HC") and isSelected()).fetchSemanticsNodes().isNotEmpty()
            }
            waitUntil("the Garage is loaded", LOAD_LIMIT_MS) { app.garage.loaded }
            onNodeWithTag("idac.scan.save").performClick()
            waitUntil("the time is saved", LOAD_LIMIT_MS) { app.garage.garage.bests.size == 1 }
            assertEquals(2 shl 16, app.garage.garage.bests.single().styleId)
        }
    }

    @Test
    fun `a result without a course cannot be saved until a course is chosen`() {
        val picker = FakePhotoPicker()
        window(picker, { it.decodeToString().lines() }) { app ->
            picker.enqueue(listOf("ゴールタイム 3'21\"558"))
            onNodeWithTag("idac.garage.scan-photo").performClick()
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
            picker.enqueue(listOf("anything"))
            onNodeWithTag("idac.garage.scan-photo").performClick()
            waitUntil("the failure message is shown", LOAD_LIMIT_MS) { onAllNodes(hasText("That photo could not be opened.")).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("idac.scan.save").performClick()
            waitUntil("the sheet closes", LOAD_LIMIT_MS) { onAllNodes(hasText("That photo could not be opened.")).fetchSemanticsNodes().isEmpty() }
            assertEquals(2, picker.chooseCalls)
            assertTrue(app.garage.garage.bests.isEmpty())
        }
    }

    @Test
    fun `retrying a failed selection opens the next confirmation`() {
        val picker = FakePhotoPicker()
        window(picker, { bytes ->
            if (bytes.decodeToString() == "BAD") throw PhotoException("That photo could not be opened.")
            bytes.decodeToString().lines()
        }) { app ->
            picker.enqueue(listOf("BAD"))
            onNodeWithTag("idac.garage.scan-photo").performClick()
            waitUntil("the failure message is shown", LOAD_LIMIT_MS) { onAllNodes(hasText("That photo could not be opened.")).fetchSemanticsNodes().isNotEmpty() }
            picker.enqueue(resultLines)
            onNodeWithTag("idac.scan.save").performClick()
            waitUntil("the retried photo opens the confirm sheet", LOAD_LIMIT_MS) {
                onAllNodes(hasTestTag("idac.scan.time")).fetchSemanticsNodes().isNotEmpty()
            }
            onNodeWithTag("idac.scan.time").assertTextContains("3:21.558")
            assertEquals(2, picker.chooseCalls)
            assertTrue(app.garage.garage.bests.isEmpty())
        }
    }

    @Test
    fun `cancelling a scanned result saves nothing`() {
        val picker = FakePhotoPicker()
        window(picker, { it.decodeToString().lines() }) { app ->
            picker.enqueue(resultLines)
            onNodeWithTag("idac.garage.scan-photo").performClick()
            waitUntil("the confirm sheet opens", LOAD_LIMIT_MS) { onAllNodes(hasTestTag("idac.scan.time")).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("idac.scan.close").performClick()
            waitUntil("the sheet closes", LOAD_LIMIT_MS) { onAllNodes(hasTestTag("idac.scan.time")).fetchSemanticsNodes().isEmpty() }
            assertTrue(app.garage.garage.bests.isEmpty())
        }
    }

    @Test
    fun `reselecting the same car resets the manual time class`() {
        val picker = FakePhotoPicker()
        window(picker, { it.decodeToString().lines() }) { app ->
            val car = app.catalog.entries.first { it.kind == EntryKind.Car && it.classCodes.size > 1 }
            onNodeWithTag("idac.garage.section-action.add-time").performClick()
            onNodeWithText("Any car").performClick()
            onNodeWithTag("idac.garage.picker-item.${car.id}").performClick()
            val second = car.classCodes[1]
            onNodeWithText(second).performClick()
            waitUntil("the second class is selected", LOAD_LIMIT_MS) {
                onAllNodes(hasText(second) and isSelected()).fetchSemanticsNodes().isNotEmpty()
            }
            onNodeWithText(car.title).performClick()
            onNodeWithTag("idac.garage.picker-item.${car.id}").performClick()
            waitUntil("the first class is selected again", LOAD_LIMIT_MS) {
                onAllNodes(hasText(car.classCodes.first()) and isSelected()).fetchSemanticsNodes().isNotEmpty()
            }
        }
    }

    @Test
    fun `relevant text without a time course or car is rejected with a retry`() {
        val picker = FakePhotoPicker()
        window(picker, { it.decodeToString().lines() }) { app ->
            picker.enqueue(listOf("CREDIT(S) : 0", "FREE PLAY"))
            onNodeWithTag("idac.garage.scan-photo").performClick()
            waitUntil("the no-result message is shown", LOAD_LIMIT_MS) { onAllNodes(hasText("No time, course or car found", substring = true)).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("idac.scan.save").performClick()
            waitUntil("the sheet closes", LOAD_LIMIT_MS) { onAllNodes(hasText("No time, course or car found", substring = true)).fetchSemanticsNodes().isEmpty() }
            assertTrue(app.garage.garage.bests.isEmpty())
        }
    }

    @Test
    fun pendingPhotoIsDeletedAfterCancelFailureAndSave() {
        val picker = FakePhotoPicker()
        val store = MemoryBlobStore()
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        window(picker, { bytes ->
            calls++
            if (calls == 1) gate.await()
            bytes.decodeToString().lines()
        }, store) { app ->
            picker.enqueue(resultLines)
            onNodeWithTag("idac.garage.scan-photo").performClick()
            waitUntil("scan pauses while reading", LOAD_LIMIT_MS) { calls == 1 }
            waitUntil("pending is stored during reading", LOAD_LIMIT_MS) { store.files.isNotEmpty() }
            onNodeWithTag("idac.scan.close").performClick()
            waitUntil("pending is removed after cancel", LOAD_LIMIT_MS) { store.files.isEmpty() }
            gate.complete(Unit)

            picker.enqueue(listOf("unrelated text"))
            onNodeWithTag("idac.garage.scan-photo").performClick()
            waitUntil("the rejected scan is shown", LOAD_LIMIT_MS) {
                onAllNodes(hasText("No time, course or car found", substring = true)).fetchSemanticsNodes().isNotEmpty()
            }
            waitUntil("pending is removed after rejection", LOAD_LIMIT_MS) { store.files.isEmpty() }
            onNodeWithTag("idac.scan.save").performClick()
            waitUntil("the rejected sheet closes", LOAD_LIMIT_MS) {
                onAllNodes(hasText("No time, course or car found", substring = true)).fetchSemanticsNodes().isEmpty()
            }

            picker.enqueue(resultLines)
            onNodeWithTag("idac.garage.scan-photo").performClick()
            waitUntil("the confirm sheet opens again", LOAD_LIMIT_MS) { onAllNodes(hasTestTag("idac.scan.time")).fetchSemanticsNodes().isNotEmpty() }
            waitUntil("pending is removed after reading", LOAD_LIMIT_MS) { store.files.isEmpty() }
            onNodeWithTag("idac.scan.save").performClick()
            waitUntil("the time is saved", LOAD_LIMIT_MS) { app.garage.garage.bests.size == 1 }
            waitUntil("pending stays removed after save", LOAD_LIMIT_MS) { store.files.isEmpty() }
        }
    }

    @Test
    fun pendingSaveFailureShowsARetryableError() {
        val picker = FakePhotoPicker()
        val store = object : BlobStore {
            override suspend fun read(key: String): StoredBlob? = null
            override suspend fun write(key: String, bytes: ByteArray, savedAtMs: Long) {
                throw IOException("disk full")
            }
            override suspend fun delete(key: String) = Unit
            override suspend fun keys(): List<String> = emptyList()
        }
        window(picker, { it.decodeToString().lines() }, store) { app ->
            picker.enqueue(resultLines)
            onNodeWithTag("idac.garage.scan-photo").performClick()
            waitUntil("the save failure is shown", LOAD_LIMIT_MS) {
                onAllNodes(hasText("could not be saved", substring = true)).fetchSemanticsNodes().isNotEmpty()
            }
            onNodeWithTag("idac.scan.save").performClick()
            waitUntil("the failure closes", LOAD_LIMIT_MS) {
                onAllNodes(hasText("could not be saved", substring = true)).fetchSemanticsNodes().isEmpty()
            }
            assertTrue(app.garage.garage.bests.isEmpty())
        }
    }

    @Test
    fun sweepInactivePendingScansRemovesOnlyScannerOrphans() = runBlocking {
        val store = MemoryBlobStore()
        store.files["pending-scan-123-45"] = StoredBlob(byteArrayOf(1, 2), 0L)
        store.files["pending-scan-123--45"] = StoredBlob(byteArrayOf(1, 2), 0L)
        store.files["pending-scan-777-42"] = StoredBlob(byteArrayOf(1, 2), com.brainage04.idaccompanion.platform.nowMs())
        store.files["pending-scan-123-45.tmp"] = StoredBlob(byteArrayOf(1, 2), 0L)
        store.files["pending-scan-777-43.tmp"] = StoredBlob(byteArrayOf(1, 2), com.brainage04.idaccompanion.platform.nowMs())
        store.files["pending-receipts.jpg"] = StoredBlob(byteArrayOf(3, 4), 0L)
        store.files["pending-scan-1-1/keep.txt"] = StoredBlob(byteArrayOf(5, 6), 0L)
        store.files["notes.txt"] = StoredBlob(byteArrayOf(7, 8), 0L)
        sweepInactivePendingScans(store)
        assertEquals(
            setOf("pending-scan-777-42", "pending-scan-777-43.tmp", "pending-receipts.jpg", "pending-scan-1-1/keep.txt", "notes.txt"),
            store.files.keys,
        )
    }

    @Test
    fun disposingAScanReleasesItsActiveRegistration() = runDesktopComposeUiTest(WINDOW_WIDTH, WINDOW_HEIGHT) {
        val picker = FakePhotoPicker()
        val store = MemoryBlobStore()
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        lateinit var app: AppController
        val shown = mutableStateOf(true)
        setContent {
            if (shown.value) {
                IdacApp(
                    AppEnvironment(
                        folder.path,
                        LaunchOptions(tab = Tab.Garage),
                        fetcher = RecordedFetcher(sampleFiles()),
                        photoPicker = picker,
                        recognizeText = { bytes ->
                            calls++
                            gate.await()
                            bytes.decodeToString().lines()
                        },
                        scanStore = store,
                    ),
                    onController = { app = it },
                )
            }
        }
        waitUntil("the Garage scan action is shown", LOAD_LIMIT_MS) {
            onAllNodes(hasTestTag("idac.garage.scan-photo")).fetchSemanticsNodes().isNotEmpty()
        }
        picker.enqueue(resultLines)
        onNodeWithTag("idac.garage.scan-photo").performClick()
        waitUntil("the scan starts", LOAD_LIMIT_MS) { calls == 1 }
        waitUntil("the pending photo is stored", LOAD_LIMIT_MS) { store.files.size == 1 }
        val key = store.files.keys.single()
        shown.value = false
        waitForIdle()
        store.files[key] = StoredBlob(store.files.getValue(key).bytes, 0L)
        runBlocking { sweepInactivePendingScans(store) }
        assertTrue(store.files.isEmpty())
        assertTrue(app.garage.garage.bests.isEmpty())
    }

    @Test
    fun replacingAnActiveScanLeavesNoPendingPhoto() {
        val picker = FakePhotoPicker()
        val store = MemoryBlobStore()
        val firstGate = CompletableDeferred<Unit>()
        val secondGate = CompletableDeferred<Unit>()
        var calls = 0
        window(picker, { bytes ->
            calls++
            if (calls == 1) firstGate.await() else secondGate.await()
            bytes.decodeToString().lines()
        }, store) { app ->
            picker.enqueue(resultLines)
            picker.enqueue(resultLines)
            onNodeWithTag("idac.garage.scan-photo").performClick()
            waitUntil("first scan pauses", LOAD_LIMIT_MS) { calls == 1 }
            waitUntil("first pending photo is stored", LOAD_LIMIT_MS) { store.files.size == 1 }
            val firstKey = store.files.keys.single()
            picker.choose()
            waitUntil("second scan starts", LOAD_LIMIT_MS) { calls == 2 }
            waitUntil("first pending photo is removed", LOAD_LIMIT_MS) { firstKey !in store.files.keys }
            waitUntil("only the second pending photo remains", LOAD_LIMIT_MS) { store.files.size == 1 }
            secondGate.complete(Unit)
            waitUntil("the second confirm sheet opens", LOAD_LIMIT_MS) {
                onAllNodes(hasTestTag("idac.scan.time")).fetchSemanticsNodes().isNotEmpty()
            }
            waitUntil("pending is removed after completion", LOAD_LIMIT_MS) { store.files.isEmpty() }
            assertTrue(app.garage.garage.bests.isEmpty())
        }
    }

    @Test
    fun failedPendingPublicationLeavesNoTemporaryFile() = runBlocking {
        val storeDir = Files.createTempDirectory("idac-blob-fail").toFile()
        try {
            assertTrue(File(storeDir, "pending-photo").mkdirs())
            File(storeDir, "pending-photo/keep").writeText("block")
            val store = fileBlobStore(storeDir.path)
            assertTrue(runCatching { store.write("pending-photo", byteArrayOf(1, 2, 3), 0L) }.isFailure)
            assertEquals(listOf("pending-photo"), storeDir.list()!!.toList())
        } finally {
            storeDir.deleteRecursively()
        }
    }

    @Test
    fun restoredPendingReadFailureShowsAnError() = runDesktopComposeUiTest(WINDOW_WIDTH, WINDOW_HEIGHT) {
        val picker = FakePhotoPicker()
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        var failRead = false
        val store = object : BlobStore {
            private var saved: StoredBlob? = null
            override suspend fun read(key: String): StoredBlob? {
                if (failRead) throw IOException("disk failed")
                return saved
            }
            override suspend fun write(key: String, bytes: ByteArray, savedAtMs: Long) {
                saved = StoredBlob(bytes, savedAtMs)
            }
            override suspend fun delete(key: String) {
                saved = null
            }
            override suspend fun keys(): List<String> = if (saved == null) emptyList() else listOf("pending")
        }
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
                            recognizeText = { bytes ->
                                calls++
                                gate.await()
                                bytes.decodeToString().lines()
                            },
                            scanStore = store,
                        ),
                        onController = { app = it },
                    )
                }
            }
        }
        waitUntil("the Garage scan action is shown", LOAD_LIMIT_MS) {
            onAllNodes(hasTestTag("idac.garage.scan-photo")).fetchSemanticsNodes().isNotEmpty()
        }
        picker.enqueue(resultLines)
        onNodeWithTag("idac.garage.scan-photo").performClick()
        waitUntil("scan started", LOAD_LIMIT_MS) { calls == 1 }
        waitUntil("reading dialog is visible", LOAD_LIMIT_MS) {
            onAllNodes(hasText("READING PHOTO")).fetchSemanticsNodes().isNotEmpty()
        }
        failRead = true
        shown.value = false
        waitForIdle()
        shown.value = true
        waitForIdle()
        waitUntil("the restored read failure is shown", LOAD_LIMIT_MS) {
            onAllNodes(hasText("could not be opened", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(app.garage.garage.bests.isEmpty())
    }

    @Test
    fun `an in-progress scan resumes after recreating the composition`() = runDesktopComposeUiTest(WINDOW_WIDTH, WINDOW_HEIGHT) {
        val picker = FakePhotoPicker()
        val secondPicker = FakePhotoPicker()
        val store = MemoryBlobStore()
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        lateinit var app: AppController
        val shown = mutableStateOf(true)
        val secondShown = mutableStateOf(false)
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
                            recognizeText = { bytes ->
                                calls++
                                gate.await()
                                bytes.decodeToString().lines()
                            },
                            scanStore = store,
                        ),
                        onController = { app = it },
                    )
                }
            }
            if (secondShown.value) {
                holder.SaveableStateProvider("second") {
                    IdacApp(
                        AppEnvironment(
                            folder.path,
                            LaunchOptions(tab = Tab.Garage),
                            fetcher = RecordedFetcher(sampleFiles()),
                            photoPicker = secondPicker,
                            recognizeText = { it.decodeToString().lines() },
                            scanStore = store,
                        ),
                    )
                }
            }
        }
        waitUntil("the Garage scan action is shown", LOAD_LIMIT_MS) {
            onAllNodes(hasTestTag("idac.garage.scan-photo")).fetchSemanticsNodes().isNotEmpty()
        }
        picker.enqueue(resultLines)
        onNodeWithTag("idac.garage.scan-photo").performClick()
        waitUntil("the scan starts", LOAD_LIMIT_MS) { calls == 1 }
        waitUntil("the pending photo is stored", LOAD_LIMIT_MS) { store.files.isNotEmpty() }
        val pendingKeys = store.files.keys.toSet()
        shown.value = false
        waitForIdle()
        secondShown.value = true
        waitForIdle()
        waitUntil("the second instance opens", LOAD_LIMIT_MS) {
            onAllNodes(hasTestTag("idac.garage.scan-photo")).fetchSemanticsNodes().isNotEmpty()
        }
        secondShown.value = false
        waitForIdle()
        assertTrue(store.files.keys.containsAll(pendingKeys))
        shown.value = true
        waitForIdle()
        waitUntil("the scan resumes", LOAD_LIMIT_MS) { calls >= 2 }
        gate.complete(Unit)
        waitUntil("the confirm sheet opens after resume", LOAD_LIMIT_MS) {
            onAllNodes(hasTestTag("idac.scan.time")).fetchSemanticsNodes().isNotEmpty()
        }
        onNodeWithTag("idac.scan.time").assertTextContains("3:21.558")
        waitUntil("the restored pending photo is cleared", LOAD_LIMIT_MS) { store.files.isEmpty() }
        assertTrue(app.garage.garage.bests.isEmpty())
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
        picker.enqueue(resultLines)
        onNodeWithTag("idac.garage.scan-photo").performClick()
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
        waitUntil("the restored Garage is loaded", LOAD_LIMIT_MS) { app.garage.loaded }
        onNodeWithTag("idac.scan.save").performClick()
        waitUntil("the edited time is saved", LOAD_LIMIT_MS) { app.garage.garage.bests.size == 1 }
        assertEquals(213_333, app.garage.garage.bests.single().timeMs)
        assertEquals("Edited driver", app.garage.garage.bests.single().driverName)
    }
}
