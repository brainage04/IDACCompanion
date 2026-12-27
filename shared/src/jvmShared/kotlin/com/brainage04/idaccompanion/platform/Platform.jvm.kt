package com.brainage04.idaccompanion.platform

import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.text.Normalizer
import java.time.LocalDate
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Compiled into both the Android and the desktop source set (see shared/build.gradle.kts), so the two targets cannot drift.

private const val CONNECT_TIMEOUT_MS = 15_000
private const val READ_TIMEOUT_MS = 30_000
private const val USER_AGENT = "IDACCompanion/1.0 (personal companion app; reads the public ranking JSON)"

actual fun platformFetcher(): Fetcher = object : Fetcher {
    override suspend fun get(url: String): FetchResult = withContext(Dispatchers.IO) {
        val connection = URI.create(url).toURL().openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.setRequestProperty("User-Agent", USER_AGENT)
            connection.setRequestProperty("Accept-Encoding", "gzip")
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.use { input ->
                val wrapped = if (connection.contentEncoding.equals("gzip", ignoreCase = true)) GZIPInputStream(input) else input
                wrapped.readBytes()
            } ?: ByteArray(0)
            FetchResult(status, raw)
        } finally {
            connection.disconnect()
        }
    }
}

actual fun fileTextStore(directory: String, fileName: String): TextStore = object : TextStore {
    private val file = File(directory, fileName)

    override suspend fun read(): String? = withContext(Dispatchers.IO) {
        if (file.isFile) file.readText(Charsets.UTF_8) else null
    }

    override suspend fun write(text: String) = withContext(Dispatchers.IO) {
        val parent = File(directory).absoluteFile
        parent.mkdirs()
        val temp = File(parent, "${file.name}.tmp")
        temp.writeText(text, Charsets.UTF_8)
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        Unit
    }
}

actual fun fileBlobStore(directory: String): BlobStore = object : BlobStore {
    private val root = File(directory).absoluteFile.toPath().normalize()

    private fun fileOf(key: String): File {
        val target = root.resolve(key).normalize()
        require(target.startsWith(root) && target != root) { "cache key '$key' leaves the cache folder" }
        return target.toFile()
    }

    override suspend fun read(key: String): StoredBlob? = withContext(Dispatchers.IO) {
        val file = fileOf(key)
        if (file.isFile) StoredBlob(file.readBytes(), file.lastModified()) else null
    }

    override suspend fun write(key: String, bytes: ByteArray, savedAtMs: Long) = withContext(Dispatchers.IO) {
        val file = fileOf(key)
        file.parentFile.mkdirs()
        val temp = File(file.parentFile, "${file.name}.tmp")
        try {
            temp.writeBytes(bytes)
            temp.setLastModified(savedAtMs)
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            if (temp.exists()) temp.delete()
        }
        Unit
    }

    override suspend fun delete(key: String) = withContext(Dispatchers.IO) {
        fileOf(key).delete()
        Unit
    }

    override suspend fun keys(): List<String> = withContext(Dispatchers.IO) {
        val base = root.toFile()
        if (!base.isDirectory) return@withContext emptyList()
        base.walkTopDown()
            .filter { it.isFile && it != base }
            .map { it.relativeTo(base).path.replace(File.separatorChar, '/') }
            .toList()
    }
}

actual fun nowMs(): Long = System.currentTimeMillis()

actual fun nfkc(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKC)

actual fun todayIso(): String = LocalDate.now().toString()
