@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.brainage04.idaccompanion

import androidx.compose.runtime.snapshots.Snapshot
import com.brainage04.idaccompanion.app.AppController
import com.brainage04.idaccompanion.app.LaunchOptions
import com.brainage04.idaccompanion.app.Loadable
import com.brainage04.idaccompanion.app.Tab
import com.brainage04.idaccompanion.garage.FileGarageRepository
import com.brainage04.idaccompanion.platform.BlobStore
import com.brainage04.idaccompanion.platform.FetchResult
import com.brainage04.idaccompanion.platform.Fetcher
import com.brainage04.idaccompanion.platform.StoredBlob
import com.brainage04.idaccompanion.platform.TextStore
import com.brainage04.idaccompanion.sega.ImageRepository
import com.brainage04.idaccompanion.sega.RankingBoard
import com.brainage04.idaccompanion.sega.RankingQuery
import com.brainage04.idaccompanion.sega.RankingRecord
import com.brainage04.idaccompanion.sega.SEGA_RANKING_BASE_URL
import com.brainage04.idaccompanion.sega.SegaApi
import com.brainage04.idaccompanion.sega.SegaJson
import com.brainage04.idaccompanion.tracking.DriverMatcher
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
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
        crew.refresh()
        advanceUntilIdle()
        assertNotNull(crew.problem)
        assertFalse(crew.canRefresh)
        assertTrue(recorded.requests.isEmpty())
        writable = true
        crew.retry()
        advanceUntilIdle()
        assertNull(crew.problem)
        assertEquals("Player2", open().settings.friends.single().name)
        assertTrue(recorded.requests.isNotEmpty())
        assertEquals(listOf(12), crew.courseIds)
    }

    @Test
    fun `a failed scan does not replace an unsaved edit error`() = runTest {
        val gate = CompletableDeferred<Unit>()
        var failOnce = true
        val recorded = RecordedFetcher(sampleFiles())
        val fetcher = object : Fetcher {
            override suspend fun get(url: String): FetchResult {
                if (url.endsWith("ta_course-12_area-all_car-all.json")) {
                    gate.await()
                    if (failOnce) {
                        failOnce = false
                        return FetchResult(503, ByteArray(0))
                    }
                }
                return recorded.get(url)
            }
        }
        val saved = SegaJson.encodeToString(
            TrackingSettings.serializer(),
            TrackingSettings(friends = listOf(Friend("Player1"))),
        )
        val profiles = MemoryStore(saved)
        val results = MemoryStore()
        var writable = false
        val store = object : TextStore by profiles {
            override suspend fun write(text: String) {
                if (!writable) throw java.io.IOException("read only")
                profiles.write(text)
            }
        }
        val crew = TrackingController(this, SegaApi(fetcher), store, results) { "2026-12-27" }
        crew.start()
        advanceUntilIdle()
        assertTrue(crew.scanning)
        crew.addFriend(Friend("Player2"))
        advanceUntilIdle()
        assertTrue(assertNotNull(crew.problem).contains("save your drivers"))
        gate.complete(Unit)
        advanceUntilIdle()
        assertFalse(crew.scanning)
        assertTrue(assertNotNull(crew.problem).contains("save your drivers"))
        assertFalse(crew.canRefresh)
        writable = true
        crew.retry()
        advanceUntilIdle()
        assertNull(crew.problem)
        assertEquals(listOf("Player1", "Player2"), crew.settings.friends.map { it.name })
    }

    @Test
    fun `a failed results write keeps the earlier comparison and retry persists the new one`() = runTest {
        var writable = true
        var updated = false
        val base = RecordedFetcher(sampleFiles())
        val changed = """{"calcDate":"2026/12/21","records":[{"name":"Player1","rank":"1","record":"3:04.000","shopname":"","carname":"FD3S"}]}"""
        val fetcher = object : Fetcher {
            override suspend fun get(url: String): FetchResult {
                if (updated && url.endsWith("ta_course-12_area-all_car-all.json")) return FetchResult(200, changed.encodeToByteArray())
                return base.get(url)
            }
        }
        val store = object : TextStore by results {
            override suspend fun write(text: String) {
                if (!writable) throw java.io.IOException("disk full")
                results.write(text)
            }
        }
        val api = SegaApi(fetcher)
        val crew = TrackingController(this, api, profiles, store) { "2026-12-27" }
        crew.start()
        advanceUntilIdle()
        crew.addFriend(Friend("Player1"))
        advanceUntilIdle()
        val previous = crew.hits.single()
        assertEquals(185_045, previous.timeMs)
        assertEquals(1, results.writes)

        writable = false
        updated = true
        api.clearCache()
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
        assertEquals(184_000, crew.hits.single().timeMs)
        assertEquals(2, results.writes)
        val restart = TrackingController(this, SegaApi(SwitchFetcher(base, online = false)), profiles, store) { "2026-12-27" }
        restart.start()
        advanceUntilIdle()
        assertEquals(184_000, restart.hits.single().timeMs)
    }

    @Test
    fun `a roster changed during a scan discards the old scan and rescans for the new roster`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val base = RecordedFetcher(sampleFiles())
        var hold = true
        val fetcher = object : Fetcher {
            override suspend fun get(url: String): FetchResult {
                if (hold && url.endsWith("ta_course-12_area-all_car-all.json")) gate.await()
                return base.get(url)
            }
        }
        val crew = TrackingController(this, SegaApi(fetcher), profiles, results) { "2026-12-27" }
        crew.start()
        advanceUntilIdle()
        crew.addFriend(Friend("Player1"))
        advanceUntilIdle()
        assertTrue(crew.scanning)
        crew.addFriend(Friend("Player2"))
        advanceUntilIdle()
        assertEquals(2, crew.settings.friends.size)
        hold = false
        gate.complete(Unit)
        advanceUntilIdle()
        assertFalse(crew.scanning)
        assertNull(crew.problem)
        assertEquals(2, crew.hits.size)
        assertEquals(setOf("friend:0", "friend:1"), crew.hits.map { it.driverId }.toSet())
        assertEquals(1, results.writes)
        val saved = results.text.orEmpty()
        assertTrue(saved.contains("Player2"))
        assertTrue(saved.contains("friend:1"))
    }

    @Test
    fun `removing the last driver during a failing scan clears the error and retry`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val base = RecordedFetcher(sampleFiles())
        var hold = true
        val fetcher = object : Fetcher {
            override suspend fun get(url: String): FetchResult {
                if (hold && url.endsWith("ta_course-12_area-all_car-all.json")) {
                    gate.await()
                    return FetchResult(503, ByteArray(0))
                }
                return base.get(url)
            }
        }
        val crew = TrackingController(this, SegaApi(fetcher), profiles, results) { "2026-12-27" }
        crew.start()
        advanceUntilIdle()
        crew.addFriend(Friend("Player1"))
        advanceUntilIdle()
        assertTrue(crew.scanning)
        crew.removeFriend(0)
        advanceUntilIdle()
        assertFalse(crew.hasDrivers)
        hold = false
        gate.complete(Unit)
        advanceUntilIdle()
        assertFalse(crew.scanning)
        assertNull(crew.problem)
        assertFalse(crew.canRefresh)
        assertTrue(crew.hits.isEmpty())
    }

    @Test
    fun trackingKeepsTheFastestDuplicateRecordForTheSameDriver() {
        val matcher = DriverMatcher(TrackingSettings(friends = listOf(Friend("Player1"))))
        val board = RankingBoard(
            query = RankingQuery.TimeAttack(12, null, null),
            calcDate = "2026/12/21",
            records = listOf(
                RankingRecord(1, "Player1", "", "3:03.000", 183_000, null, "FD3S", null, "2026/12/21 10:00:00", "winner"),
                RankingRecord(5, "Player1", "", "3:05.000", 185_000, null, "AE86", null, "2026/12/21 11:00:00", "slower"),
                RankingRecord(9, "Player1", "", "3:03.000", 183_000, null, "RX7", null, "2026/12/21 12:00:00", "worse-rank"),
            ),
        )
        val hit = matcher.bests(12, "秋名／下り", board).single()
        assertEquals(1, hit.rank)
        assertEquals(183_000, hit.timeMs)
        assertEquals("winner", hit.titleId)
        assertEquals("FD3S", hit.carName)
        assertEquals("2026/12/21 10:00:00", hit.updatedAt)
    }

    @Test
    fun startupSharesOneCourseListRequestBetweenRankingsAndCrew() = runTest {
        val base = RecordedFetcher(sampleFiles())
        val calls = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        val fetcher = object : Fetcher {
            override suspend fun get(url: String): FetchResult {
                calls += url
                if (url.endsWith("/const.json")) gate.await()
                return base.get(url)
            }
        }
        val saved = SegaJson.encodeToString(
            TrackingSettings.serializer(),
            TrackingSettings(friends = listOf(Friend("Player1"))),
        )
        AppController(
            scope = backgroundScope,
            catalog = catalog,
            glossary = glossary,
            api = SegaApi(fetcher),
            garageRepository = FileGarageRepository(MemoryStore()),
            settingsStore = MemoryStore(),
            trackingStore = MemoryStore(saved),
            trackingResults = MemoryStore(),
            images = ImageRepository(RecordedFetcher(emptyMap())),
            options = LaunchOptions(tab = Tab.Crew),
        )
        repeat(3) {
            runCurrent()
            Snapshot.sendApplyNotifications()
            runCurrent()
        }
        assertEquals(1, calls.count { it.endsWith("/const.json") })
        gate.complete(Unit)
        repeat(4) {
            runCurrent()
            Snapshot.sendApplyNotifications()
            runCurrent()
        }
        assertEquals(1, calls.count { it.endsWith("/const.json") })
    }

    @Test
    fun startupSharesCourseListWhenCrewAcquiresFirst() = runTest {
        val base = RecordedFetcher(sampleFiles())
        val calls = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        val fetcher = object : Fetcher {
            override suspend fun get(url: String): FetchResult {
                calls += url
                if (url.endsWith("/const.json")) gate.await()
                return base.get(url)
            }
        }
        val api = SegaApi(fetcher)
        val saved = SegaJson.encodeToString(
            TrackingSettings.serializer(),
            TrackingSettings(friends = listOf(Friend("Player1"))),
        )
        profiles.text = saved
        val crew = TrackingController(this, api, profiles, MemoryStore()) { "2026-12-27" }
        crew.start()
        repeat(2) {
            runCurrent()
            Snapshot.sendApplyNotifications()
            runCurrent()
        }
        assertEquals(1, calls.count { it.endsWith("/const.json") })
        AppController(
            scope = backgroundScope,
            catalog = catalog,
            glossary = glossary,
            api = api,
            garageRepository = FileGarageRepository(MemoryStore()),
            settingsStore = MemoryStore(),
            trackingStore = MemoryStore(saved),
            trackingResults = MemoryStore(),
            images = ImageRepository(RecordedFetcher(emptyMap())),
            options = LaunchOptions(tab = Tab.Crew),
        )
        repeat(2) {
            runCurrent()
            Snapshot.sendApplyNotifications()
            runCurrent()
        }
        assertEquals(1, calls.count { it.endsWith("/const.json") })
        gate.complete(Unit)
        repeat(8) {
            runCurrent()
            Snapshot.sendApplyNotifications()
            runCurrent()
        }
        assertEquals(1, calls.count { it.endsWith("/const.json") })
    }

    @Test
    fun startupSharesCourseListFailure() = runTest {
        val calls = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        val fetcher = object : Fetcher {
            override suspend fun get(url: String): FetchResult {
                calls += url
                if (url.endsWith("/const.json")) {
                    gate.await()
                    return FetchResult(503, ByteArray(0))
                }
                return FetchResult(404, ByteArray(0))
            }
        }
        val saved = SegaJson.encodeToString(
            TrackingSettings.serializer(),
            TrackingSettings(friends = listOf(Friend("Player1"))),
        )
        val app = AppController(
            scope = backgroundScope,
            catalog = catalog,
            glossary = glossary,
            api = SegaApi(fetcher),
            garageRepository = FileGarageRepository(MemoryStore()),
            settingsStore = MemoryStore(),
            trackingStore = MemoryStore(saved),
            trackingResults = MemoryStore(),
            images = ImageRepository(RecordedFetcher(emptyMap())),
            options = LaunchOptions(tab = Tab.Crew),
        )
        repeat(3) {
            runCurrent()
            Snapshot.sendApplyNotifications()
            runCurrent()
        }
        assertEquals(1, calls.count { it.endsWith("/const.json") })
        gate.complete(Unit)
        repeat(6) {
            runCurrent()
            Snapshot.sendApplyNotifications()
            runCurrent()
        }
        assertEquals(1, calls.count { it.endsWith("/const.json") })
        assertNotNull(app.tracking.problem)
        assertTrue(app.rankings.const is Loadable.Failed)
    }

    @Test
    fun cancellingTheRankingsBoardLoadStillLetsCrewFinish() = runTest {
        val base = RecordedFetcher(sampleFiles())
        val gate = CompletableDeferred<Unit>()
        var board12Calls = 0
        val fetcher = object : Fetcher {
            override suspend fun get(url: String): FetchResult {
                if (url.endsWith("ta_course-12_area-all_car-all.json")) {
                    board12Calls++
                    gate.await()
                }
                return base.get(url)
            }
        }
        val results = MemoryStore()
        val app = AppController(
            scope = backgroundScope,
            catalog = catalog,
            glossary = glossary,
            api = SegaApi(fetcher),
            garageRepository = FileGarageRepository(MemoryStore()),
            settingsStore = MemoryStore(),
            trackingStore = MemoryStore(),
            trackingResults = results,
            images = ImageRepository(RecordedFetcher(emptyMap())),
            options = LaunchOptions(tab = Tab.Rankings),
        )
        fun settle(rounds: Int = 3) {
            repeat(rounds) {
                runCurrent()
                Snapshot.sendApplyNotifications()
                runCurrent()
            }
        }
        settle(6)
        assertTrue(app.rankings.const is Loadable.Ready)
        app.showCourseBoard(12)
        settle()
        assertEquals(1, board12Calls)
        app.tracking.addFriend(Friend("Player1"))
        settle(80)
        assertNull(app.tracking.lastScanAt)
        app.showCourseBoard(0)
        settle(10)
        assertEquals(2, board12Calls)
        gate.complete(Unit)
        settle(120)
        assertNotNull(app.tracking.lastScanAt)
        assertTrue(app.tracking.hits.isNotEmpty())
        assertTrue(results.writes >= 1)
    }

    @Test
    fun forcedReloadFetchesWhenTheSharedLoadCameFromDisk() = runTest {
        val diskGate = CompletableDeferred<Unit>()
        val diskBytes = """{"calcDate":"1999/01/01","records":[]}""".encodeToByteArray()
        val disk = object : BlobStore {
            override suspend fun read(key: String): StoredBlob {
                diskGate.await()
                return StoredBlob(diskBytes, 1_800_000_000_000L)
            }

            override suspend fun write(key: String, bytes: ByteArray, savedAtMs: Long) = Unit
            override suspend fun delete(key: String) = Unit
            override suspend fun keys(): List<String> = emptyList()
        }
        val recorded = RecordedFetcher(sampleFiles())
        val api = SegaApi(recorded, disk = disk, now = { 1_800_000_000_000L })
        val query = RankingQuery.TimeAttack(12, null, null)
        val slow = async { api.board(query, refresh = false) }
        runCurrent()
        val forced = async { api.board(query, refresh = true) }
        runCurrent()
        diskGate.complete(Unit)
        val cached = slow.await()
        val fresh = forced.await()
        assertEquals("1999/01/01", cached.calcDate)
        assertEquals("2026/12/20 22:25:03", fresh.calcDate)
        assertEquals(1, recorded.requests.count { it.endsWith("ta_course-12_area-all_car-all.json") })
    }

    @Test
    fun uncachedCoursesReadTheDiskOnce() = runTest {
        var reads = 0
        val disk = object : BlobStore {
            override suspend fun read(key: String): StoredBlob? {
                reads++
                return null
            }

            override suspend fun write(key: String, bytes: ByteArray, savedAtMs: Long) = Unit
            override suspend fun delete(key: String) = Unit
            override suspend fun keys(): List<String> = emptyList()
        }
        val api = SegaApi(RecordedFetcher(sampleFiles()), disk = disk)
        api.const()
        assertEquals(1, reads)
    }

    @Test
    fun trackingFindsSavedDriversOnPublicBoards() = runTest {
        val crew = open()
        crew.addFriend(Friend("Player1"))
        advanceUntilIdle()
        assertEquals(listOf(12), crew.courseIds)
        assertEquals(185_045, crew.hits.single().timeMs)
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
