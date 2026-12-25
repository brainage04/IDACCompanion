package com.brainage04.idaccompanion.sega

import androidx.compose.ui.graphics.ImageBitmap
import com.brainage04.idaccompanion.platform.BlobStore
import com.brainage04.idaccompanion.platform.Fetcher
import com.brainage04.idaccompanion.platform.nowMs
import kotlinx.coroutines.CancellationException
import org.jetbrains.compose.resources.decodeToImageBitmap

const val SEGA_SITE_URL = "https://initiald.sega.jp"

/**
 * Paths of the public images on SEGA's IDAC site, taken from the page scripts (`components.js`, `ranking.js`) that build them.
 * Every path is relative to [SEGA_SITE_URL] and returns a 404 when SEGA has no such picture.
 */
object SegaImages {
    const val COURSE_PHOTO_COUNT = 3
    private const val COLOR_DIGITS = 2

    private fun colorSuffix(colorIndex: Int) = colorIndex.toString().padStart(COLOR_DIGITS, '0')

    /** Car photo in paint colour [colorIndex] (the position in the car's colour list). */
    fun carFront(carId: Int, colorIndex: Int) = "/inidac/images/car/$carId/front_${colorSuffix(colorIndex)}.jpg"

    fun carRear(carId: Int, colorIndex: Int) = "/inidac/images/car/$carId/rear_${colorSuffix(colorIndex)}.jpg"

    /**
     * SEGA keeps one set of pictures per pair of routes (down and up, or left and right) under the lower course id.
     * [oppositeCourseId] is -1 or null for a course without a pair.
     */
    fun courseKey(courseId: Int, oppositeCourseId: Int?): Int = if (oppositeCourseId == null || oppositeCourseId < 0) courseId else minOf(courseId, oppositeCourseId)

    /** The course map with the checkpoints and section lengths (533 by 400). */
    fun courseMap(courseKey: Int) = "/inidac/\$site/images/course/${courseKey}_0.jpg"

    /** Photos 1 to [COURSE_PHOTO_COUNT] of the course (800 by 600). */
    fun coursePhoto(courseKey: Int, number: Int): String {
        require(number in 1..COURSE_PHOTO_COUNT) { "course photo $number" }
        return "/inidac/\$site/images/course/${courseKey}_$number.jpg"
    }

    fun courseManga(courseKey: Int) = "/inidac/images/manga/$courseKey.jpg"

    /** The title banner a player equipped. [titleId] is the `mytitleId` hash of a ranking record. */
    fun title(titleId: String) = "/inidac/ranking-images/title/$titleId.png"

    fun league(number: Int) = "/inidac/ranking-images/league/large/league_${number.toString().padStart(COLOR_DIGITS, '0')}.png"

    /** Banner of an official event from `event_list.json`; [name] is its `event_img`. */
    fun eventBanner(name: String) = "/inidac/event/assets/$name.jpg"
}

/** Memory ceiling for decoded pictures. A decoded 800 by 600 photo takes about 2 MB. */
private const val MAX_BITMAP_BYTES = 64L * 1024 * 1024
private const val BYTES_PER_PIXEL = 4

/**
 * Loads SEGA's pictures through a decoded-bitmap LRU in memory, then a folder on disk, then the network.
 * A saved file is used for good: the app never re-downloads a picture, which is a choice of this app, not a promise from SEGA. A 404 is remembered for the session only,
 * because SEGA adds pictures with new game versions.
 */
class ImageRepository(
    private val fetcher: Fetcher,
    private val disk: BlobStore? = null,
    private val baseUrl: String = SEGA_SITE_URL,
    private val now: () -> Long = ::nowMs,
) {
    private val bitmaps = LinkedHashMap<String, ImageBitmap>()
    private var bitmapBytes = 0L
    private val missing = HashSet<String>()

    /** The decoded picture when it is already in memory. */
    fun peek(path: String): ImageBitmap? {
        val bitmap = bitmaps.remove(path) ?: return null
        bitmaps[path] = bitmap
        return bitmap
    }

    fun isMissing(path: String): Boolean = path in missing

    /** Null when SEGA has no picture at [path]. Throws on a network failure or a picture that does not decode. */
    suspend fun bitmap(path: String): ImageBitmap? {
        peek(path)?.let { return it }
        if (path in missing) return null
        val bytes = bytes(path) ?: return null
        val bitmap = bytes.decodeToImageBitmap()
        remember(path, bitmap)
        return bitmap
    }

    /** The picture file: disk first, then SEGA. Null on a 404. */
    suspend fun bytes(path: String): ByteArray? {
        val key = diskKey(path)
        val saved = try {
            disk?.read(key)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (saved != null) return saved.bytes
        val url = baseUrl + path
        val response = fetcher.get(url)
        when {
            response.status == 404 -> {
                missing += path
                return null
            }
            response.status != 200 -> throw SegaException.Http(url, response.status)
        }
        try {
            disk?.write(key, response.body, now())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The saved copy only saves a download next time.
        }
        return response.body
    }

    private fun remember(path: String, bitmap: ImageBitmap) {
        bitmaps.remove(path)?.let { bitmapBytes -= it.width.toLong() * it.height * BYTES_PER_PIXEL }
        bitmaps[path] = bitmap
        bitmapBytes += bitmap.width.toLong() * bitmap.height * BYTES_PER_PIXEL
        while (bitmapBytes > MAX_BITMAP_BYTES && bitmaps.size > 1) {
            val oldest = bitmaps.keys.first()
            val dropped = bitmaps.remove(oldest) ?: break
            bitmapBytes -= dropped.width.toLong() * dropped.height * BYTES_PER_PIXEL
        }
    }

    private fun diskKey(path: String) = "images/" + path.removePrefix("/").replace('$', '_')
}
