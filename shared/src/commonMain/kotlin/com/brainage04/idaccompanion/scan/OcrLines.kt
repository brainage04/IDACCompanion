package com.brainage04.idaccompanion.scan

data class OcrLine(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int)

private const val OVERLAP_THRESHOLD = 0.5f
private const val ROW_OVERLAP_THRESHOLD = 0.5f
private const val BRUTE_FORCE_CLUSTER_LIMIT = 12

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

private fun independentSet(cluster: List<OcrLine>): List<OcrLine> {
    if (cluster.size > BRUTE_FORCE_CLUSTER_LIMIT) {
        val chosen = mutableListOf<OcrLine>()
        for (line in cluster.sortedBy(::area)) {
            if (chosen.none { sameSpot(it, line) }) chosen += line
        }
        return chosen.sortedBy { cluster.indexOf(it) }
    }
    var best = emptyList<OcrLine>()
    var bestScore = -1
    for (mask in 1 until (1 shl cluster.size)) {
        val candidate = cluster.filterIndexed { index, _ -> mask and (1 shl index) != 0 }
        if (candidate.indices.any { i -> candidate.indices.any { j -> j > i && sameSpot(candidate[i], candidate[j]) } }) continue
        val score = candidate.sumOf { ocrLineScore(it.text) }
        if (candidate.size > best.size || candidate.size == best.size && score > bestScore) {
            best = candidate
            bestScore = score
        }
    }
    return best
}

private fun labelled(line: OcrLine, label: String?): OcrLine =
    if (label.isNullOrEmpty() || ocrLineLabel(line.text) != null) line else line.copy(text = "$label ${line.text}")

private fun better(candidate: OcrLine, current: OcrLine): Boolean {
    val candidateTimes = ocrValidTimeCount(candidate.text)
    val currentTimes = ocrValidTimeCount(current.text)
    if (candidateTimes != currentTimes) return candidateTimes > currentTimes
    val candidateScore = ocrLineScore(candidate.text)
    val currentScore = ocrLineScore(current.text)
    if (candidateScore != currentScore) return candidateScore > currentScore
    return candidate.text.length > current.text.length
}

