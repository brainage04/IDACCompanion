package com.brainage04.idaccompanion.sega

import androidx.compose.runtime.Immutable
import com.brainage04.idaccompanion.domain.ConstData
import com.brainage04.idaccompanion.domain.LapTime
import com.brainage04.idaccompanion.platform.BlobStore
import com.brainage04.idaccompanion.platform.Fetcher
import com.brainage04.idaccompanion.platform.nowMs
import com.brainage04.idaccompanion.platform.nfkc
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

const val SEGA_RANKING_BASE_URL = "https://initiald.sega.jp/inidac/json/ranking/v1"

/** `event_type` SEGA's own ranking page routes to the time attack event folder. */
private const val COMMEMORATION_EVENT_TYPE = "大会開催記念"
const val EVENT_TYPE_TIME = "timetrial"
const val EVENT_TYPE_POINT = "point"

private const val CONST_FILE = "const.json"
private val FRESH_WINDOW = 5.minutes
private val MAX_STALE = 14.days
private val FRESH_WINDOW_MS = FRESH_WINDOW.inWholeMilliseconds
private val MAX_STALE_MS = MAX_STALE.inWholeMilliseconds
private const val MEMORY_CAPACITY = 96
private val CAR_CLASS_SUFFIX = Regex("""\[(DH|AR|HC)]$""")

val SegaJson = Json { ignoreUnknownKeys = true }

/** A leaderboard file under [SEGA_RANKING_BASE_URL]. Path rules follow the `datapathAux` function in SEGA's ranking.js. */
sealed interface RankingQuery {
    val path: String
    val kind: ScoreKind

    /** [areaId] null is the nationwide board; [styleId] null is every car. */
    data class TimeAttack(val courseId: Int, val areaId: Int?, val styleId: Int?) : RankingQuery {
        override val path get() = "timeTrial/ta_course-${courseId}_area-${areaId ?: "all"}_car-${styleId ?: "all"}"
        override val kind get() = ScoreKind.LapTime
    }

    data class Event(val eventId: Int, val eventType: String) : RankingQuery {
        override val path
            get() = "timetrialEvent/${if (eventType == COMMEMORATION_EVENT_TYPE) EVENT_TYPE_TIME else eventType}/ttevent_no-$eventId"
        override val kind get() = if (eventType == EVENT_TYPE_POINT) ScoreKind.Points else ScoreKind.LapTime
    }
}

enum class ScoreKind { LapTime, Points }

@Immutable
data class RankingRecord(
    val rank: Int,
    val name: String,
    val shop: String,
    val score: String,
    val timeMs: Int?,
    val points: Int?,
    val carName: String,
    val carClass: String?,
    val updatedAt: String,
    /** `mytitleId`: the hash of the title banner the player equipped, an empty string for none. */
    val titleId: String = "",
)

@Immutable
data class RankingBoard(
    val query: RankingQuery,
    val calcDate: String,
    val records: List<RankingRecord>,
) {
    /** Lap times fastest first, for gap math. Empty on a points board. */
    val timesMs: IntArray by lazy(LazyThreadSafetyMode.NONE) {
        val times = records.mapNotNull { it.timeMs }
        IntArray(times.size) { times[it] }
    }
}

sealed class SegaException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** HTTP 404: SEGA has no file for that filter combination. */
    class NotFound(val url: String) : SegaException("No leaderboard at $url")
    class Http(val url: String, val status: Int) : SegaException("HTTP $status from $url")
    class BadData(val url: String, detail: String, cause: Throwable? = null) : SegaException("Unexpected data from $url: $detail", cause)
}

/** A saved value. [fresh] is false once it is older than [FRESH_WINDOW]; it is then shown while a newer copy loads. */
class Cached<T>(val value: T, val savedAtMs: Long, val fresh: Boolean)

/**
 * SEGA's public JSON with three layers: a memory LRU, an optional [disk] folder that survives restarts, and the network.
 * [peekBoard] answers from memory without suspending. [cachedBoard] adds the disk. [board] returns a fresh copy and
 * only goes to the network when neither layer has one (or [refresh] is set).
 */
