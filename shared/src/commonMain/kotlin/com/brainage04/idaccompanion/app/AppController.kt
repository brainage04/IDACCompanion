package com.brainage04.idaccompanion.app

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.brainage04.idaccompanion.catalog.Catalog
import com.brainage04.idaccompanion.catalog.CatalogEntry
import com.brainage04.idaccompanion.catalog.CatalogFilter
import com.brainage04.idaccompanion.catalog.EntryKind
import com.brainage04.idaccompanion.catalog.search
import com.brainage04.idaccompanion.domain.DisplayLanguage
import com.brainage04.idaccompanion.domain.Glossary
import com.brainage04.idaccompanion.garage.GarageRepository
import com.brainage04.idaccompanion.platform.PhotoPicker
import com.brainage04.idaccompanion.platform.TextStore
import com.brainage04.idaccompanion.sega.ImageRepository
import com.brainage04.idaccompanion.sega.RankingQuery
import com.brainage04.idaccompanion.sega.SegaApi
import com.brainage04.idaccompanion.tracking.TrackingController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

enum class Tab(val label: String) { Rankings("Rankings"), Catalog("Catalog"), Garage("Garage"), Crew("Crew") }

/** Optional start state, read from desktop arguments or Android intent extras. Used for screenshots and deep links. */
data class LaunchOptions(
    val tab: Tab? = null,
    val darkTheme: Boolean? = null,
    val catalogQuery: String? = null,
    /** `course:<id>` or `car:<id>` catalog entry to open. */
    val catalogSelect: String? = null,
    val rankingsEvents: Boolean = false,
    val rankingsCourseId: Int? = null,
    val rankingsCarId: Int? = null,
    val rankingsClass: String? = null,
    /** Overrides the saved game text language for this run without saving it. */
    val language: DisplayLanguage? = null,
    /** Overrides the saved zoom for this run without saving it. */
    val zoom: Float? = null,
)

class CatalogController(val catalog: Catalog) {
    var filter by mutableStateOf(CatalogFilter())
    var selected by mutableStateOf<CatalogEntry?>(null)
    val results: List<CatalogEntry> by derivedStateOf { catalog.search(filter) }

    fun select(kind: EntryKind, id: Int) {
        selected = catalog.find(kind, id)
    }
}

class AppController(
    private val scope: CoroutineScope,
    val catalog: Catalog,
    val glossary: Glossary,
    api: SegaApi,
    garageRepository: GarageRepository,
    settingsStore: TextStore,
    trackingStore: TextStore,
    trackingResults: TextStore,
    val images: ImageRepository,
    options: LaunchOptions,
    saved: SavedScreen? = null,
    val photoPicker: PhotoPicker? = null,
) {
    var tab by mutableStateOf(options.tab ?: Tab.Rankings)
    val settings = SettingsController(scope, settingsStore)
    val rankings = RankingsController(scope, api)
    val catalogScreen = CatalogController(catalog)
    val garage = GarageController(scope, garageRepository, api)
    val tracking = TrackingController(scope, api, trackingStore, trackingResults)

    /** The leaderboard inside Course Detail. It shares the saved boards with the Rankings tab. */
    val courseBoard = BoardLoader(scope, api)
    private val history = NavHistory<NavState>()

    val canGoBack: Boolean get() = history.canGoBack
    val canGoForward: Boolean get() = history.canGoForward

    init {
        options.catalogQuery?.let { catalogScreen.filter = CatalogFilter(text = it) }
        options.catalogSelect?.let { spec ->
            val kind = when (spec.substringBefore(':')) {
                "car" -> EntryKind.Car
                "course" -> EntryKind.Course
                else -> return@let
            }
            val id = spec.substringAfter(':', "").toIntOrNull() ?: return@let
            catalogScreen.select(kind, id)
        }
        settings.start(options.language, options.zoom)
        rankings.start(options)
        garage.start()
        tracking.start()
        saved?.let {
            restore(it.stop)
            catalogScreen.filter = it.catalogFilter
            rankings.search = it.rankingsSearch
        }
        val first = navState()
        if (first.tab == Tab.Catalog && first.catalogEntry != null) history.push(first.copy(catalogEntry = null))
        history.push(first)
        scope.launch {
            snapshotFlow { rankings.const to navState() }.collect { (_, state) ->
                history.rewrite(::completed)
                history.push(completed(state))
            }
        }
    }

    fun save() = SavedScreen(navState(), catalogScreen.filter, rankings.search)

    private fun navState() = NavState(tab, catalogScreen.selected?.key, rankings.navState(), garage.section)

    /** Stops from before the ranking data loaded lack a course, a season or a car's style, and Back must not empty the filters. */
    private fun completed(stop: NavState) = stop.copy(rankings = rankings.completed(stop.rankings))

    fun goBack() {
        history.back()?.let(::restore)
    }

    fun goForward() {
        history.forward()?.let(::restore)
    }

    private fun restore(state: NavState) {
        tab = state.tab
        catalogScreen.selected = state.catalogEntry?.let(catalog::findByKey)
        rankings.restore(state.rankings)
        garage.section = state.garageSection
    }

    /** Loads the inline leaderboard of a course and the boards of its other weather and route variants. */
    fun showCourseBoard(courseId: Int) {
        courseBoard.show(RankingQuery.TimeAttack(courseId, null, null), prefetch = rankings.courseSiblings(courseId, null, null))
    }

    fun showLeaderboardForCourse(courseId: Int) {
        rankings.showCourse(courseId)
        tab = Tab.Rankings
    }

    fun showLeaderboardForCar(carId: Int, classCode: String?) {
        rankings.showCar(carId, classCode)
        tab = Tab.Rankings
    }
}
