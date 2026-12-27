package com.brainage04.idaccompanion.scan

import com.brainage04.idaccompanion.catalog.Catalog
import com.brainage04.idaccompanion.catalog.CatalogFilter
import com.brainage04.idaccompanion.catalog.EntryKind
import com.brainage04.idaccompanion.catalog.StrKey
import com.brainage04.idaccompanion.catalog.normalizeSearch
import com.brainage04.idaccompanion.catalog.search
import com.brainage04.idaccompanion.domain.CourseName
import com.brainage04.idaccompanion.domain.LapTime
import com.brainage04.idaccompanion.domain.Weather
import com.brainage04.idaccompanion.platform.nfkc

data class ScanDraft(
    val driverName: String = "",
    val grade: String = "",
    val courseText: String = "",
    val weather: String = "",
    val direction: String = "",
    val carText: String = "",
    val lapTimeMs: Int? = null,
    val sectionSplitsMs: List<Int> = emptyList(),
    val rawLines: List<String> = emptyList(),
)

private val spaces = Regex("""\s+""")
private val minutes = Regex("[’‘´′]")
private val seconds = Regex("[“”″]")
private val time = Regex("""(?<![\dOoIlSsZz])([0-9OoIlSsZz]{1,2})\s*[:']?\s*([0-9OoIlSsZz]{2})\s*[."]\s*([0-9OoIlSsZz]{3})(?![\dOoIlSsZz])""")

private fun ocrDigits(raw: String) = raw.map {
    when (it) {
        'O', 'o' -> '0'
        'I', 'l' -> '1'
        'S', 's' -> '5'
        'Z', 'z' -> '2'
        else -> it
    }
}.joinToString("")

private fun timeMs(match: MatchResult): Int? {
    val minutes = ocrDigits(match.groupValues[1]).toIntOrNull() ?: return null
    val seconds = ocrDigits(match.groupValues[2]).toIntOrNull() ?: return null
    val millis = ocrDigits(match.groupValues[3]).toIntOrNull() ?: return null
    return LapTime.parse("$minutes:${seconds.toString().padStart(2, '0')}.${millis.toString().padStart(3, '0')}")
}
private val goal = Regex("""ゴール|\b(?:goal|lap|total)\s*time(?=\d|\b)""", RegexOption.IGNORE_CASE)
private val timer = Regex("""タイム|\btime(?=\d|\b)""", RegexOption.IGNORE_CASE)
private val section = Regex("""セクション|\b(?:sections?|splits?)\s*\d*\b""", RegexOption.IGNORE_CASE)
private val otherTime = Regex("""自己ベスト|ベストタイム|\b(?:best|record|gap|ghost)\b""", RegexOption.IGNORE_CASE)
private val gradeToken = Regex("""(?<![\p{L}\d])[A-Za-z]{1,2}\d(?![\p{L}\d])""")
private val carCode = Regex("""\(([A-Z0-9-]{2,7})\)""")
private val standaloneCode = Regex("""[A-Z]{1,2}[0-9]{2,}[A-Z0-9]*|[A-Z]{3,4}""")
private val routeSeparator = Regex("""\s*(?:/|・|–|—)\s*|\s+-\s+""")
private val weatherWord = Regex("""晴れ?|雪|雨|\b(?:clear|sunny|snowy?|rainy?)\b""", RegexOption.IGNORE_CASE)
private val routeWord = Regex("""[左右](?:回|周|まわ)り|下り|上り|往路|復路|順走|逆走|\b(?:(?:left|right)(?: loop)?|downhill|uphill|outbound|return|forward|reverse)\b""", RegexOption.IGNORE_CASE)

private fun parseWeather(text: String) = when (weatherWord.find(text)?.value?.lowercase()) {
    "晴れ", "晴", "clear", "sunny" -> "晴れ"
    "雪", "snow", "snowy" -> "雪"
    "雨", "rain", "rainy" -> "雨"
    else -> ""
}

private fun parseDirection(text: String): String = when (val word = routeWord.find(text)?.value?.lowercase()) {
    "左回り", "左まわり", "left", "left loop" -> "左周り"
    "右回り", "右まわり", "right", "right loop" -> "右周り"
    "downhill" -> "下り"
    "uphill" -> "上り"
    "outbound" -> "往路"
    "return" -> "復路"
    "forward" -> "順走"
    "reverse" -> "逆走"
    else -> word.orEmpty()
}

