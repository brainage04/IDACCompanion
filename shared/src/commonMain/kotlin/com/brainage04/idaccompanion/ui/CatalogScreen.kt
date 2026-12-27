package com.brainage04.idaccompanion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.brainage04.idaccompanion.app.AppController
import com.brainage04.idaccompanion.app.Loadable
import com.brainage04.idaccompanion.catalog.Catalog
import com.brainage04.idaccompanion.catalog.CatalogEntry
import com.brainage04.idaccompanion.catalog.EntryKind
import com.brainage04.idaccompanion.catalog.IntKey
import com.brainage04.idaccompanion.catalog.RouteClass
import com.brainage04.idaccompanion.catalog.StrKey
import com.brainage04.idaccompanion.catalog.makers
import com.brainage04.idaccompanion.domain.CourseName
import com.brainage04.idaccompanion.domain.DisplayLanguage
import com.brainage04.idaccompanion.domain.Glossary
import com.brainage04.idaccompanion.platform.exposeTags
import com.brainage04.idaccompanion.sega.ImageRepository
import com.brainage04.idaccompanion.sega.RankingQuery
import com.brainage04.idaccompanion.sega.SegaImages
import kotlinx.coroutines.CancellationException

private val LIST_PANE_WIDTH = 420.dp
private val THUMB_WIDTH = 64.dp
private val THUMB_HEIGHT = 48.dp
private val THUMB_SHAPE = SmallShape
private val SIDE_BY_SIDE_MIN_WIDTH = 600.dp
private val MAP_WIDTH = 300.dp
private val CAR_PHOTO_WIDTH = 340.dp
private val GALLERY_TILE_WIDTH = 200.dp
private const val PHOTO_ASPECT = 4f / 3f
private const val METERS_PER_KM = 1000
private const val TENTH_KM = 100
private const val INLINE_BOARD_ROWS = 10
private const val INLINE_BOARD_ROWS_EXPANDED = 100

private fun kindLabel(kind: EntryKind?): String = when (kind) {
    null -> "All"
    EntryKind.Course -> "Courses"
    EntryKind.Car -> "Cars"
    EntryKind.Music -> "Soundtrack"
}

private fun kindIcon(kind: EntryKind?): ImageVector = when (kind) {
    null -> IdacIcons.Car
    EntryKind.Course -> IdacIcons.Course
    EntryKind.Car -> IdacIcons.Car
    EntryKind.Music -> IdacIcons.Music
}

internal fun kilometres(meters: Int): String = "${meters / METERS_PER_KM}.${meters % METERS_PER_KM / TENTH_KM} km"

@Composable
private fun CatalogEntry.subtitle(glossary: Glossary): String = when (kind) {
    EntryKind.Course -> number(IntKey.LENGTH_M)?.let(::kilometres).orEmpty()
    EntryKind.Car -> listOf(glossary.maker(this).text(), text(StrKey.DRIVE), glossary.transmission(text(StrKey.TRANSMISSION)).text()).joinToString(" · ")
    EntryKind.Music -> text(StrKey.ARTIST)
}

/** The picture that stands for an entry in lists: a car's first colour, a course's map. Null for the soundtrack. */
private fun CatalogEntry.thumbnailPath(): String? = when (kind) {
    EntryKind.Car -> SegaImages.carFront(id, 0)
    EntryKind.Course -> SegaImages.courseMap(courseKey())
    EntryKind.Music -> null
}

/** The key SEGA files a course's pictures under: the lower id of its route pair. */
private fun CatalogEntry.courseKey(): Int = SegaImages.courseKey(id, number(IntKey.OPPOSITE_COURSE))

