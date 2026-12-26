package com.brainage04.idaccompanion

import android.os.Bundle
import android.os.Parcel
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.brainage04.idaccompanion.platform.FetchResult
import com.brainage04.idaccompanion.platform.Fetcher
import com.brainage04.idaccompanion.ui.AppEnvironment
import com.brainage04.idaccompanion.ui.IdacApp
import java.io.IOException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

private const val LOAD_TIMEOUT_MS = 20_000L
private val isRow = SemanticsMatcher("is a catalog row") { it.config.getOrNull(SemanticsProperties.TestTag).orEmpty().startsWith("idac.catalog.row.") }

private object Offline : Fetcher {
    override suspend fun get(url: String): FetchResult = throw IOException("offline")
}

class OfflineActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { IdacApp(AppEnvironment(filesDir.path, fetcher = Offline)) }
    }
}

/** Android closes an app in the background and starts it again, here in the wide layout, with nothing but the state it saved. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class TypedTextTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var activity: ActivityController<OfflineActivity>

    @Before
    fun open() {
        activity = Robolectric.buildActivity(OfflineActivity::class.java).setup()
    }

    @After
    fun close() {
        activity.close()
    }

    private fun closeAndRestore() {
        val state = Bundle()
        activity.pause().stop().saveInstanceState(state).destroy()
        val parcel = Parcel.obtain()
        state.writeToParcel(parcel, 0)
        parcel.setDataPosition(0)
        val saved = parcel.readBundle(OfflineActivity::class.java.classLoader)
        parcel.recycle()
        RuntimeEnvironment.setQualifiers("w1000dp-h700dp-land")
        activity = Robolectric.buildActivity(OfflineActivity::class.java).setup(saved)
    }

    private fun node(tag: String): SemanticsNodeInteraction {
        compose.waitUntil(LOAD_TIMEOUT_MS) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
        return compose.onNodeWithTag(tag)
    }

    private fun rows(): List<String> {
        compose.waitUntil(LOAD_TIMEOUT_MS) { compose.onAllNodes(isRow).fetchSemanticsNodes().isNotEmpty() }
        return compose.onAllNodes(isRow).fetchSemanticsNodes().map { it.config[SemanticsProperties.TestTag] }
    }

    private fun keeps(tag: String, text: String) {
        node(tag).performTextInput(text)
        closeAndRestore()
        node(tag).assertTextContains(text)
    }

    @Test
    fun theCatalogSearchComesBackWithItsResults() {
        node("idac.shell.tab.catalog").performClick()
        node("idac.catalog.search").performTextInput("ae86")
        node("idac.catalog.chip.cars").performClick()
        compose.waitForIdle()
        val found = rows()
        closeAndRestore()
        node("idac.catalog.search").assertTextContains("ae86")
        val shown = rows()
        assertEquals(found.take(shown.size), shown.take(found.size))
    }

    @Test
    fun theSearchBehindAnOpenCarComesBack() {
        node("idac.shell.tab.catalog").performClick()
        node("idac.catalog.search").performTextInput("ae86")
        compose.waitForIdle()
        compose.onAllNodes(isRow)[0].performClick()
        node("idac.catalog.back")
        closeAndRestore()
        node("idac.catalog.add-to-garage")
        node("idac.catalog.search").assertTextContains("ae86")
        compose.onAllNodesWithTag("idac.catalog.back").assertCountEquals(0)
    }

    @Test
    fun theProfileComesBack() {
        node("idac.shell.tab.garage").performClick()
        node("idac.garage.edit-profile").performClick()
        keeps("idac.garage.field.aime-card-note", "blue car")
    }

    @Test
    fun aCarBeingAddedComesBack() {
        node("idac.shell.tab.garage").performClick()
        node("idac.garage.section.cars").performClick()
        node("idac.garage.section-action.add-car").performClick()
        keeps("idac.garage.field.nickname-optional", "Panda")
    }

    @Test
    fun aTimeBeingAddedComesBackWithTheSearchForItsCourse() {
        node("idac.shell.tab.garage").performClick()
        node("idac.garage.section-action.add-time").performClick()
        node("idac.garage.field.time-m-ss-mmm").performTextInput("2:41")
        node("idac.garage.picker.course").performClick()
        keeps("idac.garage.picker-search", "Usui")
        node("idac.garage.field.time-m-ss-mmm").assertTextContains("2:41")
    }
}
