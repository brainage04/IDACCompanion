package com.brainage04.idaccompanion.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.brainage04.idaccompanion.catalog.CatalogFilter
import kotlinx.serialization.Serializable

enum class GarageSection(val label: String) { Times("Times"), Cars("Cars"), Unlocks("Unlocks") }

/** Everything in the time attack and event filters that moves the browser-style history. */
@Serializable
data class RankingsNav(
    val mode: RankingMode,
    val courseId: Int?,
    val areaId: Int?,
    val carId: Int?,
    val styleId: Int?,
    val classFilter: String?,
    val seasonId: Int?,
    val eventType: String?,
    val eventId: Int?,
)

/** One stop in the history: the tab, the open catalog entry (`kind ordinal:id`), the rankings filters and the garage section. */
@Serializable
data class NavState(
    val tab: Tab,
    val catalogEntry: String?,
    val rankings: RankingsNav,
    val garageSection: GarageSection,
)

/** What Android keeps of the screen while the app is closed in the background. */
@Serializable
data class SavedScreen(val stop: NavState, val catalogFilter: CatalogFilter, val rankingsSearch: String)

/**
 * Browser-style history. [push] drops everything forward of the current stop, like a browser does after a new click.
 * A state equal to the current one is not pushed, so restoring a stop does not add another.
 */
class NavHistory<T : Any>(private val limit: Int = DEFAULT_LIMIT) {
    private val stops = ArrayList<T>()
    private var index by mutableIntStateOf(-1)

    val current: T? get() = stops.getOrNull(index)
    val canGoBack: Boolean get() = index > 0
    val canGoForward: Boolean get() = index in 0 until stops.lastIndex

    fun push(state: T) {
        if (state == current) return
        while (stops.lastIndex > index) stops.removeAt(stops.lastIndex)
        stops.add(state)
        if (stops.size > limit) stops.removeAt(0)
        index = stops.lastIndex
    }

    /** Rewrites every stop, for a part of the state that only got its start value later. Neighbours that became equal are one stop. */
    fun rewrite(change: (T) -> T) {
        for (i in stops.indices) stops[i] = change(stops[i])
        for (i in stops.lastIndex downTo 1) {
            if (stops[i] != stops[i - 1]) continue
            stops.removeAt(i)
            if (index >= i) index--
        }
    }

    /** Moves one stop back and returns it, or null at the first stop. */
    fun back(): T? {
        if (!canGoBack) return null
        index--
        return stops[index]
    }

    fun forward(): T? {
        if (!canGoForward) return null
        index++
        return stops[index]
    }

    companion object {
        const val DEFAULT_LIMIT = 100
    }
}
