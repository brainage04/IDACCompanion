package com.brainage04.idaccompanion.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.brainage04.idaccompanion.sega.RankingBoard
import com.brainage04.idaccompanion.sega.RankingQuery
import com.brainage04.idaccompanion.sega.SegaApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Shows one leaderboard at a time and never blanks the screen for a board it already has.
 * A saved copy (memory, then disk) is shown first. When it is older than the fresh window, [refreshing] is true
 * while a newer one loads in the background. The other boards in [show]'s `prefetch` list load quietly afterwards,
 * so the next tap on a weather or route chip finds them saved.
 */
class BoardLoader(private val scope: CoroutineScope, private val api: SegaApi) {
    var board: Loadable<RankingBoard> by mutableStateOf(Loadable.Loading)
        private set

    /** A newer copy is loading behind the one on screen. */
    var refreshing by mutableStateOf(false)
        private set

    /** Set when a background refresh failed and the saved copy stays on screen. */
    var refreshFailure by mutableStateOf<String?>(null)
        private set

    private var job: Job? = null
    private var generation = 0

    fun show(query: RankingQuery, force: Boolean = false, prefetch: List<RankingQuery> = emptyList()) {
        job?.cancel()
        val mine = ++generation
        refreshFailure = null
        val inMemory = api.peekBoard(query)
        if (inMemory != null) {
            board = Loadable.Ready(inMemory.value)
            refreshing = force || !inMemory.fresh
        } else {
            board = Loadable.Loading
            refreshing = false
        }
        job = scope.launch {
            val saved = inMemory ?: api.cachedBoard(query)
            if (inMemory == null && saved != null && mine == generation) {
                board = Loadable.Ready(saved.value)
            }
            if (force || saved == null || !saved.fresh) {
                refreshing = saved != null
                try {
                    val fresh = api.board(query, refresh = force)
                    if (mine == generation) board = Loadable.Ready(fresh)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (mine == generation) {
                        if (saved == null) board = Loadable.Failed(describe(e)) else refreshFailure = describe(e)
                    }
                } finally {
                    if (mine == generation) refreshing = false
                }
            }
            for (other in prefetch) {
                if (other == query) continue
                try {
                    api.board(other)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Not every weather, route and car combination has a file (SEGA answers 404), and a prefetch that fails
                    // is retried by the tap that actually needs the board.
                }
            }
        }
    }
}