private enum class Field(val pattern: String) {
    Course("走行コース|コース名?|course(?: name)?\\b|track\\b"),
    Weather("天候|天気|weather\\b|condition\\b"),
    Route("走行方向|方向|ルート|direction\\b|route\\b"),
    Driver("ドライバー名?|走り屋名|プレイヤー名?|(?:driver|player)(?: name)?\\b|name\\b"),
    Grade("走り屋グレード|グレード|grade\\b"),
    Car("使用車種|車種|使用車両|マシン|クルマ|car(?: name)?\\b|vehicle\\b|model\\b");

    val label = Regex("^(?:$pattern)[: |]*", RegexOption.IGNORE_CASE)
    val inlineMarker = Regex("""\s+(?:$pattern)\s*[:|：]\s*""", RegexOption.IGNORE_CASE)
}

private class ParsedFields(val values: Map<Field, String>, val consumedLines: Set<Int>)

private fun fields(lines: List<String>): ParsedFields {
    val values = mutableMapOf<Field, String>()
    val consumed = mutableSetOf<Int>()
    var pending: Field? = null
    for ((index, line) in lines.withIndex()) {
        val inherited = pending
        pending = null
        val first = Field.entries.firstOrNull { it.label.containsMatchIn(line) }
        if (first == null) {
            val field = inherited ?: continue
            consumed += index
            val rawValue = line.trim()
            val value = if (field == Field.Course || field == Field.Car) rawValue.replace(time, "").trim() else rawValue
            if (value.isNotEmpty() && (field == Field.Course || field == Field.Car || (!time.containsMatchIn(value) && !timer.containsMatchIn(value)))) {
                values[field] = value
            }
            continue
        }
        consumed += index
        var current: Field = first
        var cursor = first.label.find(line)?.range?.last?.plus(1) ?: 0
        while (true) {
            val next = Field.entries.mapNotNull { field ->
                field.inlineMarker.find(line)?.takeIf { it.range.first >= cursor }?.let { field to it }
            }.minByOrNull { it.second.range.first }
            val end = next?.second?.range?.first ?: line.length
            val rawValue = line.substring(cursor, end).trim()
            val value = if (current == Field.Course || current == Field.Car) rawValue.replace(time, "").trim() else rawValue
            if (value.isEmpty()) {
                if (next == null) pending = current
            } else if (current == Field.Course || current == Field.Car || (!time.containsMatchIn(value) && !timer.containsMatchIn(value))) {
                values[current] = value
            }
            if (next == null) break
            current = next.first
            cursor = next.second.range.last + 1
        }
    }
    return ParsedFields(values, consumed)
}

private class Reading(val ms: Int, val label: String)

private class LabelMarker(val start: Int, val kind: Int, val text: String)

private const val MARKER_GOAL = 0
private const val MARKER_OTHER = 1
private const val MARKER_SECTION = 2

private val damagedTime = Regex("""\d[0-9OoIlSsZz]*\s*[:'".](?:[0-9OoIlSsZz?]{1,4}|(?=\s|$))""")

private fun markers(line: String): List<LabelMarker> = buildList {
    val exclusions = otherTime.findAll(line).toList()
    val tokenStarts = time.findAll(line).map { it.range.first }.toList()
    fun followsExclusion(start: Int): Boolean = exclusions.any { exclusion ->
        exclusion.range.first < start && tokenStarts.none { it > exclusion.range.last && it < start } &&
            damagedTime.find(line.substring(exclusion.range.last + 1, start)) == null
    }
    for (match in goal.findAll(line)) {
        if (!followsExclusion(match.range.first)) add(LabelMarker(match.range.first, MARKER_GOAL, match.value))
    }
    for (match in exclusions) add(LabelMarker(match.range.first, MARKER_OTHER, match.value))
    for (match in section.findAll(line)) add(LabelMarker(match.range.first, MARKER_SECTION, match.value))
}.sortedWith(compareBy({ it.start }, { it.kind }))

private fun ocrIsExcludedLabel(text: String): Boolean {
    val line = normalizeOcrLine(text)
    if (!otherTime.containsMatchIn(line)) return false
    return markers(line).none { it.kind == MARKER_GOAL || it.kind == MARKER_SECTION }
}

