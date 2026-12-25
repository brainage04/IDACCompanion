package com.brainage04.idaccompanion

import com.brainage04.idaccompanion.domain.GapMath
import com.brainage04.idaccompanion.domain.LapTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class LapTimeAndGapTest {
    @Test
    fun `parses SEGA notation and the app notation to the same milliseconds`() {
        assertEquals(140_545, LapTime.parse("2'20\"545"))
        assertEquals(140_545, LapTime.parse("2:20.545"))
        assertEquals(140_500, LapTime.parse("2:20.5"))
        assertEquals(140_050, LapTime.parse("2:20.05"))
        assertEquals(59_999, LapTime.parse("0:59.999"))
        assertEquals(185_045, LapTime.parse(" 3'05\"045 "))
    }

    @Test
    fun `rejects malformed times and impossible seconds`() {
        listOf("", "2:60.000", "220.545", "2:20", "2:20.5456", "a:20.545", "2:2x.545", "100:00.000", "-2:20.545").forEach {
            assertNull(LapTime.parse(it), it)
        }
    }

    @Test
    fun `formats a time so that parsing it returns the same value`() {
        listOf(0, 1, 999, 1_000, 59_999, 60_000, 140_545, 599_999).forEach { ms ->
            assertEquals(ms, LapTime.parse(LapTime.format(ms)), "$ms")
        }
        assertEquals("2:20.545", LapTime.format(140_545))
        assertEquals("0:05.007", LapTime.format(5_007))
        assertFailsWith<IllegalArgumentException> { LapTime.format(-1) }
    }

    @Test
    fun `gaps carry a sign and switch to minutes past a minute`() {
        assertEquals("+1.234", LapTime.formatGap(1_234))
        assertEquals("−0.056", LapTime.formatGap(-56))
        assertEquals("0.000", LapTime.formatGap(0))
        assertEquals("+0.001", LapTime.formatGap(1))
        assertEquals("+1:02.003", LapTime.formatGap(62_003))
        assertEquals("−1:00.000", LapTime.formatGap(-60_000))
    }

    @Test
    fun `gap to the record and the top cutoff on a full board`() {
        val board = IntArray(150) { 140_000 + it * 100 }
        val gap = assertNotNull(GapMath.compute(142_345, board))
        assertEquals(140_000, gap.worldRecordMs)
        assertEquals(2_345, gap.toWorldRecordMs)
        assertEquals(149_900, gap.topCutoffMs)
        assertEquals(142_345 - 149_900, gap.toTopCutoffMs)
        assertEquals(25, gap.rank, "24 records are strictly faster")
        assertEquals(150, gap.boardSize)
    }

    @Test
    fun `an equal time takes the same place as the record it ties`() {
        val gap = assertNotNull(GapMath.compute(140_100, intArrayOf(140_000, 140_100, 140_100, 140_200)))
        assertEquals(2, gap.rank)
        assertEquals(0, GapMath.compute(140_000, intArrayOf(140_000, 140_100))!!.toWorldRecordMs)
        assertEquals(1, GapMath.compute(139_999, intArrayOf(140_000, 140_100))!!.rank)
    }

    @Test
    fun `a time slower than every listed record has no place and a short board has no cutoff`() {
        val gap = assertNotNull(GapMath.compute(200_000, intArrayOf(140_000, 141_000, 142_000)))
        assertNull(gap.rank)
        assertNull(gap.topCutoffMs)
        assertNull(gap.toTopCutoffMs)
        assertNull(GapMath.compute(1, IntArray(0)))
    }

    @Test
    fun `a time at the exact top cutoff is not faster than it`() {
        val board = IntArray(100) { 140_000 + it * 10 }
        val gap = assertNotNull(GapMath.compute(board[99], board))
        assertEquals(0, gap.toTopCutoffMs)
        assertEquals(100, gap.rank)
    }
}
