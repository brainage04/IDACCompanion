@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.brainage04.idaccompanion

import com.brainage04.idaccompanion.app.BoardLoader
import com.brainage04.idaccompanion.app.LaunchOptions
import com.brainage04.idaccompanion.app.Loadable
import com.brainage04.idaccompanion.app.RankingsController
import com.brainage04.idaccompanion.platform.BlobStore
import com.brainage04.idaccompanion.platform.StoredBlob
import com.brainage04.idaccompanion.sega.RankingQuery
import com.brainage04.idaccompanion.sega.SegaApi
import com.brainage04.idaccompanion.sega.SegaException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

class BoardCacheTest {
    private val akina = RankingQuery.TimeAttack(12, null, null)
    private val boardJson = fixture("ta_course-12_area-all_car-all.json")
    private val boardFile = "timeTrial/ta_course-12_area-all_car-all.json"

    private fun api(fetcher: RecordedFetcher, disk: MemoryBlobStore?, clock: FakeClock) = SegaApi(fetcher, disk = disk, now = { clock.nowMs })

    @Test
    fun `a board fetched once is answered from memory without suspending`() = runTest {
        val fetcher = RecordedFetcher(sampleFiles())
        val api = api(fetcher, null, FakeClock())
        assertNull(api.peekBoard(akina))
        api.board(akina)
        assertTrue(api.peekBoard(akina)!!.fresh)
        assertEquals(1, fetcher.requests.size)
    }

    @Test
    fun `a board saved to disk survives a restart and is not fetched again while fresh`() = runTest {
        val disk = MemoryBlobStore()
        val clock = FakeClock()
        val first = RecordedFetcher(sampleFiles())
        api(first, disk, clock).board(akina)
        assertEquals(boardJson, disk.files.getValue(boardFile).bytes.decodeToString())

        clock.advance(1.minutes.inWholeMilliseconds)
        val second = RecordedFetcher(sampleFiles())
        val restarted = api(second, disk, clock)
        assertNull(restarted.peekBoard(akina), "a new process starts with an empty memory")
        val cached = assertNotNull(restarted.cachedBoard(akina))
        assertTrue(cached.fresh)
        restarted.board(akina)
        assertTrue(second.requests.isEmpty(), "a fresh saved copy is the answer")
    }

    @Test
    fun `a slow disk read cannot undo a forced network refresh`() = runTest {
        val files = MemoryBlobStore()
        val clock = FakeClock()
        files.files[boardFile] = StoredBlob(boardJson.encodeToByteArray(), clock.nowMs - 1.days.inWholeMilliseconds)
        val release = CompletableDeferred<Unit>()
        val disk = object : BlobStore by files {
            override suspend fun read(key: String): StoredBlob? {
                val snapshot = files.read(key)
                release.await()
                return snapshot
            }
        }
        val fetcher = RecordedFetcher(sampleFiles())
        val api = SegaApi(fetcher, disk = disk, now = { clock.nowMs })
        val pending = async { api.cachedBoard(akina) }
        runCurrent()
        api.board(akina, refresh = true)
        release.complete(Unit)
        assertEquals(clock.nowMs, pending.await()?.savedAtMs)
        assertTrue(assertNotNull(api.peekBoard(akina)).fresh)
        api.board(akina)
        assertEquals(1, fetcher.requests.size)
    }

    @Test
    fun `a stale saved board is served first and the loader refreshes it behind the screen`() = runTest {
        val disk = MemoryBlobStore()
        val clock = FakeClock()
        api(RecordedFetcher(sampleFiles()), disk, clock).board(akina)
        clock.advance(1.days.inWholeMilliseconds)

        val fetcher = GatedFetcher(RecordedFetcher(sampleFiles()))
        val loader = BoardLoader(this, SegaApi(fetcher, disk = disk, now = { clock.nowMs }))
        loader.show(akina)
        assertIs<Loadable.Loading>(loader.board, "nothing is in memory yet, so the disk read is still pending")
        runCurrent()
        assertIs<Loadable.Ready<*>>(loader.board, "the stale copy is on screen while SEGA has not answered")
        assertTrue(loader.refreshing)
        fetcher.gate.complete(Unit)
        advanceUntilIdle()
        assertFalse(loader.refreshing)
        assertEquals(clock.nowMs, disk.files.getValue(boardFile).savedAtMs, "the refreshed copy replaced the saved one")
    }

