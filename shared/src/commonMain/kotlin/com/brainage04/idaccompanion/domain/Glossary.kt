package com.brainage04.idaccompanion.domain

import androidx.compose.runtime.Immutable
import com.brainage04.idaccompanion.sega.ConstCourse
import com.brainage04.idaccompanion.sega.SegaJson
import kotlinx.serialization.Serializable

@Serializable
data class NameEntry(val en: String, val romaji: String, val ja: String? = null)

/** `data/names.json`: hand-written English and romanized names for SEGA's Japanese strings. */
@Serializable
data class NamesJson(
    val locations: Map<String, NameEntry>,
    val directions: Map<String, NameEntry>,
    val weather: Map<String, NameEntry>,
    val classes: Map<String, String>,
    val driveSystems: Map<String, String>,
    val areas: Map<String, String>,
    val eventTypes: Map<String, String>,
    val baseStyles: Map<String, NameEntry>,
    val transmissions: Map<String, String>,
    val makers: Map<String, String>,
    val classesJa: Map<String, String>,
    val makersJa: Map<String, String>,
    val driveSystemsJa: Map<String, String>,
    /** English text for SEGA's Japanese course descriptions, keyed by the description with its whitespace collapsed. */
    val courseDescriptions: Map<String, String>,
)

/** Weather of a course; [jp] is the text inside （） in SEGA's course name, empty for clear. */
enum class Weather(val jp: String) {
    Clear(""), Snow("雪"), Rain("雨");

    companion object {
        fun fromJp(jp: String): Weather = entries.firstOrNull { it.jp == jp } ?: error("unknown weather '$jp'")
    }
}

/** A course name split into its parts, e.g. `秋名（雪）／下り` is location 秋名, snow, direction 下り. */
@Immutable
data class CourseName(val location: String, val weather: Weather, val direction: String) {
    companion object {
        private val PATTERN = Regex("""^([^（／]+)(?:（([^）]+)）)?／(.+)$""")

        fun parse(jp: String): CourseName {
            val match = PATTERN.matchEntire(jp) ?: error("unparsable course name '$jp'")
            return CourseName(match.groupValues[1], Weather.fromJp(match.groupValues[2]), match.groupValues[3])
        }
    }
}

@Immutable
data class CourseRoute(val courseId: Int, val name: CourseName, val jpName: String, val routeClass: String)

/** A course location with one list of routes per weather, built from the live `course` list. */
@Immutable
data class CourseLocation(val jp: String, val routesByWeather: Map<Weather, List<CourseRoute>>) {
    val weathers: List<Weather> get() = routesByWeather.keys.toList()
}

object CourseTree {
    fun build(courses: List<ConstCourse>): List<CourseLocation> {
        val routes = courses.sortedWith(compareBy({ it.order }, { it.id })).map {
            CourseRoute(it.id, CourseName.parse(it.name), it.name, it.routeClass)
        }
        return routes.groupBy { it.name.location }.map { (location, locationRoutes) ->
            val byWeather = Weather.entries.mapNotNull { weather ->
                locationRoutes.filter { it.name.weather == weather }.sortedBy { it.courseId }
                    .takeIf { it.isNotEmpty() }?.let { weather to it }
            }.toMap()
            CourseLocation(location, byWeather)
        }
    }
}

/**
 * Display text in English and Japanese over [NamesJson]. Japanese is SEGA's own string (the key of every map) and English is
 * hand-written, because SEGA publishes none. An unmapped string is returned unchanged so new SEGA content still shows.
 */
class Glossary(private val names: NamesJson) {
    private val baseStyleByEn = names.baseStyles.entries.associate { it.value.en to it.key }
    private val transmissionByEn = names.transmissions.entries.associate { it.value to it.key }
    private val makerKeyByEn = names.makers.entries.associate { it.value to it.key }

    fun location(jp: String): Bilingual = Bilingual(names.locations[jp]?.en ?: jp, jp)
    fun direction(jp: String): Bilingual = Bilingual(names.directions[jp]?.en ?: jp, jp)

    fun weather(weather: Weather): Bilingual {
        val entry = names.weather.getValue(weather.jp)
        return Bilingual(entry.en, entry.ja ?: weather.jp)
    }

    fun className(code: String): Bilingual = Bilingual(names.classes[code] ?: code, names.classesJa[code] ?: code)

    fun driveName(code: String): Bilingual = Bilingual(names.driveSystems[code] ?: code, names.driveSystemsJa[code] ?: code)

    /** [en] is the display name the packed catalog stores, for example `Toyota`. */
    fun maker(en: String): Bilingual = Bilingual(en, makerKeyByEn[en]?.let(names.makersJa::get) ?: en)

    fun transmission(en: String): Bilingual = Bilingual(en, transmissionByEn[en] ?: en)

    fun baseStyle(en: String): Bilingual = Bilingual(en, baseStyleByEn[en] ?: en)

    fun area(jp: String): Bilingual = Bilingual(names.areas[jp] ?: jp, jp)

    fun eventType(type: String): Bilingual {
        val en = names.eventTypes[type] ?: type
        return Bilingual(en, if (type.any { it.code > ASCII_MAX }) type else en)
    }

    /** [jp] is the description as the packed catalog stores it, whitespace already collapsed. */
    fun courseDescription(jp: String): Bilingual = Bilingual(names.courseDescriptions[jp] ?: jp, jp)

    /** `Mt. Akina (Snow) – Downhill` and `秋名（雪）／下り`. */
    fun courseTitle(name: CourseName): Bilingual {
        val weather = if (name.weather == Weather.Clear) "" else " (${weather(name.weather).en})"
        val weatherJa = if (name.weather == Weather.Clear) "" else "（${name.weather.jp}）"
        return Bilingual(
            "${location(name.location).en}$weather – ${direction(name.direction).en}",
            "${name.location}$weatherJa／${name.direction}",
        )
    }

    fun courseTitle(jpName: String): Bilingual = courseTitle(CourseName.parse(jpName))

    companion object {
        private const val ASCII_MAX = 0x7F

        fun parse(json: String): Glossary = Glossary(SegaJson.decodeFromString(NamesJson.serializer(), json))
    }
}
