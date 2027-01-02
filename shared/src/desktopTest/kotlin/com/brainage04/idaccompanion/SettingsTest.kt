@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.brainage04.idaccompanion

import androidx.compose.ui.input.key.Key
import com.brainage04.idaccompanion.app.SettingsController
import com.brainage04.idaccompanion.app.Zoom
import com.brainage04.idaccompanion.domain.DisplayLanguage
import com.brainage04.idaccompanion.platform.TextStore
import com.brainage04.idaccompanion.ui.Shortcut
import com.brainage04.idaccompanion.ui.shortcutFor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

class SettingsTest {
    @Test
    fun `zoom is clamped to the allowed range`() {
        assertEquals(Zoom.MIN, Zoom.clamp(0.1f))
        assertEquals(Zoom.MAX, Zoom.clamp(9f))
        assertEquals(1.25f, Zoom.clamp(1.25f))
    }

    @Test
    fun `zoom steps land on whole percents and stop at the limits`() {
        var zoom = Zoom.DEFAULT
        repeat(3) { zoom = Zoom.stepped(zoom, 1) }
        assertEquals(1.3f, zoom, "three ten percent steps, with no float drift")
        repeat(50) { zoom = Zoom.stepped(zoom, 1) }
        assertEquals(Zoom.MAX, zoom)
        repeat(50) { zoom = Zoom.stepped(zoom, -1) }
        assertEquals(Zoom.MIN, zoom)
        assertEquals(1.05f, Zoom.stepped(1f, 1, Zoom.WHEEL_STEP))
        assertEquals(130, Zoom.percent(1.3f))
    }

    @Test
    fun `settings are saved and read back after a restart`() = runTest {
        val store = MemoryStore()
        val first = SettingsController(this, store)
        first.start()
        advanceUntilIdle()
        assertTrue(first.loaded)
        assertEquals(DisplayLanguage.Both, first.language, "English and Japanese side by side is the default")
        assertEquals(Zoom.DEFAULT, first.zoom)

        first.selectLanguage(DisplayLanguage.Japanese)
        first.updateZoom(5f)
        advanceUntilIdle()
        assertEquals(Zoom.MAX, first.zoom)

        val second = SettingsController(this, store)
        second.start()
        advanceUntilIdle()
        assertEquals(DisplayLanguage.Japanese, second.language)
        assertEquals(Zoom.MAX, second.zoom)
    }

    @Test
    fun `a slow language save cannot roll back the next zoom edit`() = runTest {
        val memory = MemoryStore()
        val release = CompletableDeferred<Unit>()
        var first = true
        val store = object : TextStore by memory {
            override suspend fun write(text: String) {
                if (first) {
                    first = false
                    release.await()
                }
                memory.write(text)
            }
        }
        val settings = SettingsController(this, store)
        settings.start()
        advanceUntilIdle()
        settings.selectLanguage(DisplayLanguage.English)
        runCurrent()
        settings.updateZoom(1.5f)
        runCurrent()
        release.complete(Unit)
        advanceUntilIdle()
        val reopened = SettingsController(this, memory)
        reopened.start()
        advanceUntilIdle()
        assertEquals(DisplayLanguage.English, reopened.language)
        assertEquals(1.5f, reopened.zoom)
    }

    @Test
    fun `a zoom outside the range in the file is clamped when read`() = runTest {
        val settings = SettingsController(this, MemoryStore("""{"language":"English","zoom":0.2}"""))
        settings.start()
        advanceUntilIdle()
        assertEquals(DisplayLanguage.English, settings.language)
        assertEquals(Zoom.MIN, settings.zoom)
    }

    @Test
    fun `an unreadable settings file reports the problem and uses the defaults`() = runTest {
        val settings = SettingsController(this, MemoryStore("{ not json"))
        settings.start()
        advanceUntilIdle()
        assertTrue(settings.loaded)
        assertNotNull(settings.problem)
        assertEquals(DisplayLanguage.Both, settings.language)
    }

    @Test
    fun `launch overrides apply to the run but are not saved`() = runTest {
        val store = MemoryStore()
        val settings = SettingsController(this, store)
        settings.start(DisplayLanguage.English, 1.5f)
        advanceUntilIdle()
        assertEquals(DisplayLanguage.English, settings.language)
        assertEquals(1.5f, settings.zoom)
        assertNull(store.text, "nothing was written")
    }

    @Test
    fun `desktop key chords map to history and zoom`() {
        assertEquals(Shortcut.Back, shortcutFor(Key.DirectionLeft, ctrl = false, alt = true))
        assertEquals(Shortcut.Forward, shortcutFor(Key.DirectionRight, ctrl = false, alt = true))
        assertEquals(Shortcut.ZoomIn, shortcutFor(Key.Equals, ctrl = true, alt = false))
        assertEquals(Shortcut.ZoomIn, shortcutFor(Key.Plus, ctrl = true, alt = false))
        assertEquals(Shortcut.ZoomIn, shortcutFor(Key.NumPadAdd, ctrl = true, alt = false))
        assertEquals(Shortcut.ZoomOut, shortcutFor(Key.Minus, ctrl = true, alt = false))
        assertEquals(Shortcut.ZoomReset, shortcutFor(Key.Zero, ctrl = true, alt = false))
        assertNull(shortcutFor(Key.Minus, ctrl = false, alt = false), "a plain minus is typing")
        assertNull(shortcutFor(Key.DirectionLeft, ctrl = false, alt = false), "a plain arrow is navigation inside a field")
        assertFalse(shortcutFor(Key.Zero, ctrl = true, alt = true) != null)
    }
}