internal data class OcrTokenInfo(val label: String, val excluded: Boolean)

private class TokenMark(val ms: Int, val label: String, val excluded: Boolean, val marked: Boolean, val start: Int)

private fun tokenMarks(line: String): List<TokenMark> {
    val lineMarkers = markers(line)
    val markerUse = IntArray(lineMarkers.size)
    val result = mutableListOf<TokenMark>()
    for (match in time.findAll(line)) {
        val ms = timeMs(match) ?: continue
        var markerIndex = -1
        for (m in lineMarkers.indices) {
            val marker = lineMarkers[m]
            val between = line.substring((marker.start + marker.text.length).coerceAtMost(match.range.first), match.range.first)
            if (marker.start < match.range.first && marker.start >= markerIndex && damagedTime.find(between) == null) markerIndex = m
        }
        val marker = if (markerIndex >= 0) lineMarkers[markerIndex] else null
        if (markerIndex >= 0) markerUse[markerIndex]++
        val sign = line.substring(0, match.range.first).trimEnd().lastOrNull()
        val signed = sign != null && sign in "+-±−"
        val excluded = signed || (marker != null && marker.kind == MARKER_OTHER && markerUse[markerIndex] == 1)
        val label = if (marker == null || marker.kind == MARKER_OTHER) "" else marker.text
        result += TokenMark(ms, label, excluded, marked = marker != null, start = match.range.first)
    }
    return result
}

internal fun ocrAllTimes(text: String): List<Int> =
    time.findAll(normalizeOcrLine(text)).mapNotNull { timeMs(it) }.toList()

internal fun ocrIncludedTimes(text: String): List<Int> =
    tokenMarks(normalizeOcrLine(text)).filterNot { it.excluded }.map { it.ms }

internal fun ocrTokenSequence(text: String): List<Pair<Int, OcrTokenInfo>> =
    tokenMarks(normalizeOcrLine(text))
        .filter { it.marked || it.excluded }
        .map { it.ms to OcrTokenInfo(it.label, it.excluded) }

private val timerHeading = Regex("""^\s*(?:(?:goal|lap|total)\s+)?time\s*$|^\s*タイム\s*$""", RegexOption.IGNORE_CASE)
private val timerSeparator = Regex("""^\s*[:|]?\s*$""")

internal fun ocrLineHasFinishEvidence(text: String): Boolean = finishLine(normalizeOcrLine(text))

private fun timerAttached(line: String): Pair<String, Int?>? {
    for (label in timer.findAll(line)) {
        var index = label.range.last + 1
        while (index < line.length && (line[index].isWhitespace() || line[index] == ':' || line[index] == '|')) index++
        if (index >= line.length) continue
        val tail = line.substring(index)
        val valid = time.find(tail)
        if (valid != null && valid.range.first == 0) return label.value to timeMs(valid)
        if (damagedTime.find(tail)?.range?.first == 0) return label.value to null
    }
    return null
}

internal fun ocrFinishTime(text: String): Int? {
    val line = normalizeOcrLine(text)
    val marks = tokenMarks(line).filterNot { it.excluded }
    marks.firstOrNull { goal.containsMatchIn(it.label) }?.ms?.let { return it }
    marks.firstOrNull { timer.containsMatchIn(it.label) && finishLine(line) }?.ms?.let { return it }
    if (section.containsMatchIn(line) || otherTime.containsMatchIn(line) || goal.containsMatchIn(line)) return null
    return timerAttached(line)?.second
}

internal const val FINISH_MATCH_TOLERANCE_MS = 5_000

internal fun ocrLabelTimeToken(text: String, label: String, ms: Int): String? {
    val line = normalizeOcrLine(text)
    val marks = tokenMarks(line)
    val excludedStarts = marks.filter { it.excluded }.map { it.start }.toSet()
    val matches = time.findAll(line).filter { timeMs(it) != null && it.range.first !in excludedStarts }.toList()
    if (matches.isEmpty()) return null
    val target = matches.firstOrNull { timeMs(it) == ms }
        ?: matches.filter { kotlin.math.abs((timeMs(it) ?: 0) - ms) <= FINISH_MATCH_TOLERANCE_MS }
            .minByOrNull { kotlin.math.abs((timeMs(it) ?: 0) - ms) }
        ?: return null
    val targetMs = timeMs(target) ?: return null
    if (marks.any { it.ms == targetMs && goal.containsMatchIn(it.label) }) return null
    val insertLabel = if (goal.containsMatchIn(label)) {
        label
    } else if (label.any { it.code > 127 }) {
        "ゴールタイム"
    } else {
        "Goal Time"
    }
    return line.substring(0, target.range.first) + "$insertLabel " + line.substring(target.range.first)
}

