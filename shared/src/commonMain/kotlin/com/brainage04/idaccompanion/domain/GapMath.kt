package com.brainage04.idaccompanion.domain

/** Number of leaderboard places the "top" cut-off refers to. */
const val TOP_CUTOFF_RANK = 100

/**
 * One personal time against one live leaderboard.
 *
 * Gaps are `personal − board`, so positive means slower. [rank] is the place the time would take on the board,
 * or null when it is slower than the last listed record ([boardSize] records are listed).
 */
data class Gap(
    val timeMs: Int,
    val worldRecordMs: Int,
    val toWorldRecordMs: Int,
    val topCutoffMs: Int?,
    val toTopCutoffMs: Int?,
    val rank: Int?,
    val boardSize: Int,
)

object GapMath {
    /** [boardTimesMs] must be sorted fastest first, as SEGA lists them. Returns null for an empty board. */
    fun compute(timeMs: Int, boardTimesMs: IntArray): Gap? {
        if (boardTimesMs.isEmpty()) return null
        val worldRecord = boardTimesMs[0]
        val cutoff = boardTimesMs.getOrNull(TOP_CUTOFF_RANK - 1)
        var faster = 0
        while (faster < boardTimesMs.size && boardTimesMs[faster] < timeMs) faster++
        val rank = if (faster < boardTimesMs.size) faster + 1 else null
        return Gap(
            timeMs = timeMs,
            worldRecordMs = worldRecord,
            toWorldRecordMs = timeMs - worldRecord,
            topCutoffMs = cutoff,
            toTopCutoffMs = cutoff?.let { timeMs - it },
            rank = rank,
            boardSize = boardTimesMs.size,
        )
    }
}
