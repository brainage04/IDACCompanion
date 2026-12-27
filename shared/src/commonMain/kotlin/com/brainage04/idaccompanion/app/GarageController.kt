package com.brainage04.idaccompanion.app

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.brainage04.idaccompanion.domain.Gap
import com.brainage04.idaccompanion.domain.GapMath
import com.brainage04.idaccompanion.domain.LapTime
import com.brainage04.idaccompanion.garage.Garage
import com.brainage04.idaccompanion.garage.GarageRepository
import com.brainage04.idaccompanion.garage.GarageUnreadableException
import com.brainage04.idaccompanion.garage.Profile
import com.brainage04.idaccompanion.garage.UnlockCategory
import com.brainage04.idaccompanion.platform.todayIso
import com.brainage04.idaccompanion.sega.RankingQuery
import com.brainage04.idaccompanion.sega.SegaApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

sealed interface GapState {
    data object Loading : GapState

    @Immutable
    data class Ready(val gap: Gap, val calcDate: String) : GapState

    @Immutable
    data class Unavailable(val message: String) : GapState
}

class GarageController(
    private val scope: CoroutineScope,
    private val repository: GarageRepository,
    private val api: SegaApi,
) {
    var garage by mutableStateOf(Garage())
        private set

    /** Set when the garage file exists but cannot be read; edits are refused so the file is never overwritten. */
    var problem by mutableStateOf<String?>(null)
        private set
    var loaded by mutableStateOf(false)
        private set
    var gaps by mutableStateOf<Map<Long, GapState>>(emptyMap())
        private set

    /** The open Garage section. It is part of the browser-style history. */
    var section by mutableStateOf(GarageSection.Times)

    private var gapJob: Job? = null

    fun start() {
        scope.launch {
            try {
                garage = repository.load()
            } catch (e: GarageUnreadableException) {
                problem = e.message
            }
            loaded = true
            refreshGaps()
        }
    }

    /** Re-reads the garage file, for when another activity instance saved a newer best. */
    fun reload() {
        if (!loaded) return
        scope.launch {
            val changed = try {
                val loaded = repository.load()
                val differs = loaded != garage
                garage = loaded
                problem = null
                differs
            } catch (e: GarageUnreadableException) {
                problem = e.message
                true
            }
            if (changed) refreshGaps()
        }
    }

    fun setProfile(profile: Profile) = mutate { it.withProfile(profile) }

    fun addCar(carId: Int, styleClass: String, nickname: String, notes: String) = mutate { it.addCar(carId, styleClass, nickname, notes) }

    fun removeCar(id: Long) = mutate { it.removeCar(id) }

    /** Returns an error message for the form, or null when the time was accepted. */
    fun addBest(
        courseId: Int,
        styleId: Int?,
        timeText: String,
        note: String,
        sectionSplitsMs: List<Int> = emptyList(),
        grade: String = "",
        driverName: String = "",
    ): String? {
        val timeMs = LapTime.parse(timeText) ?: return "Enter the time as m:ss.mmm, for example 2:23.010."
        val date = todayIso()
        fun update(current: Garage) = current.upsertBest(courseId, styleId, timeMs, date, note, sectionSplitsMs, grade, driverName)
        if (update(garage).kept) return "A time at least this fast is already saved for this course and car."
        mutate(then = ::refreshGaps) { update(it).garage }
        return null
    }

    fun removeBest(id: Long) = mutate { it.removeBest(id) }

    fun toggleStyle(styleId: Int) = mutate { it.toggleStyle(styleId) }

    fun toggleColor(carId: Int, colorIndex: Int) = mutate { it.toggleColor(carId, colorIndex) }

    fun addCustomUnlock(category: UnlockCategory, title: String) = mutate { it.addCustomUnlock(category, title) }

    fun toggleCustomUnlock(id: Long) = mutate { it.toggleCustomUnlock(id) }

    fun removeCustomUnlock(id: Long) = mutate { it.removeCustomUnlock(id) }

    /** Fetches the all-cars or per-car board for every saved time and recomputes the gaps. */
    fun refreshGaps() {
        gapJob?.cancel()
        val bests = garage.bests
        gaps = bests.associate { it.id to GapState.Loading }
        gapJob = scope.launch {
            for (best in bests) {
                val query = RankingQuery.TimeAttack(best.courseId, areaId = null, styleId = best.styleId)
                gaps = gaps + (best.id to try {
                    val board = api.board(query)
                    GapMath.compute(best.timeMs, board.timesMs)
                        ?.let { GapState.Ready(it, board.calcDate) }
                        ?: GapState.Unavailable("The leaderboard is empty.")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    GapState.Unavailable(describe(e))
                })
            }
        }
    }

    private fun mutate(then: () -> Unit = {}, change: (Garage) -> Garage) {
        if (problem != null) return
        scope.launch {
            try {
                garage = repository.update(change)
                then()
            } catch (e: GarageUnreadableException) {
                problem = e.message
            }
        }
    }
}
