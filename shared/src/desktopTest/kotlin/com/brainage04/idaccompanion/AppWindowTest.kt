package com.brainage04.idaccompanion

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.test.withKeyDown
import com.brainage04.idaccompanion.app.AppController
import com.brainage04.idaccompanion.app.LaunchOptions
import com.brainage04.idaccompanion.app.Tab
import com.brainage04.idaccompanion.catalog.EntryKind
import com.brainage04.idaccompanion.ui.AppEnvironment
import com.brainage04.idaccompanion.ui.IdacApp
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val WINDOW_WIDTH = 1600
private const val WINDOW_HEIGHT = 900
private const val LOAD_LIMIT_MS = 30_000L
private const val ROUNDING_PX = 1.5f

/** Opens the whole app in a wide desktop window and uses it with the mouse and the keyboard. */
@OptIn(ExperimentalTestApi::class)
class AppWindowTest {
    private val folder: File = Files.createTempDirectory("idac-test").toFile()

    @AfterTest
    fun removeFolder() {
        folder.deleteRecursively()
    }

    private fun window(tab: Tab, use: ComposeUiTest.(AppController) -> Unit) = runDesktopComposeUiTest(WINDOW_WIDTH, WINDOW_HEIGHT) {
        var app: AppController? = null
        setContent {
            IdacApp(AppEnvironment(folder.path, LaunchOptions(tab = tab), zoomEnabled = true, fetcher = RecordedFetcher(sampleFiles())), onController = { app = it })
        }
        try {
            waitUntil("the app is loaded", LOAD_LIMIT_MS) { onAllNodes(hasTestTag(tag(tab))).fetchSemanticsNodes().isNotEmpty() }
        } finally {
            println("Tab $tab: controller=${app?.tab}, settings loaded=${app?.settings?.loaded}, clock=${mainClock.currentTime}")
        }
        use(checkNotNull(app))
    }

    private fun tag(tab: Tab) = "idac.shell.tab.${tab.name.lowercase()}"

    private fun ComposeUiTest.bounds(tag: String): Rect = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    @Test
    fun `catalog opens repeatedly`() = repeat(100) {
        window(Tab.Catalog) { onNodeWithTag(tag(Tab.Catalog)).assertIsSelected() }
    }

    @Test
    fun `Ctrl with plus and minus and Ctrl with the wheel zoom the whole window`() = window(Tab.Catalog) {
        val normal = bounds(tag(Tab.Garage)).height
        fun assertZoom(factor: Float, how: String) {
            waitForIdle()
            assertEquals(normal * factor, bounds(tag(Tab.Garage)).height, ROUNDING_PX, how)
        }

        onRoot().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Equals) } }
        assertZoom(1.1f, "Ctrl +")
        onRoot().performKeyInput { withKeyDown(Key.CtrlLeft) { repeat(2) { pressKey(Key.Minus) } } }
        assertZoom(0.9f, "Ctrl -")
        onRoot().performKeyInput { keyDown(Key.CtrlLeft) }
        onRoot().performMouseInput { repeat(4) { scroll(-1f) } }
        onRoot().performKeyInput { keyUp(Key.CtrlLeft) }
        assertZoom(1.1f, "Ctrl and four wheel steps up")
    }

    @Test
    fun `a course page shows its leaderboard without leaving the catalog`() = window(Tab.Catalog) { app ->
        app.catalogScreen.select(EntryKind.Course, 12)
        val leader = "Player1"
        waitUntil("the leader is on the course page", LOAD_LIMIT_MS) { onAllNodes(hasText(leader)).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(tag(Tab.Catalog)).assertIsSelected()
    }

    @Test
    fun `the Garage uses the whole width of a wide window`() = window(Tab.Garage) { app ->
        repeat(4) { app.garage.addCar(it, "DH", "", "") }
        onNodeWithTag("idac.garage.section.cars").performClick()
        val removeButton = "idac.garage.remove-car."
        waitUntil("four cars are listed", LOAD_LIMIT_MS) { (1..4).all { onAllNodes(hasTestTag(removeButton + it)).fetchSemanticsNodes().isNotEmpty() } }
        val cards = (1..4).map { bounds(removeButton + it) }
        assertEquals(1, cards.map { it.top }.distinct().size, "the cars stand side by side: $cards")
        assertTrue(cards.maxOf { it.right } > WINDOW_WIDTH * 0.9f, "the last car reaches the right edge: $cards")
    }
}
