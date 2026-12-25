package com.brainage04.idaccompanion.ui

import com.brainage04.idaccompanion.catalog.CatalogEntry
import com.brainage04.idaccompanion.catalog.EntryKind
import com.brainage04.idaccompanion.catalog.StrKey
import com.brainage04.idaccompanion.domain.Bilingual
import com.brainage04.idaccompanion.domain.Glossary

/** A course's name in English and Japanese; a car's or soundtrack's name is the same in both, as SEGA writes it. */
internal fun Glossary.title(entry: CatalogEntry): Bilingual =
    if (entry.kind == EntryKind.Course) courseTitle(entry.titleJa) else Bilingual.same(entry.title)

internal fun Glossary.maker(entry: CatalogEntry): Bilingual = maker(entry.text(StrKey.MAKER))

/** The drivers tied to a car: `Fujiwara Takumi` and `藤原拓海`. Null for a car with none. */
internal fun drivers(entry: CatalogEntry): Bilingual? {
    val ja = entry.text(StrKey.CHARACTERS_JA)
    return if (ja.isEmpty()) null else Bilingual(entry.text(StrKey.CHARACTERS_EN), ja)
}

/**
 * SEGA names paint colours in Japanese only. The English side is the colour's position, so English-only text still tells
 * the colours apart: `Colour 2`.
 */
internal fun paintName(index: Int, japanese: String): Bilingual = Bilingual("Colour ${index + 1}", japanese)

/** The paint colours of a car as (name, hex). */
internal fun paints(entry: CatalogEntry): List<Pair<String, String>> {
    val names = entry.text(StrKey.COLORS).split('、').filter { it.isNotEmpty() }
    val hexes = entry.text(StrKey.COLOR_HEX).split(',').filter { it.isNotEmpty() }
    return names.mapIndexed { index, name -> name to hexes.getOrElse(index) { "" } }
}
