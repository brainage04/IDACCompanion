@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.brainage04.idaccompanion

import com.brainage04.idaccompanion.platform.FetchResult
import com.brainage04.idaccompanion.platform.Fetcher
import com.brainage04.idaccompanion.platform.TextStore
import com.brainage04.idaccompanion.sega.RankingQuery
import com.brainage04.idaccompanion.sega.SEGA_RANKING_BASE_URL
import com.brainage04.idaccompanion.sega.SegaApi
import com.brainage04.idaccompanion.tracking.DriverProfile
import com.brainage04.idaccompanion.tracking.Friend
import com.brainage04.idaccompanion.tracking.TrackingController
import com.brainage04.idaccompanion.tracking.TrackingSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

class TrackingControllerTest {
    private val profiles = MemoryStore()
    private val results = MemoryStore()
    private val recorded = RecordedFetcher(sampleFiles())

    private fun TestScope.open(api: SegaApi = SegaApi(recorded)): TrackingController {
        val crew = TrackingController(this, api, profiles, results) { "2026-12-27" }
        crew.start()
        advanceUntilIdle()
        return crew
    }

    @Test
    fun `the exact shop narrows a normalized name and a blank shop accepts any`() = runTest {
        val crew = open()
        crew.setMe(DriverProfile("　ｐＬＡＹＥＲ２ ", " ゲームセンター２ ", 0))
        crew.addFriend(Friend("Player1", "ゲームセンター1"))
        crew.addFriend(Friend("Player2", "ゲームセンター1"))
        crew.addFriend(Friend("player2"))
        crew.addFriend(Friend("Player"))
        advanceUntilIdle()
        crew.refresh()
        advanceUntilIdle()
        assertNull(crew.problem)
        assertEquals(listOf(12), crew.courseIds)
        val rows = crew.friendComparison(12)
        assertEquals(listOf(2, 1, null, 2, null), rows.map { it.hit?.rank })
        assertEquals(listOf(null, -76, null, 0, null), rows.map { it.gapMs })
        val own = assertNotNull(rows.first().hit)
        assertEquals(185121, own.timeMs)
        assertEquals(120, own.boardSize)
        assertEquals("FD3S", own.carName)
        assertEquals("DH", own.carClass)
        assertEquals("61f9baaeb3aa173bfd635d42c3737872", own.titleId)
        assertEquals("2026/12/20 22:25:03", own.calcDate)
        assertEquals("秋名／下り", own.courseName)
        val restart = open()
        assertEquals(crew.hits, restart.hits)
        assertEquals("2026-12-27", restart.lastScanAt)
        restart.setMe(DriverProfile())
        repeat(restart.settings.friends.size) { restart.removeFriend(0) }
        advanceUntilIdle()
        assertFalse(restart.hasDrivers)
        assertTrue(restart.hits.isEmpty())
        assertTrue(open().hits.isEmpty())
    }

    @Test
    fun `saving a driver or reopening discovers times without a refresh click`() = runTest {
        val crew = TrackingController(this, SegaApi(recorded), profiles, results) { "2026-12-27" }
        crew.start()
        advanceUntilIdle()
        crew.addFriend(Friend("Player1"))
        advanceUntilIdle()
        assertEquals(listOf(12), crew.courseIds)
        assertNotNull(crew.lastScanAt)

        val reopened = TrackingController(this, SegaApi(recorded), profiles, results) { "2026-12-27" }
        reopened.start()
        advanceUntilIdle()
        assertEquals(listOf(12), reopened.courseIds)
        assertNull(reopened.problem)
    }

    @Test
    fun `each board is requested once for the whole crew with no more than four in flight`() = runTest {
        var active = 0
        var peak = 0
        val api = SegaApi(object : Fetcher {
            override suspend fun get(url: String): FetchResult {
                peak = maxOf(peak, ++active)
                delay(1)
                active--
                return recorded.get(url)
            }
        })
        val crew = open(api)
        repeat(5) { crew.addFriend(Friend("Absent$it")) }
        advanceUntilIdle()
        crew.refresh()
        crew.refresh()
        advanceUntilIdle()
        val expected = constJson.course.map { "$SEGA_RANKING_BASE_URL/${RankingQuery.TimeAttack(it.id, null, null).path}.json" }.distinct()
        assertEquals(listOf("$SEGA_RANKING_BASE_URL/const.json") + expected.sorted(), recorded.requests.sorted())
        assertEquals(4, peak)
        assertEquals(expected.size, crew.progress.total)
        assertEquals(expected.size, crew.progress.done)
        assertFalse(crew.scanning)
        assertTrue(crew.hits.isEmpty())
        assertNotNull(open().lastScanAt)
        val before = recorded.requests.size
        crew.refresh()
        advanceUntilIdle()
        assertEquals(before, recorded.requests.size)
    }

