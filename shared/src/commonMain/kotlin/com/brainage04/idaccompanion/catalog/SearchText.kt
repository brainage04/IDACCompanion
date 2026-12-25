package com.brainage04.idaccompanion.catalog

import com.brainage04.idaccompanion.platform.nfkc

private const val HIRAGANA_SHIFT = 0x60
private const val KATAKANA_FIRST = 0x30A1
private const val KATAKANA_LAST = 0x30F6
private const val MIDDLE_DOT = '・'

/**
 * Search normalization. `scripts/pack_catalog.py` applies the same rules when it builds the packed haystacks:
 * NFKC, lower case, katakana folded to hiragana, middle dots as spaces, whitespace collapsed.
 * `data/normalize-golden.tsv` pins both implementations to the same output.
 */
fun normalizeSearch(text: String): String {
    val folded = nfkc(text).lowercase()
    val out = StringBuilder(folded.length)
    var pendingSpace = false
    for (ch in folded) {
        val mapped = when {
            ch.code in KATAKANA_FIRST..KATAKANA_LAST -> (ch.code - HIRAGANA_SHIFT).toChar()
            ch == MIDDLE_DOT -> ' '
            else -> ch
        }
        if (mapped.isWhitespace()) {
            pendingSpace = out.isNotEmpty()
        } else {
            if (pendingSpace) out.append(' ')
            pendingSpace = false
            out.append(mapped)
        }
    }
    return out.toString()
}
