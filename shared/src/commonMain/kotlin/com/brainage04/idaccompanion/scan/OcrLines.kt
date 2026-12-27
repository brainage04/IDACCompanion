package com.brainage04.idaccompanion.scan

/** One OCR text line with its pixel bounds, used to drop duplicate readings of the same physical text. */
data class OcrLine(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int)

private fun overlapFraction(a: OcrLine, b: OcrLine): Float {
    val width = minOf(a.right, b.right) - maxOf(a.left, b.left)
    val height = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
    if (width <= 0 || height <= 0) return 0f
    val areaA = (a.right - a.left).toLong() * (a.bottom - a.top)
    val areaB = (b.right - b.left).toLong() * (b.bottom - b.top)
    val smaller = minOf(areaA, areaB)
    if (smaller <= 0) return 0f
    return (width.toLong() * height) / smaller.toFloat()
}

/** Keeps the primary recognizer's line whenever a second recognizer reads the same spot, and adds the rest. */
fun reconcileOcrLines(primary: List<OcrLine>, secondary: List<OcrLine>): List<String> {
    val kept = primary.toMutableList()
    for (line in secondary) {
        if (kept.any { it.text == line.text || overlapFraction(it, line) > 0.5f }) continue
        kept += line
    }
    return kept.map { it.text }
}
