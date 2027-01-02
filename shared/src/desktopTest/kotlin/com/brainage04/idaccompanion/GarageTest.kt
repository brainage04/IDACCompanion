@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.brainage04.idaccompanion

import com.brainage04.idaccompanion.app.GapState
import com.brainage04.idaccompanion.app.GarageController
import com.brainage04.idaccompanion.domain.GapMath
import com.brainage04.idaccompanion.garage.FileGarageRepository
import com.brainage04.idaccompanion.garage.GARAGE_FORMAT
import com.brainage04.idaccompanion.garage.Garage
import com.brainage04.idaccompanion.garage.GarageUnreadableException
import com.brainage04.idaccompanion.garage.Profile
import com.brainage04.idaccompanion.garage.UnlockCategory
import com.brainage04.idaccompanion.platform.TextStore
import com.brainage04.idaccompanion.platform.fileBlobStore
import com.brainage04.idaccompanion.platform.fileTextStore
import com.brainage04.idaccompanion.sega.SegaApi
import java.io.IOException
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

class GarageTest {
    @Test
    fun `one time is kept per course and car and a slower time never replaces it`() {
        val first = Garage().upsertBest(12, null, 150_000, "2026-12-01", "first")
        assertEquals(false, first.kept)
        val slower = first.garage.upsertBest(12, null, 150_001, "2026-12-02", "")
        assertTrue(slower.kept)
        assertEquals(first.garage, slower.garage)
        val equal = first.garage.upsertBest(12, null, 150_000, "2026-12-02", "")
        assertTrue(equal.kept)
        val faster = first.garage.upsertBest(12, null, 149_000, "2026-12-03", " better line ")
        assertEquals(false, faster.kept)
        assertEquals(1, faster.garage.bests.size)
        assertEquals(149_000, faster.garage.bests.single().timeMs)
        assertEquals("better line", faster.garage.bests.single().note)
        assertEquals(first.garage.bests.single().id, faster.garage.bests.single().id, "the entry keeps its id")
    }

    @Test
    fun `different cars on the same course are separate times`() {
        val garage = Garage()
            .upsertBest(12, null, 150_000, "d", "").garage
            .upsertBest(12, 65_536, 151_000, "d", "").garage
            .upsertBest(14, null, 160_000, "d", "").garage
        assertEquals(3, garage.bests.size)
        assertEquals(3, garage.bests.map { it.id }.toSet().size)
    }

    @Test
    fun `ids are never reused after a removal`() {
        var garage = Garage().addCar(0, "DH", "", "").addCar(1, "AR", "", "")
        val removed = garage.cars.first().id
        garage = garage.removeCar(removed).addCar(2, "HC", "", "")
        assertEquals(listOf(2L, 3L), garage.cars.map { it.id })
        assertTrue(garage.cars.none { it.id == removed })
    }

    @Test
    fun `unlock toggles flip and flip back`() {
        var garage = Garage().toggleStyle(65_536).toggleColor(0, 2)
        assertEquals(setOf(65_536), garage.unlockedStyles)
        assertEquals(setOf("0:2"), garage.unlockedColors)
        garage = garage.toggleStyle(65_536).toggleColor(0, 2)
        assertTrue(garage.unlockedStyles.isEmpty() && garage.unlockedColors.isEmpty())
        garage = garage.addCustomUnlock(UnlockCategory.Decor, "  Sticker  ")
        val id = garage.customUnlocks.single().id
        assertEquals("Sticker", garage.customUnlocks.single().title)
        assertEquals(true, garage.toggleCustomUnlock(id).customUnlocks.single().done)
        assertTrue(garage.removeCustomUnlock(id).customUnlocks.isEmpty())
    }

    @Test
    fun `the garage survives a save and a load`() = runTest {
        val store = MemoryStore()
        val repository = FileGarageRepository(store)
        assertEquals(Garage(), repository.load())
        val saved = repository.update {
            it.withProfile(Profile("Player", "card 1234"))
                .addCar(0, "DH", "Tofu", "stock")
                .upsertBest(12, 0, 185_045, "2026-12-20", "").garage
                .toggleStyle(65_536)
        }
        assertEquals(1, store.writes)
        assertEquals(saved, FileGarageRepository(store).load(), "a second repository over the same text reads the same garage")
        assertTrue(store.text!!.contains("\"format\": $GARAGE_FORMAT"))
    }

