package com.brainage04.idaccompanion.ui

import androidx.compose.foundation.focusable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isBackPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isForwardPressed
import androidx.compose.ui.input.pointer.pointerInput
import com.brainage04.idaccompanion.app.AppController
import com.brainage04.idaccompanion.app.Zoom

enum class Shortcut { Back, Forward, ZoomIn, ZoomOut, ZoomReset }

/** The key chords of the desktop app: Alt with the arrow keys for history, Ctrl with plus, minus and zero for zoom. */
fun shortcutFor(key: Key, ctrl: Boolean, alt: Boolean): Shortcut? = when {
    alt && !ctrl && key == Key.DirectionLeft -> Shortcut.Back
    alt && !ctrl && key == Key.DirectionRight -> Shortcut.Forward
    ctrl && !alt && (key == Key.Equals || key == Key.Plus || key == Key.NumPadAdd) -> Shortcut.ZoomIn
    ctrl && !alt && (key == Key.Minus || key == Key.NumPadSubtract) -> Shortcut.ZoomOut
    ctrl && !alt && (key == Key.Zero || key == Key.NumPad0) -> Shortcut.ZoomReset
    else -> null
}

private fun AppController.run(shortcut: Shortcut, zoomEnabled: Boolean) {
    when (shortcut) {
        Shortcut.Back -> goBack()
        Shortcut.Forward -> goForward()
        Shortcut.ZoomIn -> if (zoomEnabled) settings.zoomBy(1)
        Shortcut.ZoomOut -> if (zoomEnabled) settings.zoomBy(-1)
        Shortcut.ZoomReset -> if (zoomEnabled) settings.resetZoom()
    }
}

/**
 * Hardware keyboard and mouse input: [shortcutFor] chords, Ctrl with the mouse wheel for zoom, and the mouse's
 * Back and Forward buttons for history. Takes focus once so the chords work before the first click.
 */
fun Modifier.appShortcuts(app: AppController, zoomEnabled: Boolean, focus: FocusRequester): Modifier =
    this.focusRequester(focus)
        .focusable()
        .onPreviewKeyEvent { event: KeyEvent ->
            val shortcut = if (event.type == KeyEventType.KeyDown) shortcutFor(event.key, event.isCtrlPressed, event.isAltPressed) else null
            shortcut?.let { app.run(it, zoomEnabled) } != null
        }
        .pointerInput(app, zoomEnabled) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    when (event.type) {
                        PointerEventType.Scroll -> if (zoomEnabled && event.keyboardModifiers.isCtrlPressed) {
                            val delta = event.changes.first().scrollDelta.y
                            if (delta != 0f) app.settings.zoomBy(if (delta < 0f) 1 else -1, Zoom.WHEEL_STEP)
                            event.changes.forEach { it.consume() }
                        }
                        PointerEventType.Press -> when {
                            event.buttons.isBackPressed -> app.goBack()
                            event.buttons.isForwardPressed -> app.goForward()
                        }
                    }
                }
            }
        }
