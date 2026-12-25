package com.brainage04.idaccompanion.domain

import kotlin.math.abs

private const val MS_PER_SECOND = 1000
private const val MS_PER_MINUTE = 60 * MS_PER_SECOND
private const val SECONDS_PER_MINUTE = 60
private const val FRACTION_DIGITS = 3
private const val MAX_MINUTES = 59

private val LAP_TIME = Regex("""^\s*(\d{1,2})\s*[:'′]\s*(\d{1,2})\s*[.\x22″]\s*(\d{1,$FRACTION_DIGITS})\s*$""")

/** Lap times as whole milliseconds. SEGA prints `2'20"545`; the app shows and accepts `2:20.545` too. */
object LapTime {
    /** Parses `m:ss.mmm` or SEGA's `m'ss"mmm`. Returns null for anything else, including seconds of 60 or more. */
    fun parse(text: String): Int? {
        val match = LAP_TIME.matchEntire(text) ?: return null
        val minutes = match.groupValues[1].toInt()
        val seconds = match.groupValues[2].toInt()
        if (minutes > MAX_MINUTES || seconds >= SECONDS_PER_MINUTE) return null
        val fraction = match.groupValues[3].padEnd(FRACTION_DIGITS, '0').toInt()
        return minutes * MS_PER_MINUTE + seconds * MS_PER_SECOND + fraction
    }

    /** `2:20.545`. */
    fun format(ms: Int): String {
        require(ms >= 0) { "lap time must not be negative: $ms" }
        val minutes = ms / MS_PER_MINUTE
        val seconds = ms % MS_PER_MINUTE / MS_PER_SECOND
        val fraction = ms % MS_PER_SECOND
        return "$minutes:${seconds.toString().padStart(2, '0')}.${fraction.toString().padStart(FRACTION_DIGITS, '0')}"
    }

    /** Signed difference such as `+1.234`, `−0.056` or `+1:02.003`; zero prints `0.000`. */
    fun formatGap(ms: Int): String {
        if (ms == 0) return "0.000"
        val sign = if (ms > 0) "+" else "−"
        val magnitude = abs(ms)
        val body = if (magnitude < MS_PER_MINUTE) {
            "${magnitude / MS_PER_SECOND}.${(magnitude % MS_PER_SECOND).toString().padStart(FRACTION_DIGITS, '0')}"
        } else {
            format(magnitude)
        }
        return sign + body
    }
}
