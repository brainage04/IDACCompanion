package com.brainage04.idaccompanion.garage

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

const val GARAGE_FORMAT = 1

@Immutable
@Serializable
data class Profile(val playerName: String = "", val cardNote: String = "")

/** A car in the garage: the catalog car id and the class (style) it runs in. */
@Immutable
@Serializable
data class GarageCar(
    val id: Long,
    val carId: Int,
    val styleClass: String,
    val nickname: String = "",
    val notes: String = "",
)

/**
 * A personal best on one course. [styleId] is the SEGA style id (car and class) the time was set in,
 * or null for "any car", which is compared against the all-cars board.
 */
@Immutable
@Serializable
data class PersonalBest(
    val id: Long,
    val courseId: Int,
    val styleId: Int? = null,
    val timeMs: Int,
    val recordedOn: String,
    val note: String = "",
    val sectionSplitsMs: List<Int> = emptyList(),
    val grade: String = "",
    val driverName: String = "",
)

@Serializable
enum class UnlockCategory(val label: String) {
    Avatar("Avatar"),
    Decor("Car decor"),
    Other("Other"),
}

@Immutable
@Serializable
data class CustomUnlock(val id: Long, val category: UnlockCategory, val title: String, val done: Boolean = false)

/**
 * Everything the user logs by hand. Serialized as one JSON file; [format] guards against reading a newer layout.
 * Catalog-derived checklists store only what is ticked: style ids from the catalog and `carId:colorIndex` pairs.
 */
@Immutable
@Serializable
data class Garage(
    val format: Int = GARAGE_FORMAT,
    val nextId: Long = 1,
    val profile: Profile = Profile(),
    val cars: List<GarageCar> = emptyList(),
    val bests: List<PersonalBest> = emptyList(),
    val unlockedStyles: Set<Int> = emptySet(),
    val unlockedColors: Set<String> = emptySet(),
    val customUnlocks: List<CustomUnlock> = emptyList(),
) {
    fun withProfile(profile: Profile) = copy(profile = profile)

    fun addCar(carId: Int, styleClass: String, nickname: String, notes: String) =
        copy(nextId = nextId + 1, cars = cars + GarageCar(nextId, carId, styleClass, nickname.trim(), notes.trim()))

    fun removeCar(id: Long) = copy(cars = cars.filterNot { it.id == id })

    /** Result of [upsertBest]: [kept] is true when an existing time was already at least as fast and stayed. */
    data class BestResult(val garage: Garage, val kept: Boolean)

    /** One entry per course and style. A slower time than the saved one is not stored. */
    fun upsertBest(
        courseId: Int,
        styleId: Int?,
        timeMs: Int,
        recordedOn: String,
        note: String,
        sectionSplitsMs: List<Int> = emptyList(),
        grade: String = "",
        driverName: String = "",
    ): BestResult {
        val existing = bests.firstOrNull { it.courseId == courseId && it.styleId == styleId }
        if (existing != null && existing.timeMs <= timeMs) return BestResult(this, kept = true)
        val entry = PersonalBest(
            existing?.id ?: nextId, courseId, styleId, timeMs, recordedOn, note.trim(),
            sectionSplitsMs, grade.trim(), driverName.trim(),
        )
        val updated = if (existing == null) bests + entry else bests.map { if (it.id == existing.id) entry else it }
        return BestResult(copy(nextId = if (existing == null) nextId + 1 else nextId, bests = updated), kept = false)
    }

    fun removeBest(id: Long) = copy(bests = bests.filterNot { it.id == id })

    fun toggleStyle(styleId: Int) = copy(unlockedStyles = unlockedStyles.toggle(styleId))

    fun toggleColor(carId: Int, colorIndex: Int) = copy(unlockedColors = unlockedColors.toggle(colorKey(carId, colorIndex)))

    fun addCustomUnlock(category: UnlockCategory, title: String) =
        copy(nextId = nextId + 1, customUnlocks = customUnlocks + CustomUnlock(nextId, category, title.trim()))

    fun toggleCustomUnlock(id: Long) = copy(customUnlocks = customUnlocks.map { if (it.id == id) it.copy(done = !it.done) else it })

    fun removeCustomUnlock(id: Long) = copy(customUnlocks = customUnlocks.filterNot { it.id == id })

    companion object {
        fun colorKey(carId: Int, colorIndex: Int) = "$carId:$colorIndex"
    }
}

private fun <T> Set<T>.toggle(value: T): Set<T> = if (value in this) this - value else this + value
