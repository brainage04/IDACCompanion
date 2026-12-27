package com.brainage04.idaccompanion.scan

data class OcrLine(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int)

private const val OVERLAP_THRESHOLD = 0.5f

private fun area(line: OcrLine): Long = (line.right - line.left).toLong() * (line.bottom - line.top)

private fun overlapFraction(a: OcrLine, b: OcrLine): Float {
    val width = minOf(a.right, b.right) - maxOf(a.left, b.left)
    val height = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
    if (width <= 0 || height <= 0) return 0f
    val smaller = minOf(area(a), area(b))
    if (smaller <= 0) return 0f
    return (width.toLong() * height) / smaller.toFloat()
}

private fun sameSpot(a: OcrLine, b: OcrLine): Boolean =
    overlapFraction(a, b) > OVERLAP_THRESHOLD || (a.text == b.text && area(a) == 0L && area(b) == 0L)

fun reconcileOcrLines(primary: List<OcrLine>, secondary: List<OcrLine>): List<String> {
    val all = primary + secondary
    val used = BooleanArray(all.size)
    val result = mutableListOf<String>()
    for (index in all.indices) {
        if (used[index]) continue
        val cluster = mutableListOf(all[index])
        used[index] = true
        var added = true
        while (added) {
            added = false
            for (other in all.indices) {
                if (used[other] || cluster.none { sameSpot(it, all[other]) }) continue
                cluster += all[other]
                used[other] = true
                added = true
            }
        }
        var best = cluster.first()
        var bestScore = ocrLineScore(best.text)
        for (candidate in cluster.drop(1)) {
            val score = ocrLineScore(candidate.text)
            if (score > bestScore) {
                best = candidate
                bestScore = score
            }
        }
        result += best.text
    }
    return result
}
