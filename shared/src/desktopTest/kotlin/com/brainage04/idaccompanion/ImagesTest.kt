@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.brainage04.idaccompanion

import com.brainage04.idaccompanion.catalog.EntryKind
import com.brainage04.idaccompanion.catalog.IntKey
import com.brainage04.idaccompanion.platform.FetchResult
import com.brainage04.idaccompanion.platform.Fetcher
import com.brainage04.idaccompanion.sega.ImageRepository
import com.brainage04.idaccompanion.sega.SegaException
import com.brainage04.idaccompanion.sega.SegaImages
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class ImagesTest {
    private class PictureFetcher(private val pictures: Map<String, ByteArray>, private val status: Int = 200) : Fetcher {
        val requests = mutableListOf<String>()

        override suspend fun get(url: String): FetchResult {
            requests += url
            val body = pictures.entries.firstOrNull { url.endsWith(it.key) }?.value ?: return FetchResult(404, ByteArray(0))
            return FetchResult(status, body)
        }
    }

    @Test
    fun `picture paths follow the page scripts of SEGA's site`() {
        assertEquals("/inidac/images/car/0/front_00.jpg", SegaImages.carFront(0, 0))
        assertEquals("/inidac/images/car/515/rear_12.jpg", SegaImages.carRear(515, 12))
        assertEquals("/inidac/\$site/images/course/12_0.jpg", SegaImages.courseMap(12))
        assertEquals("/inidac/\$site/images/course/12_3.jpg", SegaImages.coursePhoto(12, 3))
        assertEquals("/inidac/images/manga/12.jpg", SegaImages.courseManga(12))
        assertEquals("/inidac/ranking-images/title/abc.png", SegaImages.title("abc"))
        assertEquals("/inidac/event/assets/saikyo4th.jpg", SegaImages.eventBanner("saikyo4th"))
        assertFailsWith<IllegalArgumentException> { SegaImages.coursePhoto(12, 4) }
    }

    @Test
    fun `a route pair shares the pictures filed under its lower course id`() {
        assertEquals(12, SegaImages.courseKey(14, 12))
        assertEquals(12, SegaImages.courseKey(12, 14))
        assertEquals(7, SegaImages.courseKey(7, -1))
        assertEquals(7, SegaImages.courseKey(7, null))
    }

    @Test
    fun `the key of every course is the first route of its view_course row in const json`() {
        val view = Json.parseToJsonElement(constJsonText).jsonObject.getValue("view_course").jsonArray
        val firstRouteByCourse = buildMap {
            view.forEach { row ->
                val routes = row.jsonObject.getValue("route").jsonArray.map { it.jsonPrimitive.int }
                routes.forEach { put(it, routes.first()) }
            }
        }
        val courses = catalog.entries.filter { it.kind == EntryKind.Course }
        assertEquals(constJson.course.size, courses.size)
        courses.forEach { course ->
            assertEquals(firstRouteByCourse.getValue(course.id), SegaImages.courseKey(course.id, course.number(IntKey.OPPOSITE_COURSE)), course.titleJa)
        }
    }

    @Test
    fun `a picture is downloaded once and read from disk afterwards`() = runTest {
        val disk = MemoryBlobStore()
        val bytes = byteArrayOf(1, 2, 3)
        val path = SegaImages.carFront(0, 0)
        val first = PictureFetcher(mapOf(path to bytes))
        assertContentEquals(bytes, ImageRepository(first, disk).bytes(path))
        assertEquals(1, first.requests.size)
        assertTrue(disk.files.keys.single().startsWith("images/"))

        val second = PictureFetcher(emptyMap())
        assertContentEquals(bytes, ImageRepository(second, disk).bytes(path), "a new process reads the saved file")
        assertTrue(second.requests.isEmpty())
    }

    @Test
    fun `a missing picture is reported as absent and never written to disk`() = runTest {
        val disk = MemoryBlobStore()
        val fetcher = PictureFetcher(emptyMap())
        val images = ImageRepository(fetcher, disk)
        val path = SegaImages.courseManga(99)
        assertNull(images.bitmap(path))
        assertNull(images.bitmap(path))
        assertEquals(1, fetcher.requests.size, "the 404 is remembered for the session")
        assertTrue(images.isMissing(path))
        assertEquals(0, disk.writes)
    }

    @Test
    fun `a server error is thrown rather than treated as a missing picture`() = runTest {
        val path = SegaImages.carFront(0, 0)
        val images = ImageRepository(PictureFetcher(mapOf(path to ByteArray(1)), status = 503), MemoryBlobStore())
        assertFailsWith<SegaException.Http> { images.bytes(path) }
        assertTrue(!images.isMissing(path))
    }
}
