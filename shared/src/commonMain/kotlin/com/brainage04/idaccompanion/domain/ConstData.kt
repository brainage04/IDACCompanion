package com.brainage04.idaccompanion.domain

import androidx.compose.runtime.Immutable
import com.brainage04.idaccompanion.catalog.RouteClass
import com.brainage04.idaccompanion.sega.ConstArea
import com.brainage04.idaccompanion.sega.ConstCar
import com.brainage04.idaccompanion.sega.ConstEvent
import com.brainage04.idaccompanion.sega.ConstJson
import com.brainage04.idaccompanion.sega.ConstSeason
import com.brainage04.idaccompanion.sega.ConstStyle

/** The live `const.json` with the lookups the rankings browser needs. */
@Immutable
class ConstData(val json: ConstJson) {
    val locations: List<CourseLocation> = CourseTree.build(json.course)
    val cars: List<ConstCar> = json.car.sortedWith(compareBy({ it.order }, { it.id }))
    val areas: List<ConstArea> = json.country.sortedBy { it.order }
    val seasons: List<ConstSeason> = json.season.sortedByDescending { it.id }

    private val carsById = json.car.associateBy { it.id }
    private val stylesById = json.style.associateBy { it.id }
    private val routesById: Map<Int, Pair<CourseLocation, CourseRoute>> = buildMap {
        for (location in locations) for (routes in location.routesByWeather.values) for (route in routes) put(route.courseId, location to route)
    }

    fun car(id: Int): ConstCar? = carsById[id]

    fun route(courseId: Int): Pair<CourseLocation, CourseRoute>? = routesById[courseId]

    /** The styles (classes) a car can be run in, in DH, AR, HC order. */
    fun stylesOf(carId: Int): List<ConstStyle> =
        carsById[carId]?.styleIds.orEmpty().mapNotNull { stylesById[it] }.sortedBy { RouteClass.codes.indexOf(it.routeClass) }

    /** Events of a season, newest first (SEGA's `order_no` 1 is the latest). */
    fun events(seasonId: Int): List<ConstEvent> = json.ttevent.filter { it.seasonId == seasonId }.sortedBy { it.order }

    fun eventTypes(seasonId: Int): List<String> = events(seasonId).map { it.type }.distinct()
}
