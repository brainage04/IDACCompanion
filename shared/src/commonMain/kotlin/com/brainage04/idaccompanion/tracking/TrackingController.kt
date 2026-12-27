package com.brainage04.idaccompanion.tracking

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.brainage04.idaccompanion.domain.ConstData
import com.brainage04.idaccompanion.platform.TextStore
import com.brainage04.idaccompanion.platform.todayIso
import com.brainage04.idaccompanion.sega.RankingQuery
import com.brainage04.idaccompanion.sega.SegaApi
import com.brainage04.idaccompanion.sega.SegaException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

private const val MAX_REQUESTS = 4

data class Progress(val done: Int, val total: Int)

class TrackingController(
    private val scope: CoroutineScope,
    private val api: SegaApi,
    private val profiles: TextStore,
    private val results: TextStore,
    private val today: () -> String = ::todayIso,
) {
    var settings by mutableStateOf(TrackingSettings())
        private set
    var loaded by mutableStateOf(false)
        private set
    var scanning by mutableStateOf(false)
        private set
    var progress by mutableStateOf(Progress(0, 0))
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    var courses by mutableStateOf<ConstData?>(null)
        private set
    private var scan by mutableStateOf<Scan?>(null)
    private val edits = Mutex()
    private var pendingEdits by mutableStateOf(0)
    val canEdit get() = loaded && pendingEdits == 0
    val canRefresh get() = loaded && !scanning && pendingEdits == 0 && hasDrivers && retryEdit == null
    private var retryEdit: (TrackingSettings.() -> TrackingSettings)? = null
    val lastScanAt get() = scan?.scannedAt
    val hits get() = scan?.hits.orEmpty()
    val hasDrivers get() = settings.me.name.isNotBlank() || settings.friends.isNotEmpty()
    private val byCourse by derivedStateOf { hits.groupBy { it.courseId } }
    val courseIds by derivedStateOf {
        byCourse.keys.sortedByDescending { id -> byCourse.getValue(id).any { it.driverId == ME } }
    }

    internal fun friendComparison(courseId: Int): List<Comparison> {
        val times = byCourse[courseId].orEmpty().associateBy { it.driverId }
        val own = times[ME]?.timeMs
        return settings.drivers().map { driver ->
            val hit = times[driver.id]
            val gap = if (driver.id != ME && hit != null && own != null) hit.timeMs - own else null
            Comparison(driver, hit, gap)
        }
    }

    fun start() {
        problem = null
        scope.launch {
            attempt("Could not read your saved drivers.") {
                settings = profiles.read()?.let { Json.decodeFromString(TrackingSettings.serializer(), it) } ?: TrackingSettings()
                attempt("Could not read your saved times.") {
                    val saved = results.read()?.let { Json.decodeFromString(Scan.serializer(), it) }
                    // Friend IDs are positions in the roster that was scanned, not the current list.
                    scan = saved?.takeIf { it.settings == settings }
                    loaded = true
                }
            }
            if (loaded && hasDrivers) refresh()
        }
    }

    fun setMe(profile: DriverProfile) = edit { copy(me = profile) }
    fun addFriend(friend: Friend) = edit { copy(friends = friends + friend) }
    fun updateFriend(index: Int, friend: Friend) = edit { copy(friends = friends.toMutableList().apply { set(index, friend) }) }
    fun removeFriend(index: Int) = edit { copy(friends = friends.toMutableList().apply { removeAt(index) }) }

    private fun edit(change: TrackingSettings.() -> TrackingSettings) {
        if (!loaded) return
        pendingEdits++
        scope.launch {
            var saved = false
            try {
                edits.withLock {
                    val next = settings.change()
                    if (next == settings) return@withLock
                    problem = null
                    retryEdit = change
                    attempt("Could not save your drivers.") {
                        profiles.write(Json.encodeToString(TrackingSettings.serializer(), next))
                        settings = next
                        scan = null
                        retryEdit = null
                        saved = true
                    }
                }
            } finally {
                pendingEdits--
                if (saved && pendingEdits == 0 && hasDrivers && !scanning) refresh()
            }
        }
    }

    fun retry() {
        val change = retryEdit
        if (change != null) edit(change) else refresh()
    }

    fun refresh() {
        if (!canRefresh) return
        scanning = true
        problem = null
        progress = Progress(0, 0)
        val roster = settings
        scope.launch {
            try {
                val data = attempt("Could not load SEGA’s course list.", preserveEdit = true) { api.const() } ?: return@launch
                courses = data
                val found = attempt("Could not load SEGA’s leaderboards.", preserveEdit = true) { scanBoards(data, roster) } ?: return@launch
                if (roster != settings) return@launch
                val completed = Scan(roster, today(), found)
                attempt("Could not save your times.", preserveEdit = true) {
                    results.write(Json.encodeToString(Scan.serializer(), completed))
                    scan = completed
                }
            } finally {
                scanning = false
                if (roster != settings) {
                    if (hasDrivers && pendingEdits == 0) refresh() else problem = null
                }
            }
        }
    }

    private suspend fun scanBoards(data: ConstData, roster: TrackingSettings): List<DriverHit> = coroutineScope {
        val ids = buildSet {
            for (location in data.locations) for (routes in location.routesByWeather.values) {
                for (route in routes) add(route.courseId)
            }
        }
        progress = Progress(0, ids.size)
        val matcher = DriverMatcher(roster)
        val found = mutableListOf<DriverHit>()
        for (batch in ids.chunked(MAX_REQUESTS)) {
            val boards = batch.map { id ->
                async {
                    val matches = try {
                        val courseName = data.json.course.firstOrNull { it.id == id }?.name.orEmpty()
                        matcher.bests(id, courseName, api.board(RankingQuery.TimeAttack(id, null, null)))
                    } catch (_: SegaException.NotFound) {
                        emptyList()
                    }
                    progress = progress.copy(done = progress.done + 1)
                    matches
                }
            }.awaitAll()
            for (matches in boards) found.addAll(matches)
        }
        found
    }

    private suspend inline fun <T> attempt(message: String, preserveEdit: Boolean = false, block: () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        if (!preserveEdit || retryEdit == null) problem = message
        null
    }
}