    @Test
    fun `two activities updating the same garage keep both edits`() = runTest {
        val memory = MemoryStore()
        val release = CompletableDeferred<Unit>()
        val store = object : TextStore by memory {
            override suspend fun write(text: String) {
                release.await()
                memory.write(text)
            }
        }
        launch { FileGarageRepository(store).update { it.withProfile(Profile("Player")) } }
        runCurrent()
        launch { FileGarageRepository(store).update { it.addCar(0, "DH", "Tofu", "") } }
        runCurrent()
        release.complete(Unit)
        advanceUntilIdle()
        val saved = FileGarageRepository(memory).load()
        assertEquals("Player", saved.profile.playerName)
        assertEquals("Tofu", saved.cars.single().nickname)
    }

    @Test
    fun `a failed save leaves the previous profile visible and a reload restores editing`() = runTest {
        val memory = MemoryStore()
        FileGarageRepository(memory).update { it.withProfile(Profile("Player")) }
        var full = true
        val store = object : TextStore by memory {
            override suspend fun write(text: String) {
                if (full) throw IOException("disk full")
                memory.write(text)
            }
        }
        val controller = GarageController(this, FileGarageRepository(store), SegaApi(RecordedFetcher(emptyMap())))
        controller.start()
        advanceUntilIdle()
        controller.setProfile(Profile("New"))
        advanceUntilIdle()
        assertTrue(controller.problem.orEmpty().contains("disk full"))
        assertEquals("Player", controller.garage.profile.playerName)
        assertEquals("Player", FileGarageRepository(memory).load().profile.playerName)
        full = false
        controller.reload()
        advanceUntilIdle()
        assertNull(controller.problem)
        controller.setProfile(Profile("New"))
        advanceUntilIdle()
        assertEquals("New", FileGarageRepository(memory).load().profile.playerName)
    }

    @Test
    fun `garage cancellation is not reported as a storage error`() = runTest {
        val cancelled = object : TextStore by MemoryStore() {
            override suspend fun read(): String? = throw CancellationException("closed")
        }
        assertFailsWith<CancellationException> { FileGarageRepository(cancelled).load() }
    }

