package com.brainage04.idaccompanion

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.test.withKeyDown
import com.brainage04.idaccompanion.app.AppController
import com.brainage04.idaccompanion.app.LaunchOptions
import com.brainage04.idaccompanion.app.Tab
import com.brainage04.idaccompanion.catalog.EntryKind
import com.brainage04.idaccompanion.tracking.Friend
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
private const val REPEATED_OPENS = 100

/** Opens the whole app in a wide desktop window and uses it with the mouse and the keyboard. */
@OptIn(ExperimentalTestApi::class)
class AppWindowTest {
    private val folder: File = Files.createTempDirectory("idac-test").toFile()

    @AfterTest
    fun removeFolder() {
        folder.deleteRecursively()
    }

    private fun window(tab: Tab, use: ComposeUiTest.(AppController) -> Unit) = runDesktopComposeUiTest(WINDOW_WIDTH, WINDOW_HEIGHT) {
        lateinit var app: AppController
        setContent {
            IdacApp(AppEnvironment(folder.path, LaunchOptions(tab = tab), zoomEnabled = true, fetcher = RecordedFetcher(sampleFiles())), onController = { app = it })
        }
        waitUntil("the app is loaded", LOAD_LIMIT_MS) { onAllNodes(hasTestTag(tag(tab))).fetchSemanticsNodes().isNotEmpty() }
        use(app)
    }

    private fun tag(tab: Tab) = "idac.shell.tab.${tab.name.lowercase()}"

    private fun ComposeUiTest.bounds(tag: String): Rect = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    @Test
    fun `the catalog opens every time`() = repeat(REPEATED_OPENS) {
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
    fun `Crew compares saved drivers on the course without leaving the tab`() = window(Tab.Crew) { app ->
        fun edit(action: String, name: String) {
            onNodeWithTag("idac.crew.$action").performClick()
            onNodeWithTag("idac.crew.field.driver-name").performTextInput(name)
            onNodeWithTag("idac.crew.dialog-confirm").performClick()
            waitUntil("driver saved", LOAD_LIMIT_MS) { onAllNodes(hasText(name)).fetchSemanticsNodes().isNotEmpty() }
        }
        waitUntil("crew loaded", LOAD_LIMIT_MS) { app.tracking.loaded }
        edit("edit-me", "Player1")
        edit("add-friend", "Player2")
        edit("add-friend", "Unlisted")
        onNodeWithTag("idac.crew.refresh").performClick()
        waitUntil("the comparison is visible", LOAD_LIMIT_MS) { onAllNodes(hasText("Not in top 1000")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Player1 (you)").assertExists()
        onNodeWithText("3:05.045").assertExists()
        onNodeWithText("3:05.121").assertExists()
        onNodeWithText("+0.076").assertExists()
        onNodeWithText("02/09/2026").assertExists()
        onNodeWithTag(tag(Tab.Crew)).assertIsSelected()
        assertTrue(bounds("idac.crew.course.12").right > WINDOW_WIDTH * 0.9f)
    }

    @Test
    fun crewShowsSavedDriverTimesOnPublicBoards() = window(Tab.Crew) { app ->
        waitUntil("crew screen is shown", LOAD_LIMIT_MS) {
            onAllNodes(hasTestTag("idac.crew.edit-me")).fetchSemanticsNodes().isNotEmpty()
        }
        onNodeWithTag(tag(Tab.Crew)).assertIsSelected()
        waitUntil("crew loaded", LOAD_LIMIT_MS) { app.tracking.loaded }
        app.tracking.addFriend(Friend("Player1"))
        waitUntil("driver time is on the course", LOAD_LIMIT_MS) {
            onAllNodes(hasText("3:05.045")).fetchSemanticsNodes().isNotEmpty() &&
                onAllNodes(hasTestTag("idac.crew.course.12")).fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(onAllNodes(hasText("Player1")).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `the phone tab bar opens Crew and the driver card shows the selected area`() = runDesktopComposeUiTest(411, 891) {
        val environment = AppEnvironment(folder.path, LaunchOptions(tab = Tab.Catalog), fetcher = RecordedFetcher(sampleFiles()))
        setContent { IdacApp(environment) }
        waitUntil("Crew tab is visible", LOAD_LIMIT_MS) { onAllNodes(hasTestTag(tag(Tab.Crew))).fetchSemanticsNodes().isNotEmpty() }
        val tabs = Tab.entries.map { bounds(tag(it)) }
        assertTrue(tabs.zipWithNext().all { (a, b) -> a.right <= b.left && a.top == b.top })
        onNodeWithTag(tag(Tab.Crew)).performClick()
        waitUntil("driver card is visible", LOAD_LIMIT_MS) { onAllNodes(hasTestTag("idac.crew.edit-me")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("idac.crew.edit-me").performClick()
        onNodeWithTag("idac.crew.field.driver-name").performTextInput("Player1")
        onNodeWithTag("idac.crew.field.home-shop-optional").performTextInput("Home")
        waitUntil("areas are available", LOAD_LIMIT_MS) { onAllNodes(hasTestTag("idac.crew.picker.area")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("idac.crew.picker.area").performClick()
        onNodeWithTag("idac.crew.picker-item.0").performClick()
        onNodeWithTag("idac.crew.dialog-confirm").performClick()
        waitUntil("driver card is saved", LOAD_LIMIT_MS) { onAllNodes(hasText("Home")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Hokkaido", substring = true).assertExists()
        onNodeWithTag(tag(Tab.Crew)).assertIsSelected()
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
