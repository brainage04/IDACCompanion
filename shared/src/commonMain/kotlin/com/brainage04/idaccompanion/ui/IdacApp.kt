package com.brainage04.idaccompanion.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationRailDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.sp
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.brainage04.idaccompanion.app.AppController
import com.brainage04.idaccompanion.app.LaunchOptions
import com.brainage04.idaccompanion.app.SavedScreen
import com.brainage04.idaccompanion.app.Tab
import com.brainage04.idaccompanion.catalog.Catalog
import com.brainage04.idaccompanion.domain.Glossary
import com.brainage04.idaccompanion.garage.FileGarageRepository
import com.brainage04.idaccompanion.platform.BlobStore
import com.brainage04.idaccompanion.platform.Fetcher
import com.brainage04.idaccompanion.platform.PhotoPicker
import com.brainage04.idaccompanion.platform.TextRecognizer
import com.brainage04.idaccompanion.platform.platformOcr
import com.brainage04.idaccompanion.platform.exposeTags
import com.brainage04.idaccompanion.platform.fileBlobStore
import com.brainage04.idaccompanion.platform.fileTextStore
import com.brainage04.idaccompanion.platform.platformFetcher
import kotlinx.coroutines.flow.Flow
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
 * [dataDirectory] holds the garage, settings, crew and cached SEGA files and pictures.
 * [options] choose the start state. [zoomEnabled] turns on interface zoom, which phones leave to the system.
 * [fetcher] replaces the platform HTTP client: parity tests serve recorded files.
 */
class AppEnvironment(
    val dataDirectory: String,
    val options: LaunchOptions = LaunchOptions(),
    val zoomEnabled: Boolean = false,
    val fetcher: Fetcher? = null,
    val photoPicker: PhotoPicker? = null,
    val recognizeText: TextRecognizer? = null,
    val resume: Flow<Unit>? = null,
    val scanStore: BlobStore? = null,
)

private class Assets(val catalog: Catalog, val glossary: Glossary)

private suspend fun loadAssets() = Assets(
    Catalog.parse(Res.readBytes("files/catalog.bin")),
    Glossary.parse(Res.readBytes("files/names.json").decodeToString()),
)

private fun Tab.icon(): ImageVector = when (this) {
    Tab.Rankings -> IdacIcons.Gauge
    Tab.Catalog -> IdacIcons.CatalogIcon
    Tab.Garage -> IdacIcons.GarageIcon
    Tab.Crew -> IdacIcons.Crew
}

/** [onFullyDrawn] fires once the first screen is composed with its catalog loaded; [onController] hands out the state holder. */
@Composable
fun IdacApp(environment: AppEnvironment, onFullyDrawn: () -> Unit = {}, onController: (AppController) -> Unit = {}) {
    IdacTheme(environment.options.darkTheme) {
        Surface(Modifier.fillMaxSize().arcadeBackground().exposeTags(), color = Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground) {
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
            trackingStore = fileTextStore(environment.dataDirectory, "tracking.json"),
            trackingResults = fileTextStore(environment.dataDirectory, "tracking-results.json"),
            images = ImageRepository(fetcher, cache),
            options = environment.options,
            saved = saved,
            photoPicker = environment.photoPicker,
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
    LaunchedEffect(app, environment.resume) { environment.resume?.collect { app.garage.reload() } }
    var showSettings by remember { mutableStateOf(false) }
    val chrome = Chrome(app.canGoBack, app.canGoForward, app::goBack, app::goForward, onSettings = { showSettings = true })
    val base = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(base.density * app.settings.zoom, base.fontScale),
        LocalDisplayLanguage provides app.settings.language,
        LocalChrome provides chrome,
    ) {
        Shell(app, environment.zoomEnabled)
        val recognizer = environment.recognizeText ?: platformOcr
        val scanStore = remember(environment.dataDirectory, environment.scanStore) { environment.scanStore ?: fileBlobStore("${environment.dataDirectory}/scan") }
        if (recognizer != null) app.photoPicker?.let { picker -> ScanSheet(app, picker, recognizer, scanStore) }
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
            if (wide) TabRail(app)
            Column(Modifier.weight(1f)) {
                Screens(app, wide, Modifier.weight(1f))
                if (!wide) TabBar(app)
            }
        }
    }
}

@Composable
private fun TabRail(app: AppController) {
    val cs = MaterialTheme.colorScheme
    val extras = LocalExtras.current
    Column(
        Modifier.fillMaxHeight().background(cs.surfaceContainerLow)
            .windowInsetsPadding(NavigationRailDefaults.windowInsets)
            .width(88.dp)
            .drawBehind { drawRect(extras.amber.copy(alpha = 0.7f), topLeft = Offset(size.width - 2.dp.toPx(), 0f), size = Size(2.dp.toPx(), size.height)) }
            .padding(vertical = Space.tight)
            .selectableGroup(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Tab.entries.forEach { tab ->
            val selected = app.tab == tab
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp).height(64.dp)
                    .uiTag("tab", tab.name)
                    .clip(SmallShape)
                    .background(if (selected) extras.amber else Color.Transparent)
                    .selectable(selected = selected, role = Role.Tab, onClick = { app.tab = tab }),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(tab.icon(), contentDescription = null, Modifier.size(24.dp), tint = if (selected) extras.onAmber else cs.onSurfaceVariant)
                Text(tab.label.uppercase(), style = LocalArcadeType.current.badge.copy(fontSize = 11.sp), color = if (selected) extras.onAmber else cs.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun TabBar(app: AppController) {
    val cs = MaterialTheme.colorScheme
    val extras = LocalExtras.current
    Box(
        Modifier.fillMaxWidth().background(cs.surfaceContainerLow)
            .drawBehind { drawRect(extras.amber.copy(alpha = 0.7f), size = Size(size.width, 2.dp.toPx())) }
            .windowInsetsPadding(NavigationBarDefaults.windowInsets),
    ) {
        Row(Modifier.fillMaxWidth().height(66.dp).padding(horizontal = 6.dp, vertical = 6.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Tab.entries.forEach { tab ->
                val selected = app.tab == tab
                Column(
                    Modifier.weight(1f).fillMaxHeight()
                        .uiTag("tab", tab.name)
                        .clip(SlantShape(8.dp))
                        .background(if (selected) extras.amber else Color.Transparent)
                        .selectable(selected = selected, role = Role.Tab, onClick = { app.tab = tab }),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(tab.icon(), contentDescription = null, Modifier.size(22.dp), tint = if (selected) extras.onAmber else cs.onSurfaceVariant)
                    Text(tab.label.uppercase(), style = LocalArcadeType.current.badge.copy(fontSize = 10.sp), color = if (selected) extras.onAmber else cs.onSurfaceVariant)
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
                Tab.Crew -> CrewScreen(app, wide)
            }
        }
    }
}