class SegaApi(
    private val fetcher: Fetcher,
    private val baseUrl: String = SEGA_RANKING_BASE_URL,
    private val disk: BlobStore? = null,
    private val now: () -> Long = ::nowMs,
) {
    private class Entry(val savedAtMs: Long, val value: Any)

    /** Insertion order is recency: an entry is removed and put back on every use, and the first key is the oldest. */
    private val memory = LinkedHashMap<String, Entry>()

    /** Files SEGA answered 404 for, and when. A combination with no file is not asked for again within the fresh window. */
    private val notFound = HashMap<String, Long>()
    private val loadMutex = Mutex()
    private val inFlight = HashMap<String, CompletableDeferred<LoadOutcome>>()

    private sealed interface LoadOutcome {
        val fromNetwork: Boolean

        class Value(val value: Any, override val fromNetwork: Boolean) : LoadOutcome
        class Failure(val error: Throwable, override val fromNetwork: Boolean) : LoadOutcome
    }

    fun clearCache() {
        memory.clear()
        notFound.clear()
    }

    suspend fun const(refresh: Boolean = false): ConstData = load(CONST_FILE, refresh, ::parseConst)

    suspend fun cachedConst(): Cached<ConstData>? = lookup(CONST_FILE, ::parseConst)

    fun peekBoard(query: RankingQuery): Cached<RankingBoard>? = peek(query.path + ".json")

    suspend fun cachedBoard(query: RankingQuery): Cached<RankingBoard>? = lookup(query.path + ".json") { url, bytes -> parseBoard(url, query, bytes.decodeToString()) }

    suspend fun board(query: RankingQuery, refresh: Boolean = false): RankingBoard =
        load(query.path + ".json", refresh) { url, bytes -> parseBoard(url, query, bytes.decodeToString()) }

    /** Data the app cannot use is refused here, before it can replace a working saved copy. */
    private fun parseConst(url: String, bytes: ByteArray): ConstData {
        val json = decode(url, bytes) { SegaJson.decodeFromString(ConstJson.serializer(), it) }
        val data = try {
            ConstData(json)
        } catch (e: IllegalStateException) {
            throw SegaException.BadData(url, e.message ?: "unknown course", e)
        }
        if (data.locations.isEmpty() || data.seasons.isEmpty()) throw SegaException.BadData(url, "no courses or no seasons")
        return data
    }

    fun parseBoard(url: String, query: RankingQuery, json: String): RankingBoard {
        val parsed = decode(url, json) { SegaJson.decodeFromString(RankingJson.serializer(), it) }
        val records = parsed.records.map { toRecord(url, query.kind, it) }
        return RankingBoard(query, parsed.calcDate, records)
    }

    private fun toRecord(url: String, kind: ScoreKind, json: RecordJson): RankingRecord {
        val rank = json.rank.toIntOrNull() ?: throw SegaException.BadData(url, "rank '${json.rank}'")
        val score = json.record ?: json.score ?: throw SegaException.BadData(url, "rank $rank has no record or score")
        val timeMs = if (kind == ScoreKind.LapTime) {
            LapTime.parse(score) ?: throw SegaException.BadData(url, "rank $rank time '$score'")
        } else {
            null
        }
        val points = if (kind == ScoreKind.Points) {
            score.toIntOrNull() ?: throw SegaException.BadData(url, "rank $rank points '$score'")
        } else {
            null
        }
        val carClass = CAR_CLASS_SUFFIX.find(json.carname)?.groupValues?.get(1)
        return RankingRecord(
            rank = rank,
            name = nfkc(json.name),
            shop = nfkc(json.shopname),
            score = score,
            timeMs = timeMs,
            points = points,
            carName = if (carClass == null) json.carname else json.carname.removeSuffix("[$carClass]"),
            carClass = carClass,
            updatedAt = json.updateDate,
            titleId = json.mytitleId,
        )
    }

    private inline fun <T> decode(url: String, text: String, block: (String) -> T): T = try {
        block(text)
    } catch (e: kotlinx.serialization.SerializationException) {
        throw SegaException.BadData(url, e.message ?: "invalid JSON", e)
    }

    private inline fun <T> decode(url: String, bytes: ByteArray, block: (String) -> T): T = decode(url, bytes.decodeToString(), block)

    private fun remember(file: String, entry: Entry) {
        memory.remove(file)
        memory[file] = entry
        if (memory.size > MEMORY_CAPACITY) memory.remove(memory.keys.first())
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T : Any> peek(file: String): Cached<T>? {
        val entry = memory.remove(file) ?: return null
        memory[file] = entry
        return Cached(entry.value as T, entry.savedAtMs, now() - entry.savedAtMs < FRESH_WINDOW_MS)
    }

    /** Memory, then disk. A disk file older than [MAX_STALE_MS], unreadable or unparsable counts as absent. */
    private suspend fun <T : Any> lookup(file: String, parse: (url: String, bytes: ByteArray) -> T): Cached<T>? {
        peek<T>(file)?.let { return it }
        val blob = try {
            disk?.read(file)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } ?: return null
        // A forced refresh can publish a newer answer while this disk read is suspended.
        peek<T>(file)?.let { return it }
        val age = now() - blob.savedAtMs
        if (age > MAX_STALE_MS) return null
        val value = try {
            parse("$baseUrl/$file", blob.bytes)
        } catch (e: SegaException.BadData) {
            return null
        }
        remember(file, Entry(blob.savedAtMs, value))
        return Cached(value, blob.savedAtMs, age < FRESH_WINDOW_MS)
    }

    private suspend fun <T : Any> load(file: String, refresh: Boolean, parse: (url: String, bytes: ByteArray) -> T): T {
        while (true) {
            if (!refresh) peek<T>(file)?.takeIf { it.fresh }?.let { return it.value }
            var leader = false
            val gate: CompletableDeferred<LoadOutcome> = loadMutex.withLock {
                if (!refresh) peek<T>(file)?.takeIf { it.fresh }?.let { return it.value }
                inFlight[file] ?: CompletableDeferred<LoadOutcome>().also {
                    leader = true
                    inFlight[file] = it
                }
            }
            if (!leader) {
                val outcome = try {
                    gate.await()
                } catch (e: CancellationException) {
                    currentCoroutineContext().ensureActive()
                    continue
                }
                if (refresh && !outcome.fromNetwork) continue
                when (outcome) {
                    is LoadOutcome.Value -> {
                        @Suppress("UNCHECKED_CAST") // the shared gate holds the value parsed for this file
                        return outcome.value as T
                    }
                    is LoadOutcome.Failure -> throw outcome.error
                }
            }
            val outcome = try {
                if (!refresh) {
                    val cached = lookup(file, parse)?.takeIf { it.fresh }
                    if (cached != null) {
                        LoadOutcome.Value(cached.value, fromNetwork = false)
                    } else {
                        val url = "$baseUrl/$file"
                        if (notFound[file]?.let { now() - it < FRESH_WINDOW_MS } == true) {
                            LoadOutcome.Failure(SegaException.NotFound(url), fromNetwork = false)
                        } else {
                            LoadOutcome.Value(fetchNetwork(file, parse), fromNetwork = true)
                        }
                    }
                } else {
                    LoadOutcome.Value(fetchNetwork(file, parse), fromNetwork = true)
                }
            } catch (e: CancellationException) {
                loadMutex.withLock { if (inFlight[file] === gate) inFlight.remove(file) }
                gate.cancel(e)
                throw e
            } catch (e: Throwable) {
                LoadOutcome.Failure(e, fromNetwork = true)
            }
            loadMutex.withLock { if (inFlight[file] === gate) inFlight.remove(file) }
            gate.complete(outcome)
            when (outcome) {
                is LoadOutcome.Value -> return outcome.value as T
                is LoadOutcome.Failure -> throw outcome.error
            }
        }
    }

    private suspend fun <T : Any> fetchNetwork(file: String, parse: (url: String, bytes: ByteArray) -> T): T {
        val url = "$baseUrl/$file"
        val response = fetcher.get(url)
        when {
            response.status == 404 -> {
                notFound[file] = now()
                throw SegaException.NotFound(url)
            }
            response.status != 200 -> throw SegaException.Http(url, response.status)
        }
        val value = parse(url, response.body)
        val savedAt = now()
        notFound.remove(file)
        remember(file, Entry(savedAt, value))
        try {
            disk?.write(file, response.body, savedAt)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The copy on disk only speeds up the next start; a full or read-only disk must not fail a load that worked.
        }
        return value
    }
}
