@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.brainage04.idaccompanion

import com.brainage04.idaccompanion.app.LaunchOptions
import com.brainage04.idaccompanion.app.Loadable
import com.brainage04.idaccompanion.app.RankingMode
import com.brainage04.idaccompanion.app.RankingsController
import com.brainage04.idaccompanion.domain.Weather
import com.brainage04.idaccompanion.sega.EVENT_TYPE_TIME
import com.brainage04.idaccompanion.sega.RankingQuery
import com.brainage04.idaccompanion.sega.SegaApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

class RankingsControllerTest {
    private suspend fun TestScope.started(options: LaunchOptions = LaunchOptions(), files: Map<String, String> = sampleFiles()): RankingsController {
        val controller = RankingsController(this, SegaApi(RecordedFetcher(files)))
        controller.start(options)
        advanceUntilIdle()
        return controller
    }

    @Test
    fun `opens on SEGA's default course with every area and car`() = runTest {
        val r = started()
        assertIs<Loadable.Ready<*>>(r.const)
        assertEquals(RankingQuery.TimeAttack(12, null, null), r.query)
        r.load()
        advanceUntilIdle()
        assertIs<Loadable.Ready<*>>(r.board)
    }

    @Test
    fun `a failed const load is reported and leaves no board to load`() = runTest {
        val r = started(files = emptyMap())
        assertEquals("SEGA has no leaderboard for this combination.", (r.const as Loadable.Failed).message)
        assertNull(r.query)
    }

    @Test
    fun `changing location keeps weather and direction where the new location has them`() = runTest {
        val r = started()
        r.selectWeather(Weather.Snow)
        assertEquals(48, r.courseId, "秋名（雪）／下り")
        r.selectLocation("赤城")
        assertEquals(100, r.courseId, "赤城（雪）／下り keeps snow and downhill")
        r.selectLocation("箱根")
        assertEquals(52, r.courseId, "箱根 has no snow, so it falls back to clear and keeps downhill")
        r.selectRoute(54)
        r.selectWeather(Weather.Clear)
        assertEquals(54, r.courseId)
    }

    @Test
    fun `picking a car selects its style and class chips switch the style`() = runTest {
        val r = started()
        r.selectClass("HC")
        assertEquals("HC", r.activeClass)
        assertNull(r.styleId, "with all cars a class only filters the listed records")
        r.selectCar(0)
        assertEquals(131_072, r.styleId, "the car keeps the class the filter was on")
        assertEquals(RankingQuery.TimeAttack(12, null, 131_072), r.query)
        r.selectClass("AR")
        assertEquals(65_536, r.styleId)
        r.selectCar(6)
        assertEquals(65_536 or 6, r.styleId, "SUPRA RZ has AR")
        r.selectCar(14)
        assertEquals(14, r.styleId, "GR86 only has DH, so the car falls back to its first style")
        r.selectCar(null)
        assertNull(r.styleId)
        assertNull(r.carId)
    }

    @Test
    fun `a class filter keeps only records of that class when all cars are shown`() = runTest {
        val r = started()
        r.load()
        advanceUntilIdle()
        val board = (r.board as Loadable.Ready).value
        assertEquals(board.records.size, r.visibleRecords(board).size)
        r.selectClass("DH")
        val dh = r.visibleRecords(board)
        assertTrue(dh.isNotEmpty() && dh.all { it.carClass == "DH" })
        r.search = board.records.first().shop.take(4)
        assertTrue(r.visibleRecords(board).all { it.shop.lowercase().contains(r.search.lowercase()) || it.name.lowercase().contains(r.search.lowercase()) || it.carName.lowercase().contains(r.search.lowercase()) })
    }

    @Test
    fun `events default to the current season and its newest event`() = runTest {
        val r = started()
        assertEquals(6, r.seasonId)
        assertEquals(EVENT_TYPE_TIME, r.eventType)
        assertEquals(41, r.eventId)
        r.mode = RankingMode.Events
        assertEquals(RankingQuery.Event(41, EVENT_TYPE_TIME), r.query)
        r.selectSeason(4)
        assertEquals(15, r.eventId, "type stays timetrial; its newest season 4 event is 15")
        r.selectEventType("point")
        assertEquals(20, r.eventId, "SEGA's order_no 4 is the newest of the season 4 point events")
    }

    @Test
    fun `launch options pick the start state once the const is loaded`() = runTest {
        val r = started(LaunchOptions(rankingsCourseId = 100, rankingsCarId = 0, rankingsClass = "AR"))
        assertEquals(RankingQuery.TimeAttack(100, null, 65_536), r.query)
        val events = started(LaunchOptions(rankingsEvents = true))
        assertEquals(RankingMode.Events, events.mode)
    }

    @Test
    fun `showing a course or car from the catalog switches to time attack`() = runTest {
        val r = started(LaunchOptions(rankingsEvents = true))
        r.showCourse(36)
        assertEquals(RankingMode.TimeAttack, r.mode)
        assertEquals(36, r.courseId)
        r.showCar(256, "HC")
        assertEquals(256 or (2 shl 16), r.styleId)
    }
}