private fun resolveCluster(cluster: List<OcrLine>): List<OcrLine> {
    val label = cluster.firstNotNullOfOrNull { ocrLineLabel(it.text) }
    val independent = independentSet(cluster)
    if (independent.size > 1) {
        val finishEvidence = cluster.filter { ocrLineHasFinishEvidence(it.text) }
            .maxByOrNull { ocrValidTimeCount(it.text) }
        if (finishEvidence != null && independent.none { ocrLineLabel(it.text) != null }) {
            val evidenceTimes = ocrAllTimes(finishEvidence.text).toSet()
            val orderedIndependent = orderOcrLines(independent)
            val finishMs = ocrFinishTime(finishEvidence.text)
            val singleChildren = orderedIndependent.filter { ocrAllTimes(it.text).size == 1 }
            val finishChild = if (finishMs != null) {
                singleChildren.firstOrNull { ocrAllTimes(it.text).single() == finishMs }
                    ?: singleChildren.filter { kotlin.math.abs(ocrAllTimes(it.text).single() - finishMs) <= FINISH_MATCH_TOLERANCE_MS }
                        .minByOrNull { kotlin.math.abs(ocrAllTimes(it.text).single() - finishMs) }
            } else {
                null
            }
            val extras = orderedIndependent.filter { child ->
                child != finishChild && ocrAllTimes(child.text).any { it !in evidenceTimes }
            }
            return listOf(finishEvidence) + extras
        }
        val childTimes = independent.sumOf { ocrValidTimeCount(it.text) }
        val spanningTimes = cluster.maxOfOrNull { ocrValidTimeCount(it.text) } ?: 0
        val sectionLabel = cluster.firstNotNullOfOrNull { ocrSectionLabel(it.text) }
        val exclusion = cluster.firstNotNullOfOrNull { ocrExclusionFor(it.text) }
        val markerLine = cluster.maxByOrNull { ocrTokenSequence(it.text).size }?.takeIf { ocrTokenSequence(it.text).isNotEmpty() }
        val tokenQueues = mutableMapOf<Int, ArrayDeque<OcrTokenInfo>>()
        if (markerLine != null) {
            for ((ms, tokenInfo) in ocrTokenSequence(markerLine.text)) {
                tokenQueues.getOrPut(ms) { ArrayDeque() }.addLast(tokenInfo)
            }
        }
        val orderedChildren = orderOcrLines(independent)
        val childInfos = orderedChildren.map { line ->
            ocrWholeTimeMs(line.text)?.let { ms -> tokenQueues[ms]?.removeFirstOrNull() }
        }
        fun ownLabel(line: OcrLine): Boolean = ocrLineLabel(line.text) != null
        fun childExcluded(index: Int): Boolean =
            !ownLabel(orderedChildren[index]) && childInfos[index]?.excluded == true
        fun childLabel(index: Int): String? {
            val line = orderedChildren[index]
            if (ownLabel(line)) return null
            childInfos[index]?.let { return it.label }
            val ms = ocrWholeTimeMs(line.text)
            return if (exclusion != null && ms == exclusion.second) exclusion.first else sectionLabel
        }
        val children = orderedChildren.indices
            .filterNot { childExcluded(it) }
            .map { labelled(orderedChildren[it], childLabel(it)) }
        if (childTimes > 0) {
            if (childTimes > spanningTimes) return children
            if (childTimes == spanningTimes && independent.all { ocrValidTimeCount(it.text) > 0 } && children.isNotEmpty()) {
                return children
            }
        }
        if (spanningTimes == 0 && independent.all { ocrIsCompleteField(it.text) } && children.isNotEmpty()) {
            return children
        }
    }
    var best = cluster.first()
    for (candidate in cluster.drop(1)) {
        if (better(candidate, best)) best = candidate
    }
    if (ocrLineHasFinishEvidence(best.text) && ocrFinishTime(best.text) != null) return listOf(best)
    val finishLine = cluster.firstOrNull { ocrLineHasFinishEvidence(it.text) }
    val finishMs = finishLine?.let { ocrFinishTime(it.text) }
    val finishLabel = finishLine?.let { ocrLineLabel(it.text) }
    if (finishLine != null && best != finishLine) {
        if (finishMs == null) {
            if (finishLabel != null && ocrWholeTimeMs(best.text) != null && ocrValidTimeCount(finishLine.text) == 0) {
                return listOf(labelled(best, finishLabel))
            }
            return listOf(finishLine, best)
        }
        if (finishLabel != null) {
            val labelledText = ocrLabelTimeToken(best.text, finishLabel, finishMs)
            if (labelledText != null) return listOf(best.copy(text = labelledText))
            if (ocrIncludedTimes(best.text).any { it == finishMs }) return listOf(best)
        }
        return listOf(finishLine, best)
    }
    return listOf(labelled(best, finishLabel ?: label))
}

private fun verticalOverlap(a: OcrLine, b: OcrLine): Float {
    val aHeight = a.bottom - a.top
    val bHeight = b.bottom - b.top
    if (aHeight <= 0 || bHeight <= 0) return if (a.top == b.top) 1f else 0f
    val overlap = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
    if (overlap <= 0) return 0f
    return overlap.toFloat() / minOf(aHeight, bHeight)
}

fun orderOcrLines(lines: List<OcrLine>): List<OcrLine> {
    val sorted = lines.sortedWith(compareBy({ it.top + it.bottom }, { it.left }))
    val rows = mutableListOf<MutableList<OcrLine>>()
    for (line in sorted) {
        val row = rows.lastOrNull()
        if (row != null && row.any { verticalOverlap(it, line) > ROW_OVERLAP_THRESHOLD }) {
            row += line
        } else {
            rows += mutableListOf(line)
        }
    }
    return rows.flatMap { row -> row.sortedBy { it.left } }
}

fun reconcileOcrLines(primary: List<OcrLine>, secondary: List<OcrLine>): List<String> {
    val all = primary + secondary
    val used = BooleanArray(all.size)
    val resolved = mutableListOf<OcrLine>()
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
        resolved += resolveCluster(cluster)
    }
    return orderOcrLines(resolved).map { it.text }
}