private fun finishLine(line: String): Boolean {
    val lineMarkers = markers(line)
    if (lineMarkers.any { it.kind == MARKER_GOAL }) return true
    if (section.containsMatchIn(line) || otherTime.containsMatchIn(line)) return false
    if (timerHeading.matches(line)) return true
    return timerAttached(line) != null
}

private fun times(lines: List<String>): List<Reading> = buildList {
    var sectionHeading: String? = null
    for ((index, line) in lines.withIndex()) {
        val previous = lines.getOrNull(index - 1).orEmpty()
        val hasTime = time.containsMatchIn(line)
        val finish = finishLine(line)
        if (!hasTime) sectionHeading = if (section.containsMatchIn(line)) line else null
        if (hasTime && finish) sectionHeading = null
        val previousHeading = previous.isNotBlank() && !time.containsMatchIn(previous) && damagedTime.find(previous) == null &&
            (markers(previous).isNotEmpty() || timerHeading.matches(previous))
        val lineMarkers = markers(line)
        var consumedPreviousHeading = false
        for (mark in tokenMarks(line)) {
            if (mark.excluded) {
                if (previousHeading && !consumedPreviousHeading && ocrIsExcludedLabel(previous)) consumedPreviousHeading = true
                continue
            }
            val sectionInline = !finish && lineMarkers.any { it.kind == MARKER_SECTION && it.start < mark.start }
            val tokenLabel = if (mark.marked) {
                mark.label
            } else if (sectionInline) {
                line
            } else {
                val prefix = line.substring(0, mark.start)
                val damagedPrefix = damagedTime.containsMatchIn(prefix) && !time.containsMatchIn(prefix)
                if (previousHeading && damagedPrefix) consumedPreviousHeading = true
                val inherited = when {
                    sectionHeading != null -> sectionHeading
                    previousHeading && !consumedPreviousHeading && !damagedPrefix -> {
                        consumedPreviousHeading = true
                        previous
                    }
                    else -> ""
                }
                if (ocrIsExcludedLabel(inherited)) continue
                val timerMatch = if (!section.containsMatchIn(line) && !otherTime.containsMatchIn(line) && !goal.containsMatchIn(line)) {
                    timer.findAll(line).lastOrNull { match ->
                        match.range.first < mark.start && timerSeparator.matches(line.substring(match.range.last + 1, mark.start))
                    }
                } else {
                    null
                }
                if (timerMatch != null) line else inherited
            }
            add(Reading(mark.ms, tokenLabel))
        }
        if (hasTime && section.containsMatchIn(line) && !finish) sectionHeading = line
    }
}

private fun driverBadge(lines: List<String>, catalog: Catalog? = null): Pair<String, String> {
    for ((index, line) in lines.withIndex()) {
        if (Field.entries.any { it.label.containsMatchIn(line) } || time.containsMatchIn(line)) continue
        val badge = gradeToken.findAll(line).firstOrNull { catalog == null || !catalogCarHasCode(it.value, catalog) } ?: continue
        val adjacent = line.removeRange(badge.range).trim()
        if (adjacent.isNotEmpty() && badge.range.first != 0 && badge.range.last != line.lastIndex) continue
        if (adjacent.isEmpty() && badge.value.first().isLowerCase()) continue
        val candidate = adjacent.ifEmpty { lines.getOrNull(index - 1).orEmpty() }
        val name = candidate.takeIf { it.any(Char::isLetter) && it.all { c -> c.isLetterOrDigit() || c == ' ' } &&
            !timer.containsMatchIn(it) && !section.containsMatchIn(it) && !gradeToken.containsMatchIn(it) &&
            Field.entries.none { field -> field.label.containsMatchIn(it) } }.orEmpty()
        if (name.isEmpty() && adjacent.isNotEmpty()) continue
        return name to badge.value.uppercase()
    }
    return "" to ""
}