@Composable
fun CatalogScreen(app: AppController, wide: Boolean, modifier: Modifier = Modifier) {
    val selected = app.catalogScreen.selected
    val showsList = wide || selected == null
    Column(modifier.fillMaxSize()) {
        if (showsList) ScreenHeader("Catalog")
        Row(Modifier.fillMaxSize()) {
            if (showsList) CatalogList(app, if (wide) Modifier.width(LIST_PANE_WIDTH).fillMaxHeight() else Modifier.fillMaxSize())
            if (wide) VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            if (selected != null) {
                CatalogDetail(app, selected, wide, Modifier.weight(1f))
            } else if (wide) {
                EmptyState("Select a course, car or track", Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun CatalogList(app: AppController, modifier: Modifier) {
    val c = app.catalogScreen
    val search = rememberTextFieldState(c.filter.text)
    LaunchedEffect(search, c) { snapshotFlow { search.text.toString() }.collect { c.filter = c.filter.copy(text = it) } }
    var makerPicker by rememberSaveable { mutableStateOf(false) }
    val results = c.results
    val language = LocalDisplayLanguage.current
    Column(modifier) {
        Column(Modifier.padding(horizontal = Space.gutter), verticalArrangement = Arrangement.spacedBy(Space.tight)) {
            SearchField(search, "Search courses, cars, names")
            ChipRow(
                listOf(null) + EntryKind.entries,
                c.filter.kind,
                ::kindLabel,
                { c.filter = c.filter.copy(kind = it, maker = if (it == EntryKind.Car || it == null) c.filter.maker else null) },
            )
            ChipRow(
                listOf<String?>(null) + RouteClass.codes,
                c.filter.classCode,
                { it ?: "Any class" },
                { c.filter = c.filter.copy(classCode = it) },
                icon = { code -> code?.let(IdacIcons::routeClass) },
                trailing = if (c.filter.kind == null || c.filter.kind == EntryKind.Car) {
                    {
                        ArcadeChip(
                            label = c.filter.maker?.let { app.glossary.maker(it).render(language) } ?: "Maker",
                            selected = c.filter.maker != null,
                            onClick = { makerPicker = true },
                            modifier = Modifier.uiTag("maker"),
                            trailingIcon = Icons.Filled.ArrowDropDown,
                        )
                    }
                } else {
                    null
                },
            )
            Text(
                "${results.size} ${if (results.size == 1) "result" else "results"}",
                Modifier.padding(top = Space.hairline),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        HorizontalDivider(Modifier.padding(top = Space.tight), color = MaterialTheme.colorScheme.outlineVariant)
        if (results.isEmpty()) {
            EmptyState("No matches", body = "Try a car code like AE86, a maker, a driver or a course name in English or Japanese.")
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(results, key = { it.key }) { entry ->
                    CatalogRow(app, entry, selected = entry == c.selected, onClick = { c.selected = entry })
                    HorizontalDivider(Modifier.padding(horizontal = Space.gutter), color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
    if (makerPicker) {
        val items = listOf(PickerItem("", "All makers")) + c.catalog.makers().map { PickerItem(it, app.glossary.maker(it).render(language)) }
        PickerDialog("Maker", items, c.filter.maker ?: "", onPick = { key ->
            c.filter = c.filter.copy(maker = (key as String).ifEmpty { null }, kind = EntryKind.Car.takeIf { key.isNotEmpty() } ?: c.filter.kind)
            makerPicker = false
        }, onDismiss = { makerPicker = false }, searchable = false)
    }
}

@Composable
private fun Thumbnail(app: AppController, entry: CatalogEntry, modifier: Modifier = Modifier) {
    Box(modifier.size(THUMB_WIDTH, THUMB_HEIGHT).clip(THUMB_SHAPE).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        val path = entry.thumbnailPath()
        if (path == null) {
            MissingImage(IdacIcons.Music)
        } else {
            RemoteImage(app.images, path, null, Modifier.fillMaxSize(), missing = { MissingImage(kindIcon(entry.kind)) })
        }
    }
}

@Composable
private fun CatalogRow(app: AppController, entry: CatalogEntry, selected: Boolean, onClick: () -> Unit) {
    val container = if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent
    val glossary = app.glossary
    val accent = LocalExtras.current.amber
    Surface(
        onClick = onClick,
        color = container,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth().uiTag("row", "${entry.kind.name}-${entry.id}"),
    ) {
        Row(
            Modifier.heightIn(min = Space.rowMinHeight)
                .drawBehind { if (selected) drawRect(accent, size = Size(4.dp.toPx(), size.height)) }
                .padding(horizontal = Space.gutter, vertical = Space.tight),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.gap),
        ) {
            Thumbnail(app, entry)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(glossary.title(entry).text(), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(entry.subtitle(glossary), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                drivers(entry)?.let { driver ->
                    Text(driver.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Space.hairline)) {
                entry.classCodes.forEach { ClassBadge(it) }
            }
        }
    }
}

@Composable
private fun CatalogDetail(app: AppController, entry: CatalogEntry, wide: Boolean, modifier: Modifier) {
    val c = app.catalogScreen
    val language = LocalDisplayLanguage.current
    val title = app.glossary.title(entry)
    Column(modifier.fillMaxSize()) {
        if (!wide) {
            Row(Modifier.fillMaxWidth().heightIn(min = Space.field).padding(horizontal = Space.hairline), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { c.selected = null }, modifier = Modifier.uiTag("back")) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to the list") }
                Spacer(Modifier.weight(1f))
                ChromeButtons()
            }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Space.gutter).padding(bottom = Space.section), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.hairline)) {
                Text(title.primary(language).uppercase(), style = LocalArcadeType.current.display)
                if (language == DisplayLanguage.Both && title.ja != title.en) {
                    Text(title.ja, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            when (entry.kind) {
                EntryKind.Course -> CourseDetail(app, entry)
                EntryKind.Car -> CarDetail(app, entry)
                EntryKind.Music -> MusicDetail(entry)
            }
        }
    }
}

/** Every course of the catalog by location, for the weather and route chips. Built once per catalog. */
private class CourseVariants(catalog: Catalog) {
    private val byLocation: Map<String, List<Pair<CourseName, CatalogEntry>>> =
        catalog.entries.filter { it.kind == EntryKind.Course }.map { CourseName.parse(it.titleJa) to it }.groupBy { it.first.location }

    fun of(entry: CatalogEntry): List<Pair<CourseName, CatalogEntry>> = byLocation.getValue(CourseName.parse(entry.titleJa).location)
}

@Composable
private fun CourseDetail(app: AppController, entry: CatalogEntry) {
    val glossary = app.glossary
    val language = LocalDisplayLanguage.current
    val classCode = entry.classCodes.first()
    val name = CourseName.parse(entry.titleJa)
    val variants = remember(app.catalog) { CourseVariants(app.catalog) }.of(entry)
    val key = entry.courseKey()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val sideBySide = maxWidth >= SIDE_BY_SIDE_MIN_WIDTH
        Column(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
            val map: @Composable () -> Unit = { CourseMapCard(app, key, Modifier.then(if (sideBySide) Modifier.width(MAP_WIDTH) else Modifier.fillMaxWidth())) }
            val switcher: @Composable (Modifier) -> Unit = { modifier ->
                Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                    VariantSwitcher(app, entry, name, variants)
                    Panel(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(Space.gutter)) {
                            Fact("Class", "$classCode – ${glossary.className(classCode).text()}")
                            entry.number(IntKey.LENGTH_M)?.let { Fact("Length", kilometres(it)) }
                            entry.number(IntKey.DIFFICULTY)?.let { Fact("Difficulty", "$it") }
                        }
                    }
                }
            }
            if (sideBySide) {
                Row(horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
                    map()
                    switcher(Modifier.weight(1f))
                }
            } else {
                switcher(Modifier.fillMaxWidth())
                map()
            }
        }
    }
    InlineLeaderboard(app, entry)
    CoursePhotos(app, key)
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Space.gutter)) {
            Fact("Location", glossary.location(name.location).text())
            Fact("Weather", glossary.weather(name.weather).text())
            Fact("Direction", glossary.direction(name.direction).text())
            Fact("Style", glossary.baseStyle(entry.text(StrKey.BASE_STYLE)).text())
            val sections = entry.text(StrKey.SECTIONS).split(',').mapNotNull { it.toIntOrNull() }.filter { it > 0 }
            if (sections.isNotEmpty()) Fact("Sections", sections.joinToString(" · ") { "$it m" })
            Fact("Added in", entry.text(StrKey.VERSION))
        }
    }
    val description = entry.text(StrKey.DESCRIPTION)
    if (description.isNotEmpty()) {
        val text = glossary.courseDescription(description)
        Column(verticalArrangement = Arrangement.spacedBy(Space.tight)) {
            SectionLabel("Description")
            when {
                language == DisplayLanguage.Both && text.en != text.ja -> {
                    Text(text.en, style = MaterialTheme.typography.bodyMedium)
                    Text(text.ja, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> Text(text.render(language), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** The weather and the route chips. Picking one opens the matching course in the catalog. */
@Composable
private fun VariantSwitcher(app: AppController, entry: CatalogEntry, name: CourseName, variants: List<Pair<CourseName, CatalogEntry>>) {
    val glossary = app.glossary
    val language = LocalDisplayLanguage.current
    val weathers = variants.map { it.first.weather }.distinct()
    val routes = variants.filter { it.first.weather == name.weather }
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Space.gutter), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
            if (weathers.size > 1) {
                Column(verticalArrangement = Arrangement.spacedBy(Space.tight)) {
                    SectionLabel("Weather")
                    ChipRow(weathers, name.weather, { glossary.weather(it).render(language) }, { weather ->
                        val target = variants.filter { it.first.weather == weather }
                        app.catalogScreen.selected = (target.firstOrNull { it.first.direction == name.direction } ?: target.first()).second
                    }, icon = { IdacIcons.weather(it) }, key = { it })
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(Space.tight)) {
                SectionLabel("Route")
                ChipRow(routes, routes.firstOrNull { it.second == entry }, { glossary.direction(it.first.direction).render(language) }, { app.catalogScreen.selected = it.second }, icon = { IdacIcons.direction(it.first.direction) }, key = { it.first.direction })
            }
        }
    }
}

@Composable
private fun CourseMapCard(app: AppController, key: Int, modifier: Modifier) {
    Panel(modifier) {
        Column(Modifier.padding(Space.tight), verticalArrangement = Arrangement.spacedBy(Space.tight)) {
            RemoteImage(
                app.images,
                SegaImages.courseMap(key),
                "Course map",
                Modifier.fillMaxWidth().aspectRatio(PHOTO_ASPECT).clip(THUMB_SHAPE).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                ContentScale.Fit,
                missing = { MissingImage(IdacIcons.Course) },
            )
        }
    }
}

/** Photos 1 to 3 and the manga picture where SEGA has one. A tile opens the full-size gallery. */
@Composable
private fun CoursePhotos(app: AppController, key: Int) {
    var opened by remember(key) { mutableStateOf<Int?>(null) }
    val mangaPath = SegaImages.courseManga(key)
    val hasManga by produceState(false, key) {
        value = try {
            app.images.bitmap(mangaPath) != null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }
    val paths = (listOf(SegaImages.courseMap(key)) + (1..SegaImages.COURSE_PHOTO_COUNT).map { SegaImages.coursePhoto(key, it) } + listOfNotNull(mangaPath.takeIf { hasManga }))
    Column(verticalArrangement = Arrangement.spacedBy(Space.tight)) {
        SectionLabel("Photos")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.tight)) {
            paths.forEachIndexed { index, path ->
                Surface(onClick = { opened = index }, modifier = Modifier.uiTag("picture", index.toString()), shape = THUMB_SHAPE, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    RemoteImage(app.images, path, null, Modifier.width(GALLERY_TILE_WIDTH).aspectRatio(PHOTO_ASPECT), missing = { MissingImage(IdacIcons.Course) })
                }
            }
        }
    }
    opened?.let { index -> Gallery(app.images, paths, index, onDismiss = { opened = null }) }
}

@Composable
private fun Gallery(images: ImageRepository, paths: List<String>, start: Int, onDismiss: () -> Unit) {
    var requested by remember { mutableStateOf(start) }
    val index = requested.coerceIn(0, paths.lastIndex)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.exposeTags().widthIn(max = GALLERY_MAX_WIDTH).fillMaxWidth().padding(Space.gutter), shape = PanelShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.padding(Space.gap), verticalArrangement = Arrangement.spacedBy(Space.tight)) {
                RemoteImage(images, paths[index], null, Modifier.fillMaxWidth().aspectRatio(PHOTO_ASPECT), ContentScale.Fit, missing = { MissingImage(IdacIcons.Course) })
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { requested = (index - 1 + paths.size) % paths.size }, modifier = Modifier.uiTag("previous-picture")) { Icon(IdacIcons.ChevronLeft, contentDescription = "Previous picture") }
                    Text("${index + 1} / ${paths.size}", Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium.merge(NumericStyle))
                    IconButton(onClick = { requested = (index + 1) % paths.size }, modifier = Modifier.uiTag("next-picture")) { Icon(IdacIcons.ChevronRight, contentDescription = "Next picture") }
                    TextButton(onClick = onDismiss, modifier = Modifier.uiTag("close-pictures")) { Text("Close") }
                }
            }
        }
    }
}

private val GALLERY_MAX_WIDTH = 860.dp

/** The live leaderboard of the open course, with a quiet refresh. The same board the Rankings tab shows, saved for both. */
@Composable
private fun InlineLeaderboard(app: AppController, entry: CatalogEntry) {
    val loader = app.courseBoard
    val constReady = app.rankings.const is Loadable.Ready
    LaunchedEffect(entry.id, constReady) { app.showCourseBoard(entry.id) }
    var expanded by remember(entry.id) { mutableStateOf(false) }
    Panel(Modifier.fillMaxWidth()) {
        Column {
            Row(Modifier.padding(start = Space.gutter, end = Space.tight, top = Space.tight), verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("Leaderboard", Modifier.weight(1f))
                TextButton(onClick = { app.showLeaderboardForCourse(entry.id) }, modifier = Modifier.uiTag("show-leaderboard")) { Text("Open in Rankings") }
            }
            RefreshBar(loader.refreshing)
            loader.refreshFailure?.let { RefreshFailure(it) }
            when (val board = loader.board) {
                Loadable.Loading -> Box(Modifier.fillMaxWidth().height(INLINE_LOADING_HEIGHT), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                is Loadable.Failed -> Column(Modifier.fillMaxWidth().padding(Space.gutter), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(board.message, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                    ArcadeButton(onClick = { app.courseBoard.show(RankingQuery.TimeAttack(entry.id, null, null), force = true) }, Modifier.padding(top = Space.gap)) { Text("Try again") }
                }
                is Loadable.Ready -> {
                    val records = board.value.records
                    val shown = records.take(if (expanded) INLINE_BOARD_ROWS_EXPANDED else INLINE_BOARD_ROWS)
                    val leaderMs = records.firstOrNull()?.timeMs
                    Text(
                        "Updated ${board.value.calcDate} · ${records.size} records",
                        Modifier.padding(horizontal = Space.gutter, vertical = Space.hairline),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    shown.forEach { record ->
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        RankingRow(record, leaderMs, board.value.query.kind, app.images)
                    }
                    if (records.size > INLINE_BOARD_ROWS) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        TextButton(onClick = { expanded = !expanded }, Modifier.fillMaxWidth().uiTag("expand-leaderboard")) {
                            Text(if (expanded) "Show the top $INLINE_BOARD_ROWS" else "Show the top ${minOf(records.size, INLINE_BOARD_ROWS_EXPANDED)}")
                        }
                    }
                }
            }
        }
    }
}

private val INLINE_LOADING_HEIGHT = 120.dp

@Composable
private fun CarDetail(app: AppController, entry: CatalogEntry) {
    val glossary = app.glossary
    val language = LocalDisplayLanguage.current
    var adding by rememberSaveable { mutableStateOf(false) }
    var colorIndex by remember(entry.id) { mutableStateOf(0) }
    var rear by remember(entry.id) { mutableStateOf(false) }
    val paints = paints(entry)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val sideBySide = maxWidth >= SIDE_BY_SIDE_MIN_WIDTH
        val photo: @Composable (Modifier) -> Unit = { modifier ->
            Panel(modifier) {
                Column(Modifier.padding(Space.tight), verticalArrangement = Arrangement.spacedBy(Space.tight)) {
                    val path = if (rear) SegaImages.carRear(entry.id, colorIndex) else SegaImages.carFront(entry.id, colorIndex)
                    RemoteImage(
                        app.images,
                        path,
                        null,
                        Modifier.fillMaxWidth().aspectRatio(PHOTO_ASPECT).clip(THUMB_SHAPE).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        ContentScale.Fit,
                        missing = { MissingImage(IdacIcons.Car) },
                    )
                    ChipRow(listOf(false, true), rear, { if (it) "Rear" else "Front" }, { rear = it })
                }
            }
        }
        val facts: @Composable (Modifier) -> Unit = { modifier ->
            Panel(modifier) {
                Column(Modifier.padding(Space.gutter)) {
                    Fact("Maker", glossary.maker(entry).text())
                    Fact("Drive", "${entry.text(StrKey.DRIVE)} – ${glossary.driveName(entry.text(StrKey.DRIVE)).text()}")
                    Fact("Transmission", glossary.transmission(entry.text(StrKey.TRANSMISSION)).text())
                    Fact("Style", glossary.baseStyle(entry.text(StrKey.BASE_STYLE)).text())
                    Fact("Added in", entry.text(StrKey.VERSION))
                    drivers(entry)?.let { driver ->
                        Fact("Driver", if (language == DisplayLanguage.Both) "${driver.en}\n${driver.ja}" else driver.render(language))
                    }
                }
            }
        }
        if (sideBySide) {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
                photo(Modifier.width(CAR_PHOTO_WIDTH))
                facts(Modifier.weight(1f))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                photo(Modifier.fillMaxWidth())
                facts(Modifier.fillMaxWidth())
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(Space.tight)) {
        SectionLabel("Leaderboards")
        ChipRow(
            entry.classCodes,
            null,
            { "$it · ${glossary.className(it).render(language)}" },
            { app.showLeaderboardForCar(entry.id, it) },
            icon = IdacIcons::routeClass,
            key = { "board$it" },
        )
    }
    ArcadeButton(onClick = { adding = true }, modifier = Modifier.uiTag("add-to-garage")) { Text("Add to garage") }
    if (paints.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(Space.tight)) {
            SectionLabel("Paint colors (${paints.size})")
            paints.forEachIndexed { index, (name, hex) ->
                Surface(onClick = { colorIndex = index }, modifier = Modifier.uiTag("paint", index.toString()), shape = THUMB_SHAPE, color = if (index == colorIndex) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = Space.tight, vertical = Space.hairline), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
                        Swatch(hex)
                        Text(paintName(index, name).text(), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
    if (adding) {
        AddCarDialog(app, entry, onDismiss = { adding = false })
    }
}

@Composable
private fun MusicDetail(entry: CatalogEntry) {
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Space.gutter)) {
            Fact("Artist", entry.text(StrKey.ARTIST))
            Fact("Lyrics", entry.text(StrKey.LYRICIST))
            Fact("Composer", entry.text(StrKey.COMPOSER))
        }
    }
}
