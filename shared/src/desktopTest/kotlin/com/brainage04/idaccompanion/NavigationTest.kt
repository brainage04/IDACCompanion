@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.brainage04.idaccompanion

import androidx.compose.runtime.snapshots.Snapshot
import com.brainage04.idaccompanion.app.AppController
import com.brainage04.idaccompanion.app.GarageSection
import com.brainage04.idaccompanion.app.LaunchOptions
import com.brainage04.idaccompanion.app.NavHistory
import com.brainage04.idaccompanion.app.RankingMode
import com.brainage04.idaccompanion.app.Tab
import com.brainage04.idaccompanion.catalog.EntryKind
import com.brainage04.idaccompanion.domain.Weather
import com.brainage04.idaccompanion.garage.FileGarageRepository
import com.brainage04.idaccompanion.platform.Fetcher
import com.brainage04.idaccompanion.sega.ImageRepository
import com.brainage04.idaccompanion.sega.SegaApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

private const val SETTLE_ROUNDS = 2

class NavigationTest {
    @Test
    fun `back and forward walk the stops in order`() {
        val history = NavHistory<String>()
        assertFalse(history.canGoBack)
        history.push("a")
        history.push("b")
        history.push("c")
        assertEquals("b", history.back())
        assertEquals("a", history.back())
        assertNull(history.back(), "the first stop has nothing behind it")
        assertEquals("b", history.forward())
        assertEquals("c", history.forward())
        assertNull(history.forward())
    }

    @Test
    fun `a new stop drops everything forward of the current one`() {
        val history = NavHistory<String>()
        listOf("a", "b", "c").forEach(history::push)
        history.back()
        history.back()
        history.push("d")
        assertFalse(history.canGoForward)
        assertEquals("a", history.back())
        assertEquals("d", history.forward())
    }

    @Test
    fun `pushing the current stop again adds nothing`() {
        val history = NavHistory<String>()
        history.push("a")
        history.push("a")
        assertFalse(history.canGoBack)
        history.push("b")
        history.back()
        history.push("a")
        assertTrue(history.canGoForward, "restoring a stop is not a new visit")
    }

    @Test
    fun `the history keeps only the newest stops`() {
        val history = NavHistory<Int>(limit = 3)
        (1..5).forEach(history::push)
        assertEquals(4, history.back())
        assertEquals(3, history.back())
        assertNull(history.back())
    }

    @Test
    fun `stops that become equal in a rewrite are one stop`() {
        val history = NavHistory<String>()
        listOf("a", "?", "b", "c").forEach(history::push)
        history.back()
        history.rewrite { if (it == "?") "a" else it }
        assertEquals("b", history.current)
        assertEquals("a", history.back())
        assertFalse(history.canGoBack)
    }

    private suspend fun TestScope.app(options: LaunchOptions = LaunchOptions(tab = Tab.Rankings), fetcher: Fetcher = RecordedFetcher(sampleFiles())): AppController {
        val app = AppController(
            scope = backgroundScope,
            catalog = catalog,
            glossary = glossary,
            api = SegaApi(fetcher),
            garageRepository = FileGarageRepository(MemoryStore()),
            settingsStore = MemoryStore(),
            trackingStore = MemoryStore(),
            trackingResults = MemoryStore(),
            images = ImageRepository(RecordedFetcher(emptyMap())),
            options = options,
        )
        settle()
        return app
    }

    /**
     * Compose applies snapshot writes between frames; a test has no frames, so it applies them by hand.
     * advanceUntilIdle skips background-scope work, so runCurrent runs the controller's coroutines.
     */
    private fun TestScope.settle() {
        repeat(SETTLE_ROUNDS) {
            advanceUntilIdle()
            runCurrent()
            Snapshot.sendApplyNotifications()
            runCurrent()
        }
    }

    @Test
    fun crewTabStartsWithoutHistory() = runTest {
        val app = app(LaunchOptions(tab = Tab.Crew))
        assertEquals(Tab.Crew, app.tab)
        assertFalse(app.canGoBack)
    }

    @Test
    fun `tab catalog selection rankings filters and garage section each become a stop`() = runTest {
        val app = app()
        assertFalse(app.canGoBack, "the start state is the first stop")

        app.tab = Tab.Catalog
        settle()
        app.catalogScreen.select(EntryKind.Course, 12)
        settle()
        app.rankings.selectWeather(Weather.Snow)
        settle()
        app.tab = Tab.Garage
        settle()
        app.garage.section = GarageSection.Unlocks
        settle()
        assertTrue(app.canGoBack)

        app.goBack()
        settle()
        assertEquals(Tab.Garage, app.tab)
        assertEquals(GarageSection.Times, app.garage.section, "the section was its own stop")
        app.goBack()
        settle()
        assertEquals(Tab.Catalog, app.tab)
        assertEquals(48, app.rankings.courseId, "snow was selected at this stop")
        app.goBack()
        settle()
        assertEquals(12, app.rankings.courseId)
        assertEquals(12, app.catalogScreen.selected?.id)
        app.goBack()
        settle()
        assertNull(app.catalogScreen.selected)
        assertEquals(Tab.Catalog, app.tab)
        app.goBack()
        settle()
        assertEquals(Tab.Rankings, app.tab)
        assertFalse(app.canGoBack)

        app.goForward()
        settle()
        assertEquals(Tab.Catalog, app.tab)
        assertTrue(app.canGoForward, "going back and forward does not add stops")
    }

