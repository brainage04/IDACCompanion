package com.brainage04.idaccompanion.garage

import com.brainage04.idaccompanion.platform.TextStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** The garage file exists but cannot be read. The file is left as it is. */
class GarageUnreadableException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Where the garage lives. The only implementation today is [FileGarageRepository], fed by manual entry.
 * A later source (a web scrape, an Aime card export) writes through [update] with a function that merges its
 * records into the [Garage]; nothing else in the app needs to change.
 */
interface GarageRepository {
    /** The stored garage, or an empty one when nothing has been saved yet. */
    suspend fun load(): Garage

    /** Applies [change] to the stored garage, saves the result and returns it. Calls are serialized. */
    suspend fun update(change: (Garage) -> Garage): Garage
}

private val GarageJson = Json {
    ignoreUnknownKeys = true
    prettyPrint = true
    encodeDefaults = true
}

class FileGarageRepository(private val store: TextStore) : GarageRepository {
    private val lock = Mutex()

    override suspend fun load(): Garage = lock.withLock { read() }

    override suspend fun update(change: (Garage) -> Garage): Garage = lock.withLock {
        val updated = change(read())
        store.write(GarageJson.encodeToString(Garage.serializer(), updated))
        updated
    }

    private suspend fun read(): Garage {
        val text = store.read() ?: return Garage()
        val garage = try {
            GarageJson.decodeFromString(Garage.serializer(), text)
        } catch (e: SerializationException) {
            throw GarageUnreadableException("The garage file is not valid: ${e.message}", e)
        }
        if (garage.format > GARAGE_FORMAT) {
            throw GarageUnreadableException("The garage file is format ${garage.format}; this app reads format $GARAGE_FORMAT.")
        }
        return garage
    }
}
