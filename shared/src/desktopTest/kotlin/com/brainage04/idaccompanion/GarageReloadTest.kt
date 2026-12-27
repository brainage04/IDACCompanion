package com.brainage04.idaccompanion

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.brainage04.idaccompanion.app.AppController
import com.brainage04.idaccompanion.app.GapState
import com.brainage04.idaccompanion.app.LaunchOptions
import com.brainage04.idaccompanion.app.Tab
import com.brainage04.idaccompanion.ui.AppEnvironment
import com.brainage04.idaccompanion.ui.IdacApp
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.MutableSharedFlow

@OptIn(ExperimentalTestApi::class)
class GarageReloadTest {
    private val folder: File = Files.createTempDirectory("idac-reload-test").toFile()

    @AfterTest
    fun removeFolder() {
        folder.deleteRecursively()
    }

    private fun garageJson(timeMs: Int) =
        """{"format":1,"nextId":2,"profile":{"playerName":"Thomas","cardNote":"x"},"cars":[],"bests":[{"id":1,"courseId":12,"timeMs":$timeMs,"recordedOn":"2026-12-27"}],"unlockedStyles":[],"unlockedColors":[],"customUnlocks":[]}"""

    @Test
    fun unchangedResumeKeepsReadyGapsOffline() = runDesktopComposeUiTest(800, 600) {
        File(folder, "garage.json").writeText(garageJson(192_480))
        val switch = SwitchFetcher(RecordedFetcher(sampleFiles()))
        val resume = MutableSharedFlow<Unit>(replay = 1, extraBufferCapacity = 1)
        lateinit var app: AppController
        setContent {
            IdacApp(
                AppEnvironment(folder.path, LaunchOptions(tab = Tab.Garage), fetcher = switch, resume = resume),
                onController = { app = it },
            )
        }
        waitUntil("loaded", 30_000) { app.garage.loaded }
        waitUntil("the gap is ready", 30_000) { app.garage.gaps[1] is GapState.Ready }
        switch.online = false
        resume.tryEmit(Unit)
        waitForIdle()
        waitForIdle()
        assertTrue(app.garage.gaps[1] is GapState.Ready)
    }

    @Test
    fun resumeReloadsANewerBestSavedByAnotherActivity() = runDesktopComposeUiTest(800, 600) {
        val resume = MutableSharedFlow<Unit>(replay = 1, extraBufferCapacity = 1)
        lateinit var app: AppController
        setContent {
            IdacApp(AppEnvironment(folder.path, LaunchOptions(tab = Tab.Garage), fetcher = RecordedFetcher(sampleFiles()), resume = resume), onController = { app = it })
        }
        waitUntil("the garage loads", 30_000) { app.garage.loaded }

        File(folder, "garage.json").writeText(garageJson(192_480))
        resume.tryEmit(Unit)
        waitUntil("the first best is shown", 30_000) { app.garage.garage.bests.any { it.timeMs == 192_480 } }

        File(folder, "garage.json").writeText(garageJson(180_000))
        resume.tryEmit(Unit)
        waitUntil("the newer best replaces the stale one", 30_000) { app.garage.garage.bests.singleOrNull()?.timeMs == 180_000 }

        app.garage.removeBest(1)
        waitUntil("the newer best is removed from disk", 30_000) { !File(folder, "garage.json").readText().contains("\"timeMs\":180000") }
        assertFalse(app.garage.garage.bests.any { it.timeMs == 180_000 })
    }
}
