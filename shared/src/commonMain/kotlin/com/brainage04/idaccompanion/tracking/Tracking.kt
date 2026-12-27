package com.brainage04.idaccompanion.tracking

import androidx.compose.runtime.Immutable
import com.brainage04.idaccompanion.platform.nfkc
import com.brainage04.idaccompanion.sega.RankingBoard
import kotlinx.serialization.Serializable

@Serializable
data class DriverProfile(val name: String = "", val shop: String = "", val areaId: Int? = null)

@Serializable
data class Friend(val name: String, val shop: String = "") {
    init { require(name.isNotBlank()) }
}

@Serializable
data class TrackingSettings(val me: DriverProfile = DriverProfile(), val friends: List<Friend> = emptyList()) {
    internal fun drivers() = buildList {
        if (me.name.isNotBlank()) add(Driver(ME, me.name, me.shop))
        friends.forEachIndexed { index, friend -> add(Driver("friend:$index", friend.name, friend.shop)) }
    }
}

internal const val ME = "me"
internal data class Driver(val id: String, val name: String, val shop: String)

@Immutable
@Serializable
data class DriverHit(
    val driverId: String,
    val courseId: Int,
    val courseName: String = "",
    val rank: Int,
    val boardSize: Int,
    val timeMs: Int,
    val carName: String,
    val carClass: String?,
    val titleId: String,
    val shop: String,
    val updatedAt: String,
    val calcDate: String,
) {
    init { require(timeMs >= 0 && rank > 0 && boardSize > 0) }
}

@Serializable
internal data class Scan(val settings: TrackingSettings, val scannedAt: String, val hits: List<DriverHit>)

internal data class Comparison(val driver: Driver, val hit: DriverHit?, val gapMs: Int?)

private fun key(value: String) = nfkc(value).trim().lowercase()

internal class DriverMatcher(settings: TrackingSettings) {
    private val byName = settings.drivers().map { it.copy(name = key(it.name), shop = key(it.shop)) }.groupBy { it.name }

    fun bests(courseId: Int, courseName: String, board: RankingBoard): Collection<DriverHit> {
        val best = mutableMapOf<String, DriverHit>()
        for (record in board.records) {
            val time = record.timeMs ?: continue
            val candidates = byName[key(record.name)] ?: continue
            val shop = key(record.shop)
            for (driver in candidates) {
                if (driver.shop.isNotEmpty() && driver.shop != shop) continue
                val old = best[driver.id]
                if (old != null && (time > old.timeMs || time == old.timeMs && record.rank >= old.rank)) continue
                best[driver.id] = DriverHit(
                    driver.id, courseId, courseName, record.rank, board.records.size, time, record.carName, record.carClass,
                    record.titleId, record.shop, record.updatedAt, board.calcDate,
                )
            }
        }
        return best.values
    }
}
