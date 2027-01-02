package com.brainage04.idaccompanion.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.brainage04.idaccompanion.domain.DisplayLanguage
import com.brainage04.idaccompanion.platform.TextStore
import com.brainage04.idaccompanion.sega.SegaJson
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable

/** Interface zoom limits and steps. A factor of 1 is the system's own scale. */
object Zoom {
    const val MIN = 0.75f
    const val MAX = 2f
    const val DEFAULT = 1f
    const val KEY_STEP = 0.1f
    const val WHEEL_STEP = 0.05f
    private const val HUNDRED = 100f

    fun clamp(factor: Float): Float = factor.coerceIn(MIN, MAX)

    /** [factor] moved by [steps] times [step], rounded to whole percent so repeated steps do not drift, and clamped. */
    fun stepped(factor: Float, steps: Int, step: Float = KEY_STEP): Float = clamp((((factor + steps * step) * HUNDRED).roundToInt()) / HUNDRED)

    fun percent(factor: Float): Int = (factor * HUNDRED).roundToInt()
}

@Serializable
private class SettingsJson(val language: DisplayLanguage = DisplayLanguage.Both, val zoom: Float = Zoom.DEFAULT)

/** The settings that survive a restart, saved as one small JSON file. */
class SettingsController(private val scope: CoroutineScope, private val store: TextStore) {
    var language by mutableStateOf(DisplayLanguage.Both)
        private set
    var zoom by mutableFloatStateOf(Zoom.DEFAULT)
        private set

    /** What settings.json holds. A launch override changes [language] or [zoom] for the run but never these. */
    private var savedLanguage = DisplayLanguage.Both
    private var savedZoom = Zoom.DEFAULT
    private val saves = Mutex()

    /** False until settings.json has been read, so the first frame is drawn at the saved zoom. */
    var loaded by mutableStateOf(false)
        private set

    /** Set when settings.json cannot be read. The defaults are used until the next change overwrites the file. */
    var problem by mutableStateOf<String?>(null)
        private set

    /** [languageOverride] and [zoomOverride] win over the saved values for this run and are not saved. */
    fun start(languageOverride: DisplayLanguage? = null, zoomOverride: Float? = null) {
        scope.launch {
            val text = try {
                store.read()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                problem = "settings.json could not be read (${e.message}); defaults are in use."
                null
            }
            if (text != null) {
                try {
                    val saved = SegaJson.decodeFromString(SettingsJson.serializer(), text)
                    savedLanguage = saved.language
                    savedZoom = Zoom.clamp(saved.zoom)
                    language = savedLanguage
                    zoom = savedZoom
                } catch (e: SerializationException) {
                    problem = "settings.json could not be read (${e.message}); defaults are in use."
                }
            }
            languageOverride?.let { language = it }
            zoomOverride?.let { zoom = Zoom.clamp(it) }
            loaded = true
        }
    }

    fun selectLanguage(value: DisplayLanguage) {
        language = value
        savedLanguage = value
        save()
    }

    fun updateZoom(factor: Float) {
        zoom = Zoom.clamp(factor)
        savedZoom = zoom
        save()
    }

    fun zoomBy(steps: Int, step: Float = Zoom.KEY_STEP) = updateZoom(Zoom.stepped(zoom, steps, step))

    fun resetZoom() = updateZoom(Zoom.DEFAULT)

    private fun save() {
        problem = null
        val text = SegaJson.encodeToString(SettingsJson.serializer(), SettingsJson(savedLanguage, savedZoom))
        scope.launch {
            saves.withLock {
                try {
                    store.write(text)
                    problem = null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    problem = "settings.json could not be saved (${e.message})."
                }
            }
        }
    }
}
