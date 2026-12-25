@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.brainage04.idaccompanion

import com.brainage04.idaccompanion.domain.CourseName
import com.brainage04.idaccompanion.domain.CourseTree
import com.brainage04.idaccompanion.domain.Weather
import com.brainage04.idaccompanion.sega.EVENT_TYPE_POINT
import com.brainage04.idaccompanion.sega.EVENT_TYPE_TIME
import com.brainage04.idaccompanion.sega.RankingQuery
import com.brainage04.idaccompanion.sega.ScoreKind
import com.brainage04.idaccompanion.sega.SegaApi
import com.brainage04.idaccompanion.sega.SegaException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class SegaApiTest {
    private val api = SegaApi(RecordedFetcher(sampleFiles()), baseUrl = "https://example.invalid/v1")

    @Test
    fun `parses the real const json`() {
        assertEquals(61, constJson.car.size)
        assertEquals(136, constJson.style.size)
        assertEquals(52, constJson.course.size)
        assertEquals(62, constJson.country.size)
        assertEquals(6, constJson.season.size)
        assertEquals(6, constJson.currentSeasonId)
        assertEquals(41, constJson.currentEventId)
        assertTrue(constJson.ttevent.any { it.id == constJson.currentEventId })
    }

    @Test
    fun `every style id is the class index shifted 16 bits plus the car id`() {
        val classes = listOf("DH", "AR", "HC")
        val styles = constJson.style.associateBy { it.id }
        for (car in constJson.car) {
            for (styleId in car.styleIds) {
                assertEquals(car.id, styleId and 0xFFFF)
                assertEquals(classes[styleId ushr 16], styles.getValue(styleId).routeClass, "style $styleId of car ${car.id}")
            }
        }
    }

    @Test
    fun `builds the leaderboard paths that SEGA's own ranking page requests`() {
        assertEquals("timeTrial/ta_course-12_area-all_car-all", RankingQuery.TimeAttack(12, null, null).path)
        assertEquals("timeTrial/ta_course-100_area-13_car-65536", RankingQuery.TimeAttack(100, 13, 65536).path)
        assertEquals("timetrialEvent/timetrial/ttevent_no-41", RankingQuery.Event(41, EVENT_TYPE_TIME).path)
        assertEquals("timetrialEvent/point/ttevent_no-16", RankingQuery.Event(16, EVENT_TYPE_POINT).path)
        assertEquals("timetrialEvent/timetrial/ttevent_no-3", RankingQuery.Event(3, "大会開催記念").path)
        assertEquals(ScoreKind.Points, RankingQuery.Event(16, EVENT_TYPE_POINT).kind)
        assertEquals(ScoreKind.LapTime, RankingQuery.Event(41, EVENT_TYPE_TIME).kind)
    }

    @Test
    fun `parses a time attack board with the first record`() = runTest {
        val board = api.board(RankingQuery.TimeAttack(12, null, null))
        assertEquals("2026/12/20 22:25:03", board.calcDate)
        assertEquals(120, board.records.size)
        val first = board.records.first()
        assertEquals(1, first.rank)
        assertEquals("Player1", first.name, "full-width letters are folded to NFKC")
        assertEquals(185_045, first.timeMs)
        assertEquals("FD3S", first.carName)
        assertEquals("DH", first.carClass)
        assertEquals("2026/09/01 12:00:00", first.updatedAt)
        assertNull(first.points)
        assertEquals(board.records.map { it.timeMs!! }, board.timesMs.toList())
        assertTrue(board.timesMs.toList().zipWithNext().all { (a, b) -> a <= b }, "SEGA lists fastest first")
    }

    @Test
    fun `parses a time attack event board that keeps the time in score`() = runTest {
        val board = api.board(RankingQuery.Event(41, EVENT_TYPE_TIME))
        assertEquals(20, board.records.size)
        assertEquals(157_947, board.records.first().timeMs)
        assertEquals("CT9Aエボ7", board.records.first().carName)
    }

    @Test
    fun `parses a point event board as points`() = runTest {
        val board = api.board(RankingQuery.Event(16, EVENT_TYPE_POINT))
        assertEquals(300_140, board.records.first().points)
        assertNull(board.records.first().timeMs)
        assertEquals(0, board.timesMs.size)
    }

    @Test
    fun `a missing leaderboard file is NotFound and other statuses carry the code`() = runTest {
        assertFailsWith<SegaException.NotFound> { api.board(RankingQuery.TimeAttack(1, null, null)) }
        val failing = SegaApi(object : com.brainage04.idaccompanion.platform.Fetcher {
            override suspend fun get(url: String) = com.brainage04.idaccompanion.platform.FetchResult(503, ByteArray(0))
        })
        assertEquals(503, assertFailsWith<SegaException.Http> { failing.const() }.status)
    }

    @Test
    fun `a board that is not SEGA's format is BadData`() = runTest {
        val broken = SegaApi(RecordedFetcher(mapOf("ta_course-12_area-all_car-all.json" to """{"calcDate":"x","records":[{"rank":"1","name":"a","record":"soon"}]}""")))
        assertFailsWith<SegaException.BadData> { broken.board(RankingQuery.TimeAttack(12, null, null)) }
        val notJson = SegaApi(RecordedFetcher(mapOf("const.json" to "<html>")))
        assertFailsWith<SegaException.BadData> { notJson.const() }
    }

    @Test
    fun `repeated requests within the cache window hit the network once`() = runTest {
        val fetcher = RecordedFetcher(sampleFiles())
        val cached = SegaApi(fetcher)
        cached.board(RankingQuery.TimeAttack(12, null, null))
        cached.board(RankingQuery.TimeAttack(12, null, null))
        assertEquals(1, fetcher.requests.size)
        cached.clearCache()
        cached.board(RankingQuery.TimeAttack(12, null, null))
        assertEquals(2, fetcher.requests.size)
    }

    @Test
    fun `splits every real course name into location weather and direction`() {
        assertEquals(CourseName("秋名", Weather.Snow, "下り"), CourseName.parse("秋名（雪）／下り"))
        assertEquals(CourseName("いろは坂", Weather.Clear, "逆走"), CourseName.parse("いろは坂／逆走"))
        constJson.course.forEach { CourseName.parse(it.name) }
    }

    @Test
    fun `the course tree groups weather variants and pairs the two directions`() {
        val tree = CourseTree.build(constJson.course)
        assertEquals(19, tree.size)
        val akina = tree.first { it.jp == "秋名" }
        assertEquals(listOf(Weather.Clear, Weather.Snow, Weather.Rain), akina.weathers)
        assertEquals(listOf(12, 14), akina.routesByWeather.getValue(Weather.Clear).map { it.courseId })
        assertEquals(listOf(92, 94), akina.routesByWeather.getValue(Weather.Rain).map { it.courseId })
        assertEquals(listOf(Weather.Clear), tree.first { it.jp == "秋名湖" }.weathers)
        assertEquals(constJson.course.size, tree.sumOf { l -> l.routesByWeather.values.sumOf { it.size } })
    }

    @Test
    fun `english titles come from the glossary`() {
        assertEquals("Mt. Akina (Snow) – Downhill", glossary.courseTitle(CourseName.parse("秋名（雪）／下り")).en)
        assertEquals("Irohazaka – Reverse", glossary.courseTitle(CourseName.parse("いろは坂／逆走")).en)
        assertEquals("Hokkaido", glossary.area("北海道").en)
        assertEquals("not mapped", glossary.area("not mapped").en, "unmapped text passes through so new SEGA content still shows")
    }

    @Test
    fun `every area event type and course location in const json has an english name`() {
        constJson.country.forEach { assertTrue(glossary.area(it.name).en != it.name, "area ${it.name}") }
        constJson.ttevent.map { it.type }.distinct().forEach { assertTrue(glossary.eventType(it).en != it, "event type $it") }
        CourseTree.build(constJson.course).forEach { assertTrue(glossary.location(it.jp).en != it.jp, "location ${it.jp}") }
        constJson.course.map { CourseName.parse(it.name).direction }.distinct().forEach { assertTrue(glossary.direction(it).en != it, "direction $it") }
    }

    @Test
    fun `const data answers the lookups the rankings browser needs`() {
        val styles = constData.stylesOf(0).map { it.routeClass }
        assertEquals(listOf("DH", "AR", "HC"), styles)
        assertNotNull(constData.route(100)).let { (location, route) ->
            assertEquals("赤城", location.jp)
            assertEquals(Weather.Snow, route.name.weather)
        }
        assertEquals(listOf(41), constData.events(6).map { it.id })
        assertEquals(listOf(EVENT_TYPE_TIME), constData.eventTypes(6))
        assertEquals(setOf(EVENT_TYPE_TIME, EVENT_TYPE_POINT), constData.eventTypes(4).toSet())
    }
}
