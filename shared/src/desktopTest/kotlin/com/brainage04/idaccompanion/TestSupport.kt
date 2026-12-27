package com.brainage04.idaccompanion

import com.brainage04.idaccompanion.catalog.Catalog
import com.brainage04.idaccompanion.domain.ConstData
import com.brainage04.idaccompanion.domain.Glossary
import com.brainage04.idaccompanion.platform.BlobStore
import com.brainage04.idaccompanion.platform.FetchResult
import com.brainage04.idaccompanion.platform.Fetcher
import com.brainage04.idaccompanion.platform.StoredBlob
import com.brainage04.idaccompanion.platform.TextStore
import com.brainage04.idaccompanion.sega.ConstJson
import com.brainage04.idaccompanion.sega.SegaJson
import java.io.File

val repoRoot: File = File(checkNotNull(System.getProperty("idac.repoRoot")) { "idac.repoRoot is set by shared/build.gradle.kts" })

fun repoFile(path: String): File = File(repoRoot, path).also { check(it.isFile) { "missing ${it.path}" } }

const val CATALOG_RESOURCE = "shared/src/commonMain/composeResources/files/catalog.bin"
const val NAMES_RESOURCE = "shared/src/commonMain/composeResources/files/names.json"

/** `data/const.json` is the real SEGA file captured on 2026-12-20; [Catalog] and [ConstData] are built from it and the packed resource. */
val constJsonText: String by lazy { repoFile("data/const.json").readText() }
val constJson: ConstJson by lazy { SegaJson.decodeFromString(ConstJson.serializer(), constJsonText) }
val constData: ConstData by lazy { ConstData(constJson) }
val catalog: Catalog by lazy { Catalog.parse(repoFile(CATALOG_RESOURCE).readBytes()) }
val glossary: Glossary by lazy { Glossary.parse(repoFile(NAMES_RESOURCE).readText()) }

fun fixture(name: String): String = repoFile("data/fixtures/$name").readText()

/** Serves recorded SEGA files by path suffix and counts requests. Anything else is a 404, as on SEGA's server. */
class RecordedFetcher(private val files: Map<String, String>) : Fetcher {
    val requests = mutableListOf<String>()

    override suspend fun get(url: String): FetchResult {
        requests += url
        val body = files.entries.firstOrNull { url.endsWith(it.key) }?.value ?: return FetchResult(404, "Not Found".encodeToByteArray())
        return FetchResult(200, body.encodeToByteArray())
    }
}

fun sampleFiles(): Map<String, String> = mapOf(
    "/const.json" to constJsonText,
    "timeTrial/ta_course-12_area-all_car-all.json" to fixture("ta_course-12_area-all_car-all.json"),
    "timetrialEvent/timetrial/ttevent_no-41.json" to fixture("ttevent_timetrial-41.json"),
    "timetrialEvent/point/ttevent_no-16.json" to fixture("ttevent_point-16.json"),
)

class MemoryStore(var text: String? = null) : TextStore {
    var writes = 0
    override suspend fun read(): String? = text
    override suspend fun write(text: String) {
        this.text = text
        writes++
    }
}

/** An in-memory cache folder. [files] shows what was written and when. */
class MemoryBlobStore : BlobStore {
    val files = mutableMapOf<String, StoredBlob>()
    var writes = 0

    override suspend fun read(key: String): StoredBlob? = files[key]

    override suspend fun write(key: String, bytes: ByteArray, savedAtMs: Long) {
        files[key] = StoredBlob(bytes, savedAtMs)
        writes++
    }

    override suspend fun delete(key: String) {
        files.remove(key)
    }

    override suspend fun keys(): List<String> = files.keys.toList()
}

/** A clock the test moves by hand. */
class FakeClock(var nowMs: Long = START_MS) {
    fun advance(ms: Long) {
        nowMs += ms
    }

    companion object {
        const val START_MS = 1_800_000_000_000L
    }
}

/** Holds every request until [gate] opens, so a test can look at the screen while a refresh is in flight. */
class GatedFetcher(private val inner: Fetcher) : Fetcher {
    val gate = kotlinx.coroutines.CompletableDeferred<Unit>()

    override suspend fun get(url: String): FetchResult {
        gate.await()
        return inner.get(url)
    }
}

/** Answers 503 while [online] is false. */
class SwitchFetcher(private val inner: Fetcher, var online: Boolean = true) : Fetcher {
    override suspend fun get(url: String): FetchResult = if (online) inner.get(url) else FetchResult(503, ByteArray(0))
}
