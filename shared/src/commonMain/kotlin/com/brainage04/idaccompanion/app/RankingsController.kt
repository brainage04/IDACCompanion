package com.brainage04.idaccompanion.app

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.brainage04.idaccompanion.domain.ConstData
import com.brainage04.idaccompanion.domain.Weather
import com.brainage04.idaccompanion.sega.RankingBoard
import com.brainage04.idaccompanion.sega.RankingQuery
import com.brainage04.idaccompanion.sega.RankingRecord
import com.brainage04.idaccompanion.sega.SegaApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

enum class RankingMode(val label: String) { TimeAttack("Time attack"), Events("Events") }

/** SEGA's default course on its own ranking page: 秋名 downhill. */
private const val DEFAULT_COURSE_ID = 12

class RankingsController(private val scope: CoroutineScope, private val api: SegaApi) {
    var mode by mutableStateOf(RankingMode.TimeAttack)
    var const: Loadable<ConstData> by mutableStateOf(Loadable.Loading)
        private set
    val loader = BoardLoader(scope, api)
    val board: Loadable<RankingBoard> get() = loader.board

    var courseId by mutableStateOf<Int?>(null)
        private set
    var areaId by mutableStateOf<Int?>(null)
        private set
    var carId by mutableStateOf<Int?>(null)
        private set
    var styleId by mutableStateOf<Int?>(null)
        private set
    private var classFilter by mutableStateOf<String?>(null)

    var seasonId by mutableStateOf<Int?>(null)
        private set
    var eventType by mutableStateOf<String?>(null)
        private set
    var eventId by mutableStateOf<Int?>(null)
        private set

    var search by mutableStateOf("")
    private var reloadTick by mutableIntStateOf(0)
    private var forceNext = false

    private val data: ConstData? get() = (const as? Loadable.Ready)?.value

    /** The class highlighted in the filter: the selected car's style, or the client-side class filter. */
    val activeClass: String? by derivedStateOf {
        val style = styleId
        if (style != null) data?.json?.style?.firstOrNull { it.id == style }?.routeClass else classFilter
    }

    /** The board to show, or null while the filters are not ready. Changing it makes the UI call [load]. */
    val query: RankingQuery? by derivedStateOf {
        if (data == null) return@derivedStateOf null
        when (mode) {
            RankingMode.TimeAttack -> courseId?.let { RankingQuery.TimeAttack(it, areaId, styleId) }
            RankingMode.Events -> {
                val id = eventId
                val type = eventType
                if (id != null && type != null) RankingQuery.Event(id, type) else null
            }
        }
    }

    /** Key that changes when [query] changes or a reload is requested. */
    val loadKey: Pair<RankingQuery?, Int> get() = query to reloadTick

    fun start(options: LaunchOptions) {
        options.rankingsCourseId?.let { courseId = it }
        options.rankingsCarId?.let { selectCar(it, options.rankingsClass) }
        if (options.rankingsEvents) mode = RankingMode.Events
        loadConst()
    }

    /** Shows the saved `const.json` at once when there is one and refreshes it behind the screen. */
    fun loadConst() {
        const = Loadable.Loading
        scope.launch {
            val saved = api.cachedConst()
            if (saved != null) {
                const = Loadable.Ready(saved.value)
                restore(navState())
            }
            if (saved == null || !saved.fresh) {
                try {
                    val fresh = api.const(refresh = true)
                    if (saved == null || fresh.json != saved.value.json) const = Loadable.Ready(fresh)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (saved == null) const = Loadable.Failed(describe(e))
                }
            }
            restore(navState())
        }
    }

    fun load() {
        val q = query ?: return
        val force = forceNext
        forceNext = false
        loader.show(q, force, siblingQueries(q))
    }

    /** Reloads the board on screen from SEGA even when a fresh copy is saved. */
    fun reload() {
        if (const is Loadable.Failed) loadConst()
        forceNext = true
        reloadTick++
    }

    /**
     * The boards one tap away: every weather and route of the selected course's location, with the same area and car.
     * Event boards have no siblings.
     */
    private fun siblingQueries(q: RankingQuery): List<RankingQuery> =
        if (q is RankingQuery.TimeAttack) courseSiblings(q.courseId, q.areaId, q.styleId) else emptyList()

    /** The boards of every weather and route of [courseId]'s location, with the same area and style. Empty until the const loads. */
    fun courseSiblings(courseId: Int, areaId: Int?, styleId: Int?): List<RankingQuery> {
        val location = data?.route(courseId)?.first ?: return emptyList()
        return location.routesByWeather.values.flatten().map { RankingQuery.TimeAttack(it.courseId, areaId, styleId) }
    }

