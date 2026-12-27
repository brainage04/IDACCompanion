package com.brainage04.idaccompanion.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.brainage04.idaccompanion.app.SettingsController
import com.brainage04.idaccompanion.app.Zoom
import com.brainage04.idaccompanion.domain.Bilingual
import com.brainage04.idaccompanion.domain.DisplayLanguage
import com.brainage04.idaccompanion.platform.exposeTags
import com.brainage04.idaccompanion.sega.ImageRepository
import kotlinx.coroutines.CancellationException

val LocalDisplayLanguage = compositionLocalOf { DisplayLanguage.Both }

/** [Bilingual] in the language chosen in Settings. */
@Composable
fun Bilingual.text(): String = render(LocalDisplayLanguage.current)

/** The history buttons and Settings in every screen header. */
@Immutable
class Chrome(
    val canGoBack: Boolean,
    val canGoForward: Boolean,
    val onBack: () -> Unit,
    val onForward: () -> Unit,
    val onSettings: () -> Unit,
)

val LocalChrome = compositionLocalOf<Chrome?> { null }

@Composable
fun ChromeButtons() {
    val chrome = LocalChrome.current ?: return
    val plate = MaterialTheme.colorScheme.surfaceContainerHigh
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        IconButton(onClick = chrome.onBack, enabled = chrome.canGoBack, modifier = Modifier.uiTag("nav-back").background(plate, SmallShape)) { Icon(IdacIcons.ChevronLeft, contentDescription = "Back") }
        IconButton(onClick = chrome.onForward, enabled = chrome.canGoForward, modifier = Modifier.uiTag("nav-forward").background(plate, SmallShape)) { Icon(IdacIcons.ChevronRight, contentDescription = "Forward") }
        IconButton(onClick = chrome.onSettings, modifier = Modifier.uiTag("settings").background(plate, SmallShape)) { Icon(Icons.Filled.Settings, contentDescription = "Settings") }
    }
}

private val REFRESH_BAR_HEIGHT = 2.dp

/** A thin bar that shows only while a newer copy loads behind what is on screen. It always reserves its height, so nothing jumps. */
@Composable
fun RefreshBar(refreshing: Boolean, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(REFRESH_BAR_HEIGHT)) {
        if (refreshing) LinearProgressIndicator(Modifier.fillMaxSize())
    }
}

private sealed interface ImageState {
    data object Loading : ImageState
    class Ready(val bitmap: ImageBitmap) : ImageState
    data object Missing : ImageState
}

/**
 * A SEGA picture from [images], shown from memory on the same frame when it is there. While it loads the slot stays
 * empty; when SEGA has no picture at [path] (or it cannot be fetched) [missing] fills the slot, so a layout never has a hole.
 */
@Composable
fun RemoteImage(
    images: ImageRepository,
    path: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    missing: @Composable () -> Unit = {},
) {
    var state by remember(path) {
        mutableStateOf<ImageState>(path?.let(images::peek)?.let { ImageState.Ready(it) } ?: ImageState.Loading)
    }
    LaunchedEffect(path) {
        if (path != null && state !is ImageState.Ready) {
            state = try {
                images.bitmap(path)?.let { ImageState.Ready(it) } ?: ImageState.Missing
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ImageState.Missing
            }
        }
    }
    Box(modifier) {
        when (val current = state) {
            is ImageState.Ready -> Image(current.bitmap, contentDescription, Modifier.fillMaxSize(), contentScale = contentScale)
            ImageState.Loading -> Unit
            ImageState.Missing -> missing()
        }
    }
}

/** A picture slot's stand-in when SEGA has none: the kind's icon on a quiet surface. */
@Composable
fun MissingImage(icon: ImageVector, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, Modifier.size(MISSING_ICON_SIZE), tint = MaterialTheme.colorScheme.outline)
    }
}

private val MISSING_ICON_SIZE = 32.dp

@Composable
fun SettingsDialog(settings: SettingsController, zoomEnabled: Boolean, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.exposeTags().widthIn(max = 440.dp).fillMaxWidth().padding(horizontal = Space.gutter).heightIn(max = 640.dp),
            shape = PanelShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(Modifier.padding(Space.gutter), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                SectionRibbon("Settings", color = LocalExtras.current.signalRed)
                SectionLabel("Game text")
                ChipRow(DisplayLanguage.entries, settings.language, DisplayLanguage::label, settings::selectLanguage)
                Text(
                    "Shown as: ${SAMPLE.render(settings.language)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (zoomEnabled) {
                    SectionLabel("Zoom")
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.tight)) {
                        ArcadePlateButton("−", { settings.zoomBy(-1) }, Modifier.uiTag("zoom-out"), enabled = settings.zoom > Zoom.MIN, background = MaterialTheme.colorScheme.surfaceContainerHighest, contentColor = MaterialTheme.colorScheme.onSurface)
                        Text("${Zoom.percent(settings.zoom)}%", Modifier.widthIn(min = ZOOM_READOUT_WIDTH), style = LocalArcadeType.current.number)
                        ArcadePlateButton("+", { settings.zoomBy(1) }, Modifier.uiTag("zoom-in"), enabled = settings.zoom < Zoom.MAX, background = MaterialTheme.colorScheme.surfaceContainerHighest, contentColor = MaterialTheme.colorScheme.onSurface)
                        TextButton(onClick = settings::resetZoom, enabled = settings.zoom != Zoom.DEFAULT, modifier = Modifier.uiTag("zoom-reset")) { Text("Reset") }
                    }
                    Text("Ctrl and +, − or 0, or Ctrl with the mouse wheel.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                settings.problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { TextButton(onClick = onDismiss, modifier = Modifier.uiTag("settings-done")) { Text("Done") } }
            }
        }
    }
}

private val SAMPLE = Bilingual("Mt. Akina – Downhill", "秋名／下り")
private val ZOOM_READOUT_WIDTH = 64.dp
