package com.brainage04.idaccompanion

import com.brainage04.idaccompanion.catalog.Catalog
import com.brainage04.idaccompanion.catalog.CatalogFilter
import com.brainage04.idaccompanion.catalog.CatalogFormatException
import com.brainage04.idaccompanion.catalog.EntryKind
import com.brainage04.idaccompanion.catalog.IntKey
import com.brainage04.idaccompanion.catalog.StrKey
import com.brainage04.idaccompanion.catalog.makers
import com.brainage04.idaccompanion.catalog.normalizeSearch
import com.brainage04.idaccompanion.catalog.search
import com.brainage04.idaccompanion.domain.CourseName
import com.brainage04.idaccompanion.sega.SegaJson
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class CatalogTest {
    private fun titles(filter: CatalogFilter) = catalog.search(filter).map { it.title }

    @Test
    fun `the packed catalog holds every course car and track in const json`() {
        assertEquals(constJson.currentVersion, catalog.gameVersion)
        val byKind = catalog.entries.groupBy { it.kind }
        assertEquals(52, byKind.getValue(EntryKind.Course).size)
        assertEquals(61, byKind.getValue(EntryKind.Car).size)
        assertEquals(29, byKind.getValue(EntryKind.Music).size)
        assertEquals(constJson.course.map { it.id }.toSet(), byKind.getValue(EntryKind.Course).map { it.id }.toSet())
        assertEquals(constJson.car.map { it.id }.toSet(), byKind.getValue(EntryKind.Car).map { it.id }.toSet())
    }

    @Test
    fun `car class masks match the style ids in const json`() {
        for (car in constJson.car) {
            val entry = assertNotNull(catalog.find(EntryKind.Car, car.id))
            val expected = car.styleIds.map { listOf("DH", "AR", "HC")[it ushr 16] }.toSet()
            assertEquals(expected, entry.classCodes.toSet(), car.name)
            assertEquals(car.styleIds.sorted().joinToString(","), entry.text(StrKey.STYLE_IDS))
        }
    }

    @Test
    fun `a car code finds its car and a driver finds the cars they drive`() {
        val ae86 = constJson.car.filter { "AE86" in it.name }.map { it.name.split(Regex("\\s+")).joinToString(" ") }
        assertEquals(3, ae86.size)
        assertEquals(ae86.toSet(), titles(CatalogFilter("ae86")).toSet())
        val takumi = titles(CatalogFilter("takumi"))
        assertTrue("SPRINTER TRUENO GT-APEX (AE86)" in takumi, "driver found through the romanized character name")
        assertEquals(
            titles(CatalogFilter("takumi", kind = EntryKind.Car)),
            titles(CatalogFilter("藤原拓海", kind = EntryKind.Car)),
            "the Japanese name finds the same cars",
        )
        val mentionedRouteIds = SegaJson.parseToJsonElement(constJsonText).jsonObject.getValue("view_course").jsonArray
            .filter { "藤原拓海" in it.jsonObject.getValue("text").jsonPrimitive.content }
            .flatMap { row -> row.jsonObject.getValue("route").jsonArray.map { it.jsonPrimitive.int } }
            .toSet()
        assertTrue(mentionedRouteIds.isNotEmpty())
        assertEquals(
            mentionedRouteIds,
            catalog.search(CatalogFilter("藤原拓海", kind = EntryKind.Course)).map { it.id }.toSet(),
            "the Japanese name also matches the courses whose Japanese text mentions him",
        )
        assertTrue("SPRINTER TRUENO GT-APEX (AE86)" in titles(CatalogFilter("takumi fujiwara")), "every word narrows to his car")
        assertEquals(titles(CatalogFilter("takumi fujiwara")), titles(CatalogFilter("fujiwara  TAKUMI")), "token order and case do not matter")
    }

    @Test
    fun `a maker search returns every car of that maker`() {
        val toyota = constJson.car.count { it.maker == "TOYOTA" }
        assertEquals(toyota, catalog.search(CatalogFilter("toyota", kind = EntryKind.Car)).size)
        assertEquals(toyota, catalog.search(CatalogFilter(maker = "Toyota")).size)
        assertEquals(constJson.car.map { it.maker }.distinct().size, catalog.makers().size)
        assertEquals(1, catalog.search(CatalogFilter("initial d", kind = EntryKind.Car)).size, "the 頭文字D maker is searchable in English")
    }

    @Test
    fun `weather direction class and location all find courses`() {
        val snow = constJson.course.count { "（雪）" in it.name }
        assertEquals(snow, catalog.search(CatalogFilter("snow", kind = EntryKind.Course)).size)
        assertEquals(constJson.course.count { "（雨）" in it.name }, catalog.search(CatalogFilter("rain", kind = EntryKind.Course)).size)
        val downhill = constJson.course.filter { "下り" in it.name }.map { it.id }
        val downhillHits = catalog.search(CatalogFilter("downhill", kind = EntryKind.Course)).map { it.id }
        assertEquals(downhill.toSet(), downhillHits.take(downhill.size).toSet(), "routes named downhill come before those whose description mentions it")
        assertTrue(catalog.search(CatalogFilter("caldera lake")).all { "秋名湖" in it.titleJa }, "the English description is searchable")
        assertTrue(catalog.search(CatalogFilter("caldera lake")).isNotEmpty())
        assertEquals(constJson.course.count { "下り" in it.name }, catalog.search(CatalogFilter("kudari", kind = EntryKind.Course)).size, "romanized direction")
        assertEquals(constJson.course.count { it.routeClass == "HC" }, catalog.search(CatalogFilter(kind = EntryKind.Course, classCode = "HC")).size)
        assertTrue(catalog.search(CatalogFilter("akina snow downhill")).all { it.kind == EntryKind.Course })
        assertEquals(listOf("Mt. Akina (Snow) – Downhill"), titles(CatalogFilter("akina snow downhill")))
        val akinaHits = catalog.search(CatalogFilter("秋名")).map { it.key }.toSet()
        constJson.course.filter { it.name.startsWith("秋名") }.forEach { assertTrue("${EntryKind.Course.ordinal}:${it.id}" in akinaHits, it.name) }
    }

    @Test
    fun `width case and kana variants find the same entries`() {
        val expected = titles(CatalogFilter("snow"))
        assertTrue(expected.isNotEmpty())
        assertEquals(expected, titles(CatalogFilter("ＳＮＯＷ")))
        assertEquals(expected, titles(CatalogFilter("SnOw")))
        assertEquals(titles(CatalogFilter("らんえぼ")), titles(CatalogFilter("ランエボ")), "katakana and hiragana fold together")
        assertTrue(titles(CatalogFilter("ランエボ")).isNotEmpty())
    }

    @Test
    fun `title matches rank before matches in other fields`() {
        val results = catalog.search(CatalogFilter("silvia"))
        val firstOther = results.indexOfFirst { !normalizeSearch(it.title).contains("silvia") }
        val lastTitle = results.indexOfLast { normalizeSearch(it.title).contains("silvia") }
        assertTrue(lastTitle >= 0)
        assertTrue(firstOther == -1 || firstOther > lastTitle, "all title hits come first")
    }

    @Test
    fun `an empty query lists everything in catalog order and filters narrow it`() {
        assertEquals(catalog.size, catalog.search(CatalogFilter()).size)
        assertEquals(catalog.entries.map { it.key }, catalog.search(CatalogFilter()).map { it.key })
        assertEquals(29, catalog.search(CatalogFilter(kind = EntryKind.Music)).size)
        assertTrue(catalog.search(CatalogFilter("no such thing anywhere")).isEmpty())
    }

    @Test
    fun `soundtrack credits are searchable`() {
        val tracks = SegaJson.parseToJsonElement(constJsonText).jsonObject.getValue("music").jsonArray
        assertEquals(29, tracks.size)
        for (track in tracks) {
            for (field in listOf("music_name", "artist_name", "lyricist_name", "composer_name")) {
                val value = track.jsonObject.getValue(field).jsonPrimitive.content
                val hits = catalog.search(CatalogFilter(value, kind = EntryKind.Music))
                assertTrue(hits.any { it.number(IntKey.ORDER) != null && it.id == track.jsonObject.getValue("order_no").jsonPrimitive.int }, "$field '$value'")
            }
        }
    }

    /** The packed haystack must hold every text field a detail screen shows, so no text match can be dropped. */
    @Test
    fun `every displayed field of every entry is inside its search haystack`() {
        val singleFields = listOf(
            StrKey.TITLE, StrKey.TITLE_JA, StrKey.MAKER, StrKey.DRIVE, StrKey.TRANSMISSION, StrKey.BASE_STYLE, StrKey.LOCATION_EN,
            StrKey.WEATHER, StrKey.DIRECTION, StrKey.DESCRIPTION, StrKey.ARTIST, StrKey.LYRICIST, StrKey.COMPOSER, StrKey.VERSION,
        )
        val listFields = listOf(StrKey.CHARACTERS_JA to "、", StrKey.CHARACTERS_EN to ", ", StrKey.COLORS to "、")
        for (entry in catalog.entries) {
            val haystack = entry.text(StrKey.HAYSTACK)
            for (key in singleFields) {
                val value = normalizeSearch(entry.text(key))
                assertTrue(haystack.contains(value), "${entry.key} ${entry.title}: field $key '$value' missing from the haystack")
            }
            for ((key, separator) in listFields) {
                for (part in entry.text(key).split(separator).filter { it.isNotEmpty() }) {
                    assertTrue(haystack.contains(normalizeSearch(part)), "${entry.key} ${entry.title}: '$part' (field $key) missing")
                }
            }
            for (code in entry.classCodes) assertTrue(haystack.contains(code.lowercase()))
            val translated = buildList {
                addAll(entry.classCodes.map(glossary::className))
                when (entry.kind) {
                    EntryKind.Course -> {
                        add(glossary.courseTitle(entry.titleJa))
                        add(glossary.weather(CourseName.parse(entry.titleJa).weather))
                        add(glossary.courseDescription(entry.text(StrKey.DESCRIPTION)))
                    }
                    EntryKind.Car -> {
                        add(glossary.maker(entry.text(StrKey.MAKER)))
                        add(glossary.driveName(entry.text(StrKey.DRIVE)))
                        add(glossary.transmission(entry.text(StrKey.TRANSMISSION)))
                    }
                    EntryKind.Music -> Unit
                }
                if (entry.kind != EntryKind.Music) add(glossary.baseStyle(entry.text(StrKey.BASE_STYLE)))
            }
            for (text in translated.flatMap { listOf(it.en, it.ja) }) {
                assertTrue(haystack.contains(normalizeSearch(text)), "${entry.key} ${entry.title}: '$text' missing from the haystack")
            }
        }
    }

    @Test
    fun `entries carry the facts from const json`() {
        val akagiSnow = assertNotNull(catalog.find(EntryKind.Course, 100))
        assertEquals("赤城（雪）／下り", akagiSnow.titleJa)
        assertEquals(5_912, akagiSnow.number(IntKey.LENGTH_M))
        assertEquals(102, akagiSnow.number(IntKey.OPPOSITE_COURSE))
        assertEquals(listOf("DH"), akagiSnow.classCodes)
        val ae86 = assertNotNull(catalog.find(EntryKind.Car, 0))
        assertEquals("Toyota", ae86.text(StrKey.MAKER))
        assertEquals("Fujiwara Takumi", ae86.text(StrKey.CHARACTERS_EN))
        assertEquals(3, ae86.text(StrKey.COLORS).split('、').size)
        assertEquals(3, ae86.text(StrKey.COLOR_HEX).split(',').size)
    }

    @Test
    fun `a damaged catalog is rejected with a format error`() {
        val bytes = repoFile(CATALOG_RESOURCE).readBytes()
        assertFailsWith<CatalogFormatException> { Catalog.parse(bytes.copyOf().also { it[0] = 0 }) }
        assertFailsWith<CatalogFormatException> { Catalog.parse(bytes + byteArrayOf(0)) }
        assertFailsWith<CatalogFormatException> { Catalog.parse(bytes.copyOf().also { it[5] = 9 }) }
    }

    @Test
    fun `search normalization matches the packer for every packed source string`() {
        val rows = repoFile("data/normalize-golden.tsv").readLines(Charsets.UTF_8).filter { it.isNotEmpty() }
        assertTrue(rows.size > 500)
        for (row in rows) {
            val (input, expected) = row.split('\t', limit = 2)
            assertEquals(expected, normalizeSearch(input), "normalizing '$input'")
        }
    }

    @Test
    fun `the names resource is a copy of data names json`() {
        assertContentEquals(repoFile("data/names.json").readBytes(), repoFile(NAMES_RESOURCE).readBytes())
    }
}
