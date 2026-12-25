package com.brainage04.idaccompanion.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.brainage04.idaccompanion.app.AppController
import com.brainage04.idaccompanion.app.LaunchOptions
import com.brainage04.idaccompanion.app.SavedScreen
import com.brainage04.idaccompanion.app.Tab
import com.brainage04.idaccompanion.catalog.Catalog
import com.brainage04.idaccompanion.domain.Glossary
import com.brainage04.idaccompanion.garage.FileGarageRepository
import com.brainage04.idaccompanion.platform.Fetcher
import com.brainage04.idaccompanion.platform.exposeTags
import com.brainage04.idaccompanion.platform.fileBlobStore
import com.brainage04.idaccompanion.platform.fileTextStore
import com.brainage04.idaccompanion.platform.platformFetcher
import com.brainage04.idaccompanion.resources.Res
import com.brainage04.idaccompanion.sega.ImageRepository
import com.brainage04.idaccompanion.sega.SegaApi
import kotlinx.serialization.json.Json

/** Width from which the navigation moves to a rail and screens use two panes. */
private val WIDE_BREAKPOINT = 720.dp

private const val GARAGE_FILE = "garage.json"
private const val SETTINGS_FILE = "settings.json"
private const val CACHE_FOLDER = "cache"

/**
 * [dataDirectory] holds `garage.json`, `settings.json` and the `cache` folder of saved SEGA files and pictures.
 * [options] choose the start state. [zoomEnabled] turns on interface zoom, which phones leave to the system.
 * [fetcher] replaces the platform HTTP client: parity tests serve recorded files.
 */
class AppEnvironment(
    val dataDirectory: String,
    val options: LaunchOptions = LaunchOptions(),
    val zoomEnabled: Boolean = false,
    val fetcher: Fetcher? = null,
)

private class Assets(val catalog: Catalog, val glossary: Glossary)

private suspend fun loadAssets() = Assets(
    Catalog.parse(Res.readBytes("files/catalog.bin")),
    Glossary.parse(Res.readBytes("files/names.json").decodeToString()),
)

private fun Tab.icon(): ImageVector = when (this) {
    Tab.Rankings -> Icons.Filled.Star
    Tab.Catalog -> Icons.AutoMirrored.Filled.List
    Tab.Garage -> Icons.Filled.Home
}

/** [onFullyDrawn] fires once the first screen is composed with its catalog loaded; [onController] hands out the state holder. */
@Composable
fun IdacApp(environment: AppEnvironment, onFullyDrawn: () -> Unit = {}, onController: (AppController) -> Unit = {}) {
    IdacTheme(environment.options.darkTheme) {
        Surface(Modifier.fillMaxSize().exposeTags(), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
            val assets by produceState<Assets?>(null) { value = loadAssets() }
            assets?.let { Root(environment, it, onFullyDrawn, onController) }
        }
    }
}

@Composable
private fun Root(environment: AppEnvironment, assets: Assets, onFullyDrawn: () -> Unit, onController: (AppController) -> Unit) {
    val scope = rememberCoroutineScope()
    val create = { saved: SavedScreen? ->
        val cache = fileBlobStore("${environment.dataDirectory}/$CACHE_FOLDER")
        val fetcher = environment.fetcher ?: platformFetcher()
        AppController(
            scope = scope,
            catalog = assets.catalog,
            glossary = assets.glossary,
            api = SegaApi(fetcher, disk = cache),
            garageRepository = FileGarageRepository(fileTextStore(environment.dataDirectory, GARAGE_FILE)),
            settingsStore = fileTextStore(environment.dataDirectory, SETTINGS_FILE),
            images = ImageRepository(fetcher, cache),
            options = environment.options,
            saved = saved,
        )
    }
    val saver = Saver<AppController, String>(
        save = { Json.encodeToString(SavedScreen.serializer(), it.save()) },
        restore = { create(Json.decodeFromString(SavedScreen.serializer(), it)) },
    )
    val app = rememberSaveable(assets, saver = saver) { create(null) }
    LaunchedEffect(app) { onController(app) }
    if (!app.settings.loaded) return
    LaunchedEffect(app) { onFullyDrawn() }
    var showSettings by remember { mutableStateOf(false) }
    val chrome = Chrome(app.canGoBack, app.canGoForward, app::goBack, app::goForward, onSettings = { showSettings = true })
    val base = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(base.density * app.settings.zoom, base.fontScale),
        LocalDisplayLanguage provides app.settings.language,
        LocalChrome provides chrome,
    ) {
        Shell(app, environment.zoomEnabled)
        if (showSettings) SettingsDialog(app.settings, environment.zoomEnabled, onDismiss = { showSettings = false })
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Shell(app: AppController, zoomEnabled: Boolean) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    BackHandler(enabled = app.canGoBack) { app.goBack() }
    BoxWithConstraints(Modifier.fillMaxSize().appShortcuts(app, zoomEnabled, focus).windowInsetsPadding(WindowInsets.statusBars).imePadding()) {
        val wide = maxWidth >= WIDE_BREAKPOINT
        // Android finds saved state by its place in the tree, so a rotation must not move the screens to another branch.
        Row(Modifier.fillMaxSize()) {
            if (wide) {
                NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Tab.entries.forEach { tab ->
                        NavigationRailItem(
                            selected = app.tab == tab,
                            onClick = { app.tab = tab },
                            icon = { Icon(tab.icon(), contentDescription = null) },
                            label = { Text(tab.label) },
                            modifier = Modifier.uiTag("tab", tab.name),
                        )
                    }
                }
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            Column(Modifier.weight(1f)) {
                Screens(app, wide, Modifier.weight(1f))
                if (!wide) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                        Tab.entries.forEach { tab ->
                            NavigationBarItem(
                                selected = app.tab == tab,
                                onClick = { app.tab = tab },
                                icon = { Icon(tab.icon(), contentDescription = null) },
                                label = { Text(tab.label) },
                                modifier = Modifier.uiTag("tab", tab.name),
                            )
                        }
                    }
                }
            }
        }
    }
}

private val EaseOut = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)

@Composable
private fun Screens(app: AppController, wide: Boolean, modifier: Modifier) {
    Crossfade(app.tab, modifier, animationSpec = tween(Motion.FADE_MS, easing = EaseOut), label = "tab") { tab ->
        CompositionLocalProvider(LocalScreen provides tab.name.lowercase()) {
            when (tab) {
                Tab.Rankings -> RankingsScreen(app, wide)
                Tab.Catalog -> CatalogScreen(app, wide)
                Tab.Garage -> GarageScreen(app, wide)
            }
        }
    }
}