    fun selectLocation(jp: String) {
        val loaded = data ?: return
        val current = courseId?.let(loaded::route)?.second
        val location = loaded.locations.firstOrNull { it.jp == jp } ?: return
        val weather = current?.name?.weather?.takeIf { it in location.routesByWeather } ?: location.weathers.first()
        val routes = location.routesByWeather.getValue(weather)
        courseId = (routes.firstOrNull { it.name.direction == current?.name?.direction } ?: routes.first()).courseId
    }

    fun selectWeather(weather: Weather) {
        val loaded = data ?: return
        val (location, current) = courseId?.let(loaded::route) ?: return
        val routes = location.routesByWeather[weather] ?: return
        courseId = (routes.firstOrNull { it.name.direction == current.name.direction } ?: routes.first()).courseId
    }

    fun selectRoute(id: Int) {
        courseId = id
    }

    fun selectArea(id: Int?) {
        areaId = id
    }

    /** Null is every car. A car's board is keyed by style, so the car keeps its current class when it has it. */
    fun selectCar(id: Int?, preferredClass: String? = activeClass) {
        carId = id
        if (id == null) {
            styleId = null
            return
        }
        val loaded = data
        styleId = loaded?.styleOf(id, preferredClass)
        // Without the ranking data the class waits here until [completed] can turn it into a style.
        classFilter = if (loaded == null) preferredClass else null
    }

    private fun ConstData.styleOf(car: Int, preferredClass: String?): Int? =
        stylesOf(car).let { styles -> styles.firstOrNull { it.routeClass == preferredClass } ?: styles.firstOrNull() }?.id

    /** With a car chosen this switches its style; with all cars it filters the listed records by class. */
    fun selectClass(code: String?) {
        val car = carId
        if (car == null) {
            classFilter = code
        } else if (code != null) {
            data?.stylesOf(car)?.firstOrNull { it.routeClass == code }?.let { styleId = it.id }
        }
    }

    fun selectSeason(id: Int) {
        val loaded = data ?: return
        seasonId = id
        selectEventType(loaded.eventTypeIn(id, eventType))
    }

    private fun ConstData.eventTypeIn(season: Int, preferred: String?): String? =
        eventTypes(season).let { types -> preferred?.takeIf { it in types } ?: types.firstOrNull() }

    fun selectEventType(type: String?) {
        val loaded = data ?: return
        val season = seasonId ?: return
        eventType = type
        eventId = loaded.events(season).firstOrNull { it.type == type }?.id
    }

    fun selectEvent(id: Int) {
        eventId = id
    }

    fun navState() = RankingsNav(mode, courseId, areaId, carId, styleId, classFilter, seasonId, eventType, eventId)

    /**
     * [nav] with SEGA's default course, the current season and the style of its car where it lacks them, because it is
     * from before the ranking data loaded. Unchanged while there is no data.
     */
    fun completed(nav: RankingsNav): RankingsNav {
        val loaded = data ?: return nav
        var full = nav
        if (full.courseId == null) {
            full = full.copy(courseId = loaded.route(DEFAULT_COURSE_ID)?.second?.courseId ?: loaded.locations.first().routesByWeather.values.first().first().courseId)
        }
        if (full.carId != null && full.styleId == null) {
            full = full.copy(styleId = loaded.styleOf(full.carId, full.classFilter), classFilter = null)
        }
        if (full.seasonId == null) {
            val season = loaded.json.currentSeasonId.takeIf { id -> loaded.seasons.any { it.id == id } } ?: loaded.seasons.first().id
            val type = loaded.eventTypeIn(season, full.eventType)
            full = full.copy(seasonId = season, eventType = type, eventId = loaded.events(season).firstOrNull { it.type == type }?.id)
        }
        return full
    }

    /** Puts the filters back to a history stop. The board follows through [query]. */
    fun restore(stop: RankingsNav) {
        val nav = completed(stop)
        mode = nav.mode
        courseId = nav.courseId
        areaId = nav.areaId
        carId = nav.carId
        styleId = nav.styleId
        classFilter = nav.classFilter
        seasonId = nav.seasonId
        eventType = nav.eventType
        eventId = nav.eventId
    }

    fun showCourse(id: Int) {
        mode = RankingMode.TimeAttack
        courseId = id
    }

    fun showCar(id: Int, classCode: String?) {
        mode = RankingMode.TimeAttack
        selectCar(id, classCode)
    }

    /** Records matching the class filter (all cars only) and the search box. */
    fun visibleRecords(board: RankingBoard): List<RankingRecord> {
        val needle = search.trim().lowercase()
        val klass = if (carId == null) classFilter else null
        if (needle.isEmpty() && klass == null) return board.records
        return board.records.filter { record ->
            (klass == null || record.carClass == klass) &&
                (needle.isEmpty() || record.name.lowercase().contains(needle) || record.shop.lowercase().contains(needle) || record.carName.lowercase().contains(needle))
        }
    }
}
