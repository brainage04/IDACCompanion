package com.brainage04.idaccompanion.catalog

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

@Immutable
@Serializable
data class CatalogFilter(
    val text: String = "",
    val kind: EntryKind? = null,
    /** `DH`, `AR` or `HC`: keeps courses of that class and cars that have a style in it. */
    val classCode: String? = null,
    /** English maker name as stored in [StrKey.MAKER]; keeps cars only. */
    val maker: String? = null,
)

private const val RANK_TITLE_PREFIX = 0
private const val RANK_TITLE_CONTAINS = 1
private const val RANK_HAYSTACK_ONLY = 2

/**
 * Entries whose packed haystack contains every whitespace-separated token of the query, best matches first,
 * then catalog order. The haystack holds the text fields the detail screens show (Japanese and romanized
 * names, maker, class, route, direction, weather, characters, colours, credits); course length, difficulty
 * and section lengths are shown but not searched.
 */
fun Catalog.search(filter: CatalogFilter): List<CatalogEntry> {
    val tokens = normalizeSearch(filter.text).split(' ').filter { it.isNotEmpty() }
    val classBit = filter.classCode?.let(RouteClass::bit)
    val hits = ArrayList<CatalogEntry>()
    val ranks = IntArray(size)
    for (i in 0 until size) {
        if (filter.kind != null && kind(i) != filter.kind) continue
        if (classBit != null && classMask(i) and classBit == 0) continue
        if (filter.maker != null && (kind(i) != EntryKind.Car || text(i, StrKey.MAKER) != filter.maker)) continue
        val haystack = text(i, StrKey.HAYSTACK)
        if (!tokens.all { haystack.contains(it) }) continue
        ranks[i] = if (tokens.isEmpty()) RANK_HAYSTACK_ONLY else titleRank(text(i, StrKey.TITLE_NORM), tokens)
        hits.add(entries[i])
    }
    return hits.sortedBy { ranks[it.index] }
}

private fun titleRank(title: String, tokens: List<String>): Int = when {
    title.startsWith(tokens[0]) && tokens.all { title.contains(it) } -> RANK_TITLE_PREFIX
    tokens.all { title.contains(it) } -> RANK_TITLE_CONTAINS
    else -> RANK_HAYSTACK_ONLY
}

/** Distinct car makers in catalog order. */
fun Catalog.makers(): List<String> =
    (0 until size).filter { kind(it) == EntryKind.Car }.map { text(it, StrKey.MAKER) }.distinct()