    @Test
    fun `tapping back to a board already seen shows it on the same frame`() = runTest {
        val loader = BoardLoader(this, api(RecordedFetcher(sampleFiles()), MemoryBlobStore(), FakeClock()))
        loader.show(akina)
        advanceUntilIdle()
        loader.show(RankingQuery.TimeAttack(14, null, null))
        advanceUntilIdle()
        loader.show(akina)
        assertIs<Loadable.Ready<*>>(loader.board, "no Loading state in between")
        assertFalse(loader.refreshing)
    }

    @Test
    fun `a failed refresh keeps the saved board and reports why`() = runTest {
        val disk = MemoryBlobStore()
        val clock = FakeClock()
        api(RecordedFetcher(sampleFiles()), disk, clock).board(akina)
        clock.advance(1.days.inWholeMilliseconds)
        val loader = BoardLoader(this, api(RecordedFetcher(emptyMap()), disk, clock))
        loader.show(akina)
        advanceUntilIdle()
        assertIs<Loadable.Ready<*>>(loader.board)
        assertEquals("SEGA has no leaderboard for this combination.", loader.refreshFailure)
        assertFalse(loader.refreshing)
    }

    @Test
    fun `a saved board older than the stale limit is ignored`() = runTest {
        val disk = MemoryBlobStore()
        val clock = FakeClock()
        disk.files[boardFile] = StoredBlob(boardJson.encodeToByteArray(), clock.nowMs - 30.days.inWholeMilliseconds)
        assertNull(api(RecordedFetcher(emptyMap()), disk, clock).cachedBoard(akina))
    }

    @Test
    fun `a corrupt saved board counts as absent and is replaced from SEGA`() = runTest {
        val disk = MemoryBlobStore()
        val clock = FakeClock()
        disk.files[boardFile] = StoredBlob("not json".encodeToByteArray(), clock.nowMs)
        val fetcher = RecordedFetcher(sampleFiles())
        val api = api(fetcher, disk, clock)
        assertNull(api.cachedBoard(akina))
        api.board(akina)
        assertEquals(boardJson, disk.files.getValue(boardFile).bytes.decodeToString())
    }

    private suspend fun TestScope.started(files: Map<String, String> = sampleFiles(), fetcher: RecordedFetcher = RecordedFetcher(files)): Pair<RankingsController, RecordedFetcher> {
        val controller = RankingsController(this, SegaApi(fetcher))
        controller.start(LaunchOptions())
        advanceUntilIdle()
        return controller to fetcher
    }

    @Test
    fun `loading a course also prefetches every weather and route of its location`() = runTest {
        val (r, fetcher) = started()
        r.load()
        advanceUntilIdle()
        val wanted = listOf(12, 14, 48, 50, 92, 94).map { "timeTrial/ta_course-${it}_area-all_car-all.json" }
        wanted.forEach { file -> assertTrue(fetcher.requests.any { it.endsWith(file) }, "prefetched $file") }
        assertIs<Loadable.Ready<*>>(r.board, "siblings that SEGA has no file for do not touch the board on screen")
    }

    @Test
    fun `a prefetched sibling is on screen without a request when its chip is tapped`() = runTest {
        val files = sampleFiles() + mapOf("timeTrial/ta_course-14_area-all_car-all.json" to boardJson)
        val (r, fetcher) = started(files)
        r.load()
        advanceUntilIdle()
        val before = fetcher.requests.size
        r.selectRoute(14)
        r.load()
        assertIs<Loadable.Ready<*>>(r.board, "ready on the same frame")
        advanceUntilIdle()
        assertEquals(before, fetcher.requests.size, "no new request: the board came from the prefetch")
    }