fun parseResult(text: String, catalog: Catalog? = null): ScanDraft {
    val raw = text.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
    val lines = raw.map { nfkc(it.replace(seconds, "\"").replace(minutes, "'")).replace(spaces, " ").trim() }
    val parsedFields = fields(lines)
    val values = parsedFields.values
    val remainingLines = lines.filterIndexed { index, _ -> index !in parsedFields.consumedLines }
    val readings = times(lines)
    val laps = readings.filterNot { section.containsMatchIn(it.label) }
    val finishHeading = lines.any(::finishLine)
    val lap = laps.firstOrNull { goal.containsMatchIn(it.label) }
        ?: laps.firstOrNull { timer.containsMatchIn(it.label) }
        ?: if (finishHeading) null else laps.maxByOrNull { it.ms }
    val course = values[Field.Course] ?: remainingLines.firstOrNull {
        routeWord.containsMatchIn(it) && routeSeparator.containsMatchIn(it) && !Field.Route.label.containsMatchIn(it)
    }?.replace(time, "")?.trim().orEmpty()
    val car = values[Field.Car] ?: carFromLines(remainingLines, catalog)
    val (badgeName, badgeGrade) = driverBadge(remainingLines, catalog)
    val driver = values[Field.Driver].orEmpty()
    val (driverName, driverGrade) = driverField(driver, catalog)
    val grade = gradeIn(values[Field.Grade].orEmpty(), catalog) ?: driverGrade
    return ScanDraft(
        driverName = if (driver.isEmpty()) badgeName else driverName,
        grade = grade ?: badgeGrade,
        courseText = course,
        weather = parseWeather(values[Field.Weather] ?: remainingLines.firstOrNull(weatherWord::matches) ?: course),
        direction = parseDirection(values[Field.Route] ?: remainingLines.firstOrNull(routeWord::matches) ?: course),
        carText = car,
        lapTimeMs = lap?.ms,
        sectionSplitsMs = readings.filterNot { it === lap }.map { it.ms },
        rawLines = raw,
    )
}

private val standaloneCandidate = Regex("""[A-Z0-9-]{2,7}""")

private fun catalogCarHasCode(code: String, catalog: Catalog): Boolean {
    val normalized = normalizeSearch(code)
    return catalog.entries.any { it.kind == EntryKind.Car && normalizeSearch(it.title).contains("($normalized)") }
}

private fun carFromLines(lines: List<String>, catalog: Catalog?): String {
    if (catalog == null) {
        return lines.firstOrNull { carCode.containsMatchIn(it) }
            ?: lines.firstOrNull { standaloneCode.matches(it) }.orEmpty()
    }
    for (line in lines) {
        val paren = carCode.find(line)?.groupValues?.get(1)
        if (paren != null && catalogCarHasCode(paren, catalog)) return line
        val trimmed = line.trim()
        if (catalog.entries.any { it.kind == EntryKind.Car && normalizeSearch(it.title) == normalizeSearch(trimmed) }) return trimmed
        if (!standaloneCandidate.matches(trimmed)) continue
        if (catalogCarHasCode(trimmed, catalog)) return trimmed
    }
    return ""
}

private fun gradeIn(text: String, catalog: Catalog?): String? =
    gradeToken.findAll(text).map { it.value }.firstOrNull { catalog == null || !catalogCarHasCode(it, catalog) }?.uppercase()

private fun driverField(text: String, catalog: Catalog?): Pair<String, String?> {
    if (text.isEmpty()) return "" to null
    val token = gradeToken.findAll(text).lastOrNull { catalog == null || !catalogCarHasCode(it.value, catalog) } ?: return text to null
    val name = text.removeRange(token.range).trim()
    return if (name.isEmpty()) text to null else name to token.value.uppercase()
}

private const val SCORE_VALID_TIME = 4
private const val SCORE_LABEL = 2
private const val SCORE_JAPANESE = 1

private fun normalizeOcrLine(text: String): String =
    nfkc(text.replace(seconds, "\"").replace(minutes, "'")).replace(spaces, " ").trim()