    @Test
    fun `restoring a stop restores the rankings filters`() = runTest {
        val app = app()
        app.rankings.selectCar(0)
        app.rankings.mode = RankingMode.Events
        settle()
        val events = app.rankings.navState()
        app.rankings.mode = RankingMode.TimeAttack
        app.rankings.selectCar(null)
        settle()
        app.rankings.restore(events)
        assertEquals(events, app.rankings.navState())
    }

    @Test
    fun `an entry opened at launch goes back to the catalog list and stays there`() = runTest {
        val app = app(LaunchOptions(tab = Tab.Catalog, catalogSelect = "course:12"))
        app.goBack()
        settle()
        assertNull(app.catalogScreen.selected)
        assertEquals(Tab.Catalog, app.tab)
        assertFalse(app.canGoBack)
    }

    @Test
    fun `an entry behind another tab at launch adds no stop`() = runTest {
        assertFalse(app(LaunchOptions(tab = Tab.Garage, catalogSelect = "course:12")).canGoBack)
    }

    @Test
    fun `stops made while the ranking data loads stay in order`() = runTest {
        val fetcher = GatedFetcher(RecordedFetcher(sampleFiles()))
        val app = app(fetcher = fetcher)
        app.tab = Tab.Catalog
        settle()
        app.catalogScreen.select(EntryKind.Course, 12)
        settle()
        app.goBack()
        settle()
        assertEquals(Tab.Catalog, app.tab)
        assertNull(app.catalogScreen.selected)
        app.tab = Tab.Garage
        settle()
        fetcher.gate.complete(Unit)
        settle()
        app.goBack()
        settle()
        assertEquals(Tab.Catalog, app.tab)
        app.goBack()
        settle()
        assertEquals(Tab.Rankings, app.tab)
        assertEquals(12, app.rankings.courseId)
        assertFalse(app.canGoBack, "the data that loaded added no stop")
    }

    @Test
    fun `a car opened in the rankings while offline gets its class once the data loads`() = runTest {
        val car = constData.cars.first { constData.stylesOf(it.id).size > 1 }
        val style = constData.stylesOf(car.id).last()
        val fetcher = SwitchFetcher(RecordedFetcher(sampleFiles()), online = false)
        val app = app(LaunchOptions(tab = Tab.Catalog), fetcher)
        app.showLeaderboardForCar(car.id, style.routeClass)
        settle()
        assertNull(app.rankings.query, "no board of every car stands in for the car's own")
        app.tab = Tab.Garage
        settle()
        fetcher.online = true
        app.rankings.reload()
        settle()
        assertEquals(style.id, app.rankings.styleId)
        app.goBack()
        settle()
        assertEquals(Tab.Rankings, app.tab)
        assertEquals(car.id, app.rankings.carId)
        assertEquals(style.id, app.rankings.styleId)
    }

    @Test
    fun `malformed catalog selections do not open a different entry or break startup`() = runTest {
        for (spec in listOf("car", "car:abc", "course:12:1", "unknown:12", "course:2147483648")) {
            val app = app(LaunchOptions(tab = Tab.Catalog, catalogSelect = spec))
            assertNull(app.catalogScreen.selected, spec)
            assertFalse(app.canGoBack)
        }
        val valid = app(LaunchOptions(tab = Tab.Catalog, catalogSelect = "course:12"))
        assertEquals(assertNotNull(catalog.find(EntryKind.Course, 12)).key, valid.catalogScreen.selected?.key)
    }

    @Test
    fun `launch options reach the filters without adding a stop`() = runTest {
        val app = app(LaunchOptions(rankingsCourseId = 48, rankingsEvents = true))
        assertEquals(48, app.rankings.courseId)
        assertEquals(RankingMode.Events, app.rankings.mode)
        assertNotNull(app.rankings.eventId)
        assertFalse(app.canGoBack)
    }

    @Test
    fun `back to a stop from before the ranking data loaded keeps a course`() = runTest {
        val fetcher = SwitchFetcher(RecordedFetcher(sampleFiles()), online = false)
        val app = app(fetcher = fetcher)
        app.tab = Tab.Catalog
        settle()
        fetcher.online = true
        app.rankings.reload()
        settle()
        assertEquals(12, app.rankings.courseId)
        app.goBack()
        settle()
        assertEquals(Tab.Rankings, app.tab)
        assertEquals(12, app.rankings.courseId)
        assertFalse(app.canGoBack)
    }

    @Test
    fun `back to a course opened in the rankings while offline keeps its course and gets a season`() = runTest {
        val fetcher = SwitchFetcher(RecordedFetcher(sampleFiles()), online = false)
        val app = app(LaunchOptions(tab = Tab.Catalog, catalogSelect = "course:48"), fetcher)
        app.showLeaderboardForCourse(48)
        settle()
        fetcher.online = true
        app.rankings.reload()
        settle()
        val season = assertNotNull(app.rankings.seasonId)
        app.tab = Tab.Garage
        settle()
        app.goBack()
        settle()
        assertEquals(Tab.Rankings, app.tab)
        assertEquals(48, app.rankings.courseId)
        assertEquals(season, app.rankings.seasonId)
        while (app.canGoBack) {
            app.goBack()
            settle()
            assertNotNull(app.rankings.seasonId)
            assertNotNull(app.rankings.courseId)
        }
    }
}
