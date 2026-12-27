package com.brainage04.idaccompanion.platform

import androidx.compose.ui.Modifier
import kotlin.coroutines.resumeWithException
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSFileType
import platform.Foundation.NSFileTypeRegular
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSLocale
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.precomposedStringWithCompatibilityMapping
import platform.Foundation.setValue
import platform.Foundation.stringWithContentsOfFile
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.writeToFile
import platform.posix.memcpy

actual val platformOcr: TextRecognizer? = null

private const val REQUEST_TIMEOUT_S = 30.0
private const val MS_PER_S = 1000.0
private const val USER_AGENT = "IDACCompanion/1.0 (personal companion app; reads the public ranking JSON)"

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray = ByteArray(length.toInt()).also { bytes ->
    if (bytes.isNotEmpty()) bytes.usePinned { memcpy(it.addressOf(0), this.bytes, length) }
}

actual fun platformFetcher(): Fetcher = object : Fetcher {
    override suspend fun get(url: String): FetchResult = suspendCancellableCoroutine { continuation ->
        val request = NSMutableURLRequest(checkNotNull(NSURL.URLWithString(url)) { "bad URL $url" })
        request.setValue(USER_AGENT, forHTTPHeaderField = "User-Agent")
        request.setTimeoutInterval(REQUEST_TIMEOUT_S)
        // NSURLSession sends Accept-Encoding: gzip itself and returns the decoded body.
        val task = NSURLSession.sharedSession.dataTaskWithRequest(request) { data, response, error ->
            if (error != null) {
                continuation.resumeWithException(RuntimeException(error.localizedDescription))
            } else {
                val status = (response as NSHTTPURLResponse).statusCode.toInt()
                continuation.resumeWith(Result.success(FetchResult(status, data?.toByteArray() ?: ByteArray(0))))
            }
        }
        continuation.invokeOnCancellation { task.cancel() }
        task.resume()
    }
}

@OptIn(BetaInteropApi::class)
actual fun fileTextStore(directory: String, fileName: String): TextStore = object : TextStore {
    private val path = "$directory/$fileName"

    override suspend fun read(): String? = withContext(Dispatchers.Default) {
        if (!NSFileManager.defaultManager.fileExistsAtPath(path)) null
        else checkNotNull(NSString.stringWithContentsOfFile(path, NSUTF8StringEncoding, null)) { "cannot read $path" }
    }

    override suspend fun write(text: String) = withContext(Dispatchers.Default) {
        check(NSFileManager.defaultManager.createDirectoryAtPath(directory, true, null, null)) { "cannot create $directory" }
        // atomically = true writes a temporary file and renames it over the target.
        check(NSString.create(string = text).writeToFile(path, true, NSUTF8StringEncoding, null)) { "cannot write $path" }
    }
}

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun ByteArray.toNSData(): NSData =
    if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.toULong()) }

@OptIn(ExperimentalForeignApi::class)
actual fun fileBlobStore(directory: String): BlobStore = object : BlobStore {
    private fun pathOf(key: String): String {
        require(key.split('/').none { it.isEmpty() || it == "." || it == ".." }) { "cache key '$key' leaves the cache folder" }
        return "$directory/$key"
    }

    override suspend fun read(key: String): StoredBlob? = withContext(Dispatchers.Default) {
        val path = pathOf(key)
        val bytes = NSData.dataWithContentsOfFile(path)?.toByteArray() ?: return@withContext null
        val modified = checkNotNull(NSFileManager.defaultManager.attributesOfItemAtPath(path, null)?.get(NSFileModificationDate) as? NSDate) { "no date on $path" }
        StoredBlob(bytes, (modified.timeIntervalSince1970 * MS_PER_S).toLong())
    }

    override suspend fun write(key: String, bytes: ByteArray, savedAtMs: Long) = withContext(Dispatchers.Default) {
        val path = pathOf(key)
        check(NSFileManager.defaultManager.createDirectoryAtPath(path.substringBeforeLast('/'), true, null, null)) { "cannot create the folder of $path" }
        check(bytes.toNSData().writeToFile(path, atomically = true)) { "cannot write $path" }
        val saved = NSDate.dateWithTimeIntervalSince1970(savedAtMs / MS_PER_S)
        check(NSFileManager.defaultManager.setAttributes(mapOf<Any?, Any?>(NSFileModificationDate to saved), path, null)) { "cannot date $path" }
    }

    override suspend fun delete(key: String) = withContext(Dispatchers.Default) {
        val path = pathOf(key)
        if (NSFileManager.defaultManager.fileExistsAtPath(path)) {
            check(NSFileManager.defaultManager.removeItemAtPath(path, null)) { "cannot delete $path" }
        }
    }

    override suspend fun keys(): List<String> = withContext(Dispatchers.Default) {
        val names = NSFileManager.defaultManager.contentsOfDirectoryAtPath(directory, null)?.mapNotNull { it as? String }.orEmpty()
        names.filter { name ->
            val path = "$directory/$name"
            NSFileManager.defaultManager.fileExistsAtPath(path) &&
                NSFileManager.defaultManager.attributesOfItemAtPath(path, null)?.get(NSFileType) == NSFileTypeRegular
        }
    }
}

actual fun nowMs(): Long = (NSDate().timeIntervalSince1970 * MS_PER_S).toLong()

@OptIn(BetaInteropApi::class)
actual fun nfkc(value: String): String = NSString.create(string = value).precomposedStringWithCompatibilityMapping

actual fun todayIso(): String = NSDateFormatter().apply {
    locale = NSLocale("en_US_POSIX")
    dateFormat = "yyyy-MM-dd"
}.stringFromDate(NSDate())

actual fun Modifier.exposeTags(): Modifier = this