    @Test
    fun `atomic saves never borrow another file as scratch and unreadable paths are not empty garages`() = runTest {
        val dir = Files.createTempDirectory("garage-io").toFile()
        try {
            val scratch = dir.resolve("garage.json.tmp").apply { writeText("other writer") }
            val text = fileTextStore(dir.path, "garage.json")
            text.write("first")
            assertEquals("other writer", scratch.readText())
            val blobs = fileBlobStore(dir.path)
            blobs.write("garage.json", "second".encodeToByteArray(), 1L)
            assertEquals("other writer", scratch.readText())
            assertEquals("second", text.read())
            val blocked = dir.resolve("blocked").apply { mkdir() }
            val repository = FileGarageRepository(fileTextStore(dir.path, blocked.name))
            assertFailsWith<GarageUnreadableException> { repository.load() }
            assertFailsWith<IOException> { fileTextStore(dir.path, blocked.name).write("data") }
            assertEquals(setOf("garage.json", "garage.json.tmp", "blocked"), dir.list()!!.toSet())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun oldBestLoadsAndFasterScanKeepsItsFields() = runTest {
        val store = MemoryStore("""{"format":1,"nextId":2,"bests":[{"id":1,"courseId":12,"timeMs":210000,"recordedOn":"2026-12-01"}]}""")
        val controller = GarageController(this, FileGarageRepository(store), SegaApi(RecordedFetcher(sampleFiles())))
        controller.start()
        advanceUntilIdle()
        val old = controller.garage.bests.single()
        assertEquals(emptyList(), old.sectionSplitsMs)
        assertEquals("", old.grade)
        assertEquals("", old.driverName)
        val splits = listOf(62_123, 125_456)
        assertNull(controller.addBest(12, null, "3:21.558", "Scanned photo", splits, "E5", "セガ2"))
        advanceUntilIdle()
        assertIs<GapState.Ready>(controller.gaps.getValue(old.id))
        assertEquals("A time at least this fast is already saved for this course and car.",
            controller.addBest(12, null, "3:22.000", "Scanned photo", emptyList(), "B6", "Other"))
        advanceUntilIdle()
        val saved = FileGarageRepository(store).load().bests.single()
        assertEquals(old.id, saved.id)
        assertEquals(201_558, saved.timeMs)
        assertEquals("Scanned photo", saved.note)
        assertEquals(splits, saved.sectionSplitsMs)
        assertEquals("E5", saved.grade)
        assertEquals("セガ2", saved.driverName)
    }

    @Test
    fun `a garage file that cannot be read is reported and never overwritten`() = runTest {
        val broken = MemoryStore("{ not json")
        val repository = FileGarageRepository(broken)
        assertFailsWith<GarageUnreadableException> { repository.load() }
        assertFailsWith<GarageUnreadableException> { repository.update { it.addCar(0, "DH", "", "") } }
        assertEquals("{ not json", broken.text)
        assertEquals(0, broken.writes)
        val future = MemoryStore("""{"format":${GARAGE_FORMAT + 1}}""")
        assertFailsWith<GarageUnreadableException> { FileGarageRepository(future).load() }
        assertEquals(0, future.writes)
    }

    @Test
    fun `an unknown key written by a newer app is ignored on read`() = runTest {
        val store = MemoryStore("""{"format":1,"nextId":5,"somethingNew":true,"profile":{"playerName":"A"}}""")
        val garage = FileGarageRepository(store).load()
        assertEquals("A", garage.profile.playerName)
        assertEquals(5, garage.nextId)
    }

    @Test
    fun unchangedOfflineReloadKeepsReadyGapsWithoutRefreshing() = runTest {
        val fetcher = SwitchFetcher(RecordedFetcher(sampleFiles()))
        var nowMs = 1_000_000L
        val api = SegaApi(fetcher, now = { nowMs })
        val controller = GarageController(this, FileGarageRepository(MemoryStore()), api)
        controller.start()
        advanceUntilIdle()
        assertNull(controller.addBest(12, null, "3:06.000", ""))
        advanceUntilIdle()
        val bestId = controller.garage.bests.single().id
        assertIs<GapState.Ready>(controller.gaps[bestId])
        fetcher.online = false
        nowMs += 10 * 60 * 1000L
        controller.reload()
        advanceUntilIdle()
        assertIs<GapState.Ready>(controller.gaps[bestId])
    }

    @Test
    fun `saving a time computes its gap against the live board`() = runTest {
        val controller = GarageController(this, FileGarageRepository(MemoryStore()), SegaApi(RecordedFetcher(sampleFiles())))
        controller.start()
        advanceUntilIdle()
        assertTrue(controller.loaded)
        assertEquals("Enter the time as m:ss.mmm, for example 2:23.010.", controller.addBest(12, null, "fast", ""))
        assertNull(controller.addBest(12, null, "3:06.000", "line one"))
        advanceUntilIdle()
        val best = controller.garage.bests.single()
        assertEquals(186_000, best.timeMs)
        val state = assertIs<GapState.Ready>(controller.gaps.getValue(best.id))
        val board = SegaApi(RecordedFetcher(sampleFiles())).board(com.brainage04.idaccompanion.sega.RankingQuery.TimeAttack(12, null, null))
        assertEquals(GapMath.compute(186_000, board.timesMs), state.gap)
        assertEquals(186_000 - 185_045, state.gap.toWorldRecordMs)
        assertEquals("2026/12/20 22:25:03", state.calcDate)
        assertNotEquals(null, state.gap.toTopCutoffMs, "the fixture has 120 records, so a top 100 cutoff exists")
        assertEquals("A time at least this fast is already saved for this course and car.", controller.addBest(12, null, "3:06.500", ""))
    }

    @Test
    fun `a time on a board SEGA does not publish reports it instead of failing`() = runTest {
        val controller = GarageController(this, FileGarageRepository(MemoryStore()), SegaApi(RecordedFetcher(sampleFiles())))
        controller.start()
        advanceUntilIdle()
        assertNull(controller.addBest(14, null, "3:00.000", ""))
        advanceUntilIdle()
        val state = assertIs<GapState.Unavailable>(controller.gaps.getValue(controller.garage.bests.single().id))
        assertEquals("SEGA has no leaderboard for this combination.", state.message)
    }

    @Test
    fun `an unreadable garage blocks edits`() = runTest {
        val store = MemoryStore("nope")
        val controller = GarageController(this, FileGarageRepository(store), SegaApi(RecordedFetcher(sampleFiles())))
        controller.start()
        advanceUntilIdle()
        assertTrue(controller.problem!!.startsWith("The garage file is not valid"))
        controller.addCar(0, "DH", "", "")
        advanceUntilIdle()
        assertEquals("nope", store.text)
    }
}