    @Test
    fun `the fastest duplicate wins and courses with my time come first`() = runTest {
        val extra = """{"calcDate":"2026/12/20","records":[
            {"name":"Player2","rank":"3","record":"2:20.123"},
            {"name":"Player2","rank":"2","record":"2:19.123"},
            {"name":"Player2","rank":"1","record":"2:19.123"}]}"""
        val crew = open(SegaApi(RecordedFetcher(sampleFiles() + ("ta_course-0_area-all_car-all.json" to extra))))
        crew.setMe(DriverProfile("Player1"))
        crew.addFriend(Friend("Player2"))
        advanceUntilIdle()
        crew.refresh()
        advanceUntilIdle()
        assertEquals(listOf(12, 0), crew.courseIds)
        assertEquals(1, crew.hits.single { it.courseId == 0 }.rank)
        assertNull(crew.friendComparison(0).last().gapMs)
    }

    @Test
    fun `a failed course list or board keeps the last completed scan until retry`() = runTest {
        val network = SwitchFetcher(recorded)
        val api = SegaApi(network)
        val crew = open(api)
        crew.addFriend(Friend("Player1"))
        advanceUntilIdle()
        crew.refresh()
        advanceUntilIdle()
        val previous = crew.hits.single()
        api.clearCache()
        network.online = false
        crew.refresh()
        advanceUntilIdle()
        assertTrue(assertNotNull(crew.problem).contains("course list"))
        network.online = true
        api.const()
        network.online = false
        crew.refresh()
        advanceUntilIdle()
        assertTrue(assertNotNull(crew.problem).contains("leaderboards"))
        assertEquals(previous, crew.hits.single())
        assertEquals(2, results.writes)
        network.online = true
        crew.refresh()
        advanceUntilIdle()
        assertNull(crew.problem)
        assertEquals(3, results.writes)
    }

    @Test
    fun `profile edits and friend changes survive restart`() = runTest {
        val crew = open()
        val me = DriverProfile("Player1", "Home", 0)
        val friend = Friend("Player2", "Away")
        crew.setMe(me)
        crew.addFriend(Friend("Old"))
        crew.addFriend(Friend("Remove"))
        advanceUntilIdle()
        crew.updateFriend(0, friend)
        crew.removeFriend(1)
        advanceUntilIdle()
        assertEquals(TrackingSettings(me, listOf(friend)), open().settings)
    }

    @Test
    fun `retry saves the failed edit instead of scanning a different roster`() = runTest {
        var writable = false
        val store = object : TextStore by profiles {
            override suspend fun write(text: String) {
                if (!writable) throw java.io.IOException("read only")
                profiles.write(text)
            }
        }
        val crew = TrackingController(this, SegaApi(recorded), store, results)
        crew.start()
        advanceUntilIdle()
        crew.addFriend(Friend("Player2"))
        advanceUntilIdle()
        assertNotNull(crew.problem)
        assertFalse(crew.hasDrivers)
        writable = true
        crew.retry()
        advanceUntilIdle()
        assertNull(crew.problem)
        assertEquals("Player2", open().settings.friends.single().name)
        assertTrue(recorded.requests.isNotEmpty())
        assertEquals(listOf(12), crew.courseIds)
    }

    @Test
    fun `a failed results write keeps the earlier comparison and retry persists the new one`() = runTest {
        var writable = true
        val store = object : TextStore by results {
            override suspend fun write(text: String) {
                if (!writable) throw java.io.IOException("disk full")
                results.write(text)
            }
        }
        val crew = TrackingController(this, SegaApi(recorded), profiles, store) { "2026-12-27" }
        crew.start()
        advanceUntilIdle()
        crew.addFriend(Friend("Player1"))
        advanceUntilIdle()
        val previous = crew.hits.single()
        assertEquals(1, results.writes)

        writable = false
        crew.refresh()
        advanceUntilIdle()
        assertEquals(previous, crew.hits.single())
        assertTrue(assertNotNull(crew.problem).contains("save your times"))
        assertFalse(crew.scanning)
        assertEquals(1, results.writes)

        writable = true
        crew.retry()
        advanceUntilIdle()
        assertNull(crew.problem)
        assertEquals(previous, crew.hits.single())
        assertEquals(2, results.writes)
        val restart = TrackingController(this, SegaApi(recorded), profiles, store) { "2026-12-27" }
        restart.start()
        advanceUntilIdle()
        assertEquals(previous, restart.hits.single())
    }

    @Test
    fun `unreadable saved drivers or results cannot be overwritten`() = runTest {
        for (store in listOf(profiles, results)) {
            store.text = "{broken"
            val crew = open()
            assertNotNull(crew.problem)
            crew.setMe(DriverProfile("Player1"))
            crew.addFriend(Friend("Player2"))
            crew.refresh()
            advanceUntilIdle()
            assertEquals(0, profiles.writes)
            assertEquals(0, results.writes)
            store.text = null
        }
    }
}
