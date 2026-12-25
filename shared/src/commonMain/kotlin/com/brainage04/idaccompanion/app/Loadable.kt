package com.brainage04.idaccompanion.app

import androidx.compose.runtime.Immutable
import com.brainage04.idaccompanion.sega.SegaException
import kotlinx.coroutines.CancellationException

sealed interface Loadable<out T> {
    data object Loading : Loadable<Nothing>

    @Immutable
    data class Ready<T>(val value: T) : Loadable<T>

    @Immutable
    data class Failed(val message: String) : Loadable<Nothing>
}

/** Runs [block], turning every failure except cancellation into a user-readable [Loadable.Failed]. */
internal suspend inline fun <T> loadable(block: () -> T): Loadable<T> = try {
    Loadable.Ready(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Loadable.Failed(describe(e))
}

internal fun describe(e: Exception): String = when (e) {
    is SegaException.NotFound -> "SEGA has no leaderboard for this combination."
    is SegaException.Http -> "SEGA answered with HTTP ${e.status}."
    is SegaException.BadData -> "SEGA sent data the app cannot read (${e.message})."
    else -> "Cannot reach SEGA. Check the connection, then try again."
}
