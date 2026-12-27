package com.brainage04.idaccompanion.platform

class FetchResult(val status: Int, val body: ByteArray)

/** HTTP GET. Throws on connection failure; any HTTP status is returned as a [FetchResult]. */
interface Fetcher {
    suspend fun get(url: String): FetchResult
}

/** One small text file, replaced atomically on write. */
interface TextStore {
    /** Null when the file does not exist yet. */
    suspend fun read(): String?
    suspend fun write(text: String)
}

/** A saved file and the time (epoch milliseconds) it was written. */
class StoredBlob(val bytes: ByteArray, val savedAtMs: Long)

const val MAX_PHOTO_BYTES = 32 * 1024 * 1024
const val MAX_OCR_SIDE = 2048
const val PENDING_PHOTO_RETENTION_MS = 24 * 60 * 60 * 1000L

/** A folder of cached files addressed by a relative key such as `timeTrial/ta_course-12.json`. */
interface BlobStore {
    /** Null when nothing is stored under [key]. */
    suspend fun read(key: String): StoredBlob?

    /** Replaces the file atomically and stamps it with [savedAtMs]. */
    suspend fun write(key: String, bytes: ByteArray, savedAtMs: Long)

    /** Removes the file under [key] when present; read-only test doubles may ignore this. */
    suspend fun delete(key: String) = Unit

    /** Keys of top-level stored files; test doubles with no files may leave this empty. */
    suspend fun keys(): List<String> = emptyList()
}

expect fun platformFetcher(): Fetcher

/** Android: expose `testTag`s as UIAutomator resource-ids on this window root (each dialog is its own window). Desktop: no-op. */
expect fun androidx.compose.ui.Modifier.exposeTags(): androidx.compose.ui.Modifier

expect fun fileBlobStore(directory: String): BlobStore

/** Wall-clock time in epoch milliseconds. */
expect fun nowMs(): Long

expect fun fileTextStore(directory: String, fileName: String): TextStore

expect fun nfkc(value: String): String

/** Today's date in the device time zone, `yyyy-MM-dd`. */
expect fun todayIso(): String
