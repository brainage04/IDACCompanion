package com.brainage04.idaccompanion

import com.brainage04.idaccompanion.catalog.EntryKind
import com.brainage04.idaccompanion.catalog.StrKey
import com.brainage04.idaccompanion.domain.Bilingual
import com.brainage04.idaccompanion.domain.CourseName
import com.brainage04.idaccompanion.domain.DisplayLanguage
import com.brainage04.idaccompanion.domain.Weather
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class DisplayLanguageTest {
    private val akina = Bilingual("Mt. Akina", "秋名")

    @Test
    fun `both puts english and japanese side by side and each language alone shows its own`() {
        assertEquals("Mt. Akina · 秋名", akina.render(DisplayLanguage.Both))
        assertEquals("Mt. Akina", akina.render(DisplayLanguage.English))
        assertEquals("秋名", akina.render(DisplayLanguage.Japanese))
    }

    @Test
    fun `text that is the same in both languages shows once`() {
        val code = Bilingual.same("AE86")
        DisplayLanguage.entries.forEach { assertEquals("AE86", code.render(it)) }
    }

    @Test
    fun `an empty half falls back to the other half`() {
        assertEquals("秋名", Bilingual("", "秋名").render(DisplayLanguage.English))
        assertEquals("Mt. Akina", Bilingual("Mt. Akina", "").render(DisplayLanguage.Japanese))
        assertEquals("Mt. Akina", Bilingual("Mt. Akina", "").render(DisplayLanguage.Both))
    }

    @Test
    fun `the primary line is japanese only in japanese mode`() {
        assertEquals("Mt. Akina", akina.primary(DisplayLanguage.Both))
        assertEquals("Mt. Akina", akina.primary(DisplayLanguage.English))
        assertEquals("秋名", akina.primary(DisplayLanguage.Japanese))
    }

    @Test
    fun `course titles carry sega's own japanese name`() {
        val snow = glossary.courseTitle("秋名（雪）／下り")
        assertEquals("Mt. Akina (Snow) – Downhill", snow.en)
        assertEquals("秋名（雪）／下り", snow.ja)
        assertEquals("秋名／下り", glossary.courseTitle("秋名／下り").ja, "clear weather has no parentheses")
    }

    @Test
    fun `every course in the catalog round trips its japanese title`() {
        catalog.entries.filter { it.kind == EntryKind.Course }.forEach { entry ->
            assertEquals(entry.titleJa, glossary.courseTitle(entry.titleJa).ja)
            assertEquals(entry.title, glossary.courseTitle(entry.titleJa).en, "the packed english title and the glossary agree for ${entry.titleJa}")
        }
    }

    @Test
    fun `weather direction class maker drive and transmission each have both languages`() {
        assertEquals(Bilingual("Clear", "晴れ"), glossary.weather(Weather.Clear))
        assertEquals(Bilingual("Snow", "雪"), glossary.weather(Weather.Snow))
        assertEquals(Bilingual("Downhill", "下り"), glossary.direction("下り"))
        assertEquals(Bilingual("Downhill", "ダウンヒル"), glossary.className("DH"))
        assertEquals(Bilingual("Hill climb", "ヒルクライム"), glossary.className("HC"))
        assertEquals(Bilingual("Toyota", "トヨタ"), glossary.maker("Toyota"))
        assertEquals(Bilingual("5 speed", "5速"), glossary.transmission("5 speed"))
        assertEquals(Bilingual("High speed", "高速"), glossary.baseStyle("High speed"))
        assertTrue(glossary.driveName("FR").ja.startsWith("FR"))
    }

    @Test
    fun `every maker transmission and class in the catalog has a japanese form`() {
        val cars = catalog.entries.filter { it.kind == EntryKind.Car }
        cars.forEach { car ->
            val maker = glossary.maker(car.text(StrKey.MAKER))
            if (maker.en != "Initial D") assertNotEquals(maker.en, maker.ja, "maker ${maker.en}")
            val transmission = glossary.transmission(car.text(StrKey.TRANSMISSION))
            if (transmission.en != "CVT") assertNotEquals(transmission.en, transmission.ja, "transmission ${transmission.en}")
            car.classCodes.forEach { assertNotEquals(glossary.className(it).en, glossary.className(it).ja) }
        }
    }

    @Test
    fun `course descriptions have an english text for every japanese description sega publishes`() {
        val described = catalog.entries.filter { it.kind == EntryKind.Course && it.text(StrKey.DESCRIPTION).isNotEmpty() }
        assertTrue(described.isNotEmpty())
        described.forEach { course ->
            val text = glossary.courseDescription(course.text(StrKey.DESCRIPTION))
            assertNotEquals(text.en, text.ja, "no english description for ${course.titleJa}")
            assertEquals(course.text(StrKey.DESCRIPTION), text.ja)
        }
    }

    @Test
    fun `an unmapped course description is returned unchanged`() {
        val unknown = glossary.courseDescription("新コースの説明")
        assertEquals(Bilingual("新コースの説明", "新コースの説明"), unknown)
    }

    @Test
    fun `parsed course names rebuild sega's japanese string`() {
        constJson.course.forEach { assertEquals(it.name, glossary.courseTitle(CourseName.parse(it.name)).ja) }
    }
}