    @Test
    fun `reload fetches the board on screen again even when a fresh copy is saved`() = runTest {
        val (r, fetcher) = started()
        r.load()
        advanceUntilIdle()
        val akinaRequests = { fetcher.requests.count { it.endsWith("ta_course-12_area-all_car-all.json") } }
        assertEquals(1, akinaRequests())
        r.reload()
        r.load()
        advanceUntilIdle()
        assertEquals(2, akinaRequests())
    }

    @Test
    fun `a failed reload keeps the board on screen and reports why`() = runTest {
        val fetcher = SwitchFetcher(RecordedFetcher(sampleFiles()))
        val loader = BoardLoader(this, SegaApi(fetcher))
        loader.show(akina)
        advanceUntilIdle()
        fetcher.online = false
        loader.show(akina, force = true)
        assertIs<Loadable.Ready<*>>(loader.board)
        assertTrue(loader.refreshing)
        advanceUntilIdle()
        assertIs<Loadable.Ready<*>>(loader.board)
        assertNotNull(loader.refreshFailure)
        assertFalse(loader.refreshing)
    }

    @Test
    fun `a board SEGA has no file for is asked for again only by a reload`() = runTest {
        val fetcher = RecordedFetcher(emptyMap())
        val loader = BoardLoader(this, api(fetcher, null, FakeClock()))
        repeat(2) {
            loader.show(akina)
            advanceUntilIdle()
            assertIs<Loadable.Failed>(loader.board)
        }
        assertEquals(1, fetcher.requests.size)
        loader.show(akina, force = true)
        advanceUntilIdle()
        assertEquals(2, fetcher.requests.size)
    }

    @Test
    fun `a saved const with a course the app cannot name counts as absent`() = runTest {
        val disk = MemoryBlobStore()
        val clock = FakeClock()
        val unnamed = constJsonText.replace(constJson.course.first().name, "?")
        disk.files["const.json"] = StoredBlob(unnamed.encodeToByteArray(), clock.nowMs)
        val r = RankingsController(this, api(RecordedFetcher(emptyMap()), disk, clock))
        r.start(LaunchOptions())
        advanceUntilIdle()
        assertIs<Loadable.Failed>(r.const)
        val online = RankingsController(this, api(RecordedFetcher(sampleFiles()), disk, clock))
        online.start(LaunchOptions())
        advanceUntilIdle()
        assertIs<Loadable.Ready<*>>(online.const)
    }

    @Test
    fun `a refresh the app cannot use leaves the saved const alone`() = runTest {
        val disk = MemoryBlobStore()
        val clock = FakeClock()
        api(RecordedFetcher(sampleFiles()), disk, clock).const()
        val unnamed = constJsonText.replace(constJson.course.first().name, "?")
        assertFailsWith<SegaException.BadData> { api(RecordedFetcher(mapOf("/const.json" to unnamed)), disk, clock).const(refresh = true) }
        val offline = RankingsController(this, api(RecordedFetcher(emptyMap()), disk, clock))
        offline.start(LaunchOptions())
        advanceUntilIdle()
        assertIs<Loadable.Ready<*>>(offline.const)
    }

    @Test
    fun `the saved const is shown at once and refreshed when stale`() = runTest {
        val disk = MemoryBlobStore()
        val clock = FakeClock()
        api(RecordedFetcher(sampleFiles()), disk, clock).const()
        clock.advance(1.days.inWholeMilliseconds)
        val fetcher = RecordedFetcher(emptyMap())
        val r = RankingsController(this, api(fetcher, disk, clock))
        r.start(LaunchOptions())
        runCurrent()
        assertIs<Loadable.Ready<*>>(r.const, "SEGA is unreachable, and the saved const is on screen")
        assertEquals(12, r.courseId)
    }
}
