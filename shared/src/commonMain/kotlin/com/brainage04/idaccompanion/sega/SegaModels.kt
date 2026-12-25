package com.brainage04.idaccompanion.sega

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The subset of `const.json` the app reads. Unknown keys are ignored by [SegaJson]. */
@Serializable
data class ConstJson(
    val car: List<ConstCar>,
    val style: List<ConstStyle>,
    val course: List<ConstCourse>,
    val country: List<ConstArea>,
    val ttevent: List<ConstEvent>,
    val season: List<ConstSeason>,
    @SerialName("current_version") val currentVersion: Int,
    @SerialName("current_season_id") val currentSeasonId: Int,
    @SerialName("current_tt_event_id") val currentEventId: Int,
)

@Serializable
data class ConstCar(
    @SerialName("car_id") val id: Int,
    @SerialName("car_name") val name: String,
    @SerialName("maker_name") val maker: String,
    @SerialName("style_car_id") val styleIds: List<Int>,
    @SerialName("order_no") val order: Int = 0,
)

/** One (car, class) pair. The leaderboard files are keyed by [id]. */
@Serializable
data class ConstStyle(
    @SerialName("style_car_id") val id: Int,
    @SerialName("route_style_name") val routeClass: String,
)

@Serializable
data class ConstCourse(
    @SerialName("course_id") val id: Int,
    @SerialName("course_name") val name: String,
    @SerialName("route_style_name") val routeClass: String,
    @SerialName("order_no") val order: Int,
)

@Serializable
data class ConstArea(
    @SerialName("country") val id: Int,
    @SerialName("country_name") val name: String,
    @SerialName("order_no") val order: Int,
)

@Serializable
data class ConstEvent(
    @SerialName("event_id") val id: Int,
    @SerialName("event_name") val name: String,
    @SerialName("event_type") val type: String,
    @SerialName("order_no") val order: Int,
    @SerialName("season_id") val seasonId: Int,
)

@Serializable
data class ConstSeason(
    @SerialName("season_id") val id: Int,
    val label: String,
)

@Serializable
data class RankingJson(
    val calcDate: String,
    val records: List<RecordJson>,
)

/**
 * Time attack boards carry the time in `record`, event boards in `score` (a lap time or points, by event type).
 * Every value is a string in SEGA's files.
 */
@Serializable
data class RecordJson(
    val rank: String,
    val name: String,
    val shopname: String = "",
    val record: String? = null,
    val score: String? = null,
    val carname: String = "",
    val mytitleId: String = "",
    val updateDate: String = "",
)