internal fun ocrHasFieldLabel(text: String): Boolean {
    val line = normalizeOcrLine(text)
    return Field.entries.any { it.label.containsMatchIn(line) }
}

internal fun ocrIsCompleteField(text: String): Boolean {
    val line = normalizeOcrLine(text)
    if (line.isEmpty()) return false
    if (ocrHasFieldLabel(line)) return true
    if (weatherWord.matchEntire(line)?.value?.let(::parseWeather)?.isNotEmpty() == true) return true
    val parts = line.split(routeSeparator, limit = 2)
    if (parts.size == 2) {
        val location = parts[0].substringBefore('(').trim()
        if (location.isNotEmpty() && parseDirection(parts[1]).isNotEmpty()) return true
    }
    return false
}

internal fun ocrSectionLabel(text: String): String? = section.find(normalizeOcrLine(text))?.value

internal fun ocrExclusionFor(text: String): Pair<String, Int>? {
    val line = normalizeOcrLine(text)
    val label = otherTime.find(line) ?: return null
    val valid = time.findAll(line).filter { timeMs(it) != null }
    val token = valid.firstOrNull { it.range.first >= label.range.first } ?: valid.firstOrNull() ?: return null
    val ms = timeMs(token) ?: return null
    return label.value to ms
}

internal fun ocrWholeTimeMs(text: String): Int? {
    val line = normalizeOcrLine(text)
    val match = time.matchEntire(line) ?: return null
    return timeMs(match)
}

internal fun ocrValidTimeCount(text: String): Int {
    val line = normalizeOcrLine(text)
    return time.findAll(line).count { timeMs(it) != null }
}

internal fun ocrLineLabel(text: String): String? {
    val line = normalizeOcrLine(text)
    val lineMarkers = markers(line)
    lineMarkers.firstOrNull { it.kind == MARKER_GOAL }?.let { return it.text }
    lineMarkers.firstOrNull { it.kind == MARKER_OTHER }?.let { return it.text }
    lineMarkers.firstOrNull { it.kind == MARKER_SECTION }?.let { return it.text }
    if (finishLine(line)) timer.find(line)?.let { return it.value }
    Field.entries.firstNotNullOfOrNull { it.label.find(line)?.value }?.let { return it }
    routeWord.find(line)?.let { return it.value }
    weatherWord.find(line)?.let { return it.value }
    return null
}

internal fun ocrLineScore(text: String): Int {
    val line = normalizeOcrLine(text)
    var score = 0
    if (ocrValidTimeCount(line) > 0) score += SCORE_VALID_TIME
    if (ocrLineLabel(line) != null) score += SCORE_LABEL
    if (line.any { it in '\u3040'..'\u30ff' || it in '\u4e00'..'\u9fff' }) score += SCORE_JAPANESE
    return score
}

fun ScanDraft.courseId(catalog: Catalog): Int? {
    val course = nfkc(courseText)
    val location = normalizeSearch(course.split(routeSeparator, limit = 2).first().substringBefore('('))
    if (location.isEmpty()) return null
    val route = parseDirection(direction.ifEmpty { course })
    val condition = parseWeather(weather.ifEmpty { course })
    val matches = catalog.search(CatalogFilter(location, EntryKind.Course)).filter { entry ->
        val name = CourseName.parse(entry.titleJa)
        val matchesLocation = normalizeSearch(name.location) == location || normalizeSearch(entry.text(StrKey.LOCATION_EN)) == location
        matchesLocation && (route.isEmpty() || name.direction == route) && when (condition) {
            "晴れ" -> name.weather == Weather.Clear
            "" -> !routeSeparator.containsMatchIn(course) || name.weather == Weather.Clear
            else -> name.weather.jp == condition
        }
    }
    return matches.singleOrNull()?.id
}

fun ScanDraft.carId(catalog: Catalog): Int? {
    val name = normalizeSearch(carText)
    if (name.isEmpty()) return null
    val code = carCode.find(carText)?.groupValues?.get(1)?.let(::normalizeSearch) ?: name
    val cars = catalog.search(CatalogFilter(code, EntryKind.Car))
    val exact = cars.firstOrNull { normalizeSearch(it.title) == name }
    if (exact != null) return exact.id
    return cars.filter { normalizeSearch(it.title).contains("($code)") }.singleOrNull()?.id
}
