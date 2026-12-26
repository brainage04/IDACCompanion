package com.brainage04.idaccompanion.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.brainage04.idaccompanion.app.AppController
import com.brainage04.idaccompanion.app.Loadable
import com.brainage04.idaccompanion.app.RankingMode
import com.brainage04.idaccompanion.app.RankingsController
import com.brainage04.idaccompanion.catalog.RouteClass
import com.brainage04.idaccompanion.domain.ConstData
import com.brainage04.idaccompanion.domain.DisplayLanguage
import com.brainage04.idaccompanion.domain.Glossary
import com.brainage04.idaccompanion.domain.LapTime
import com.brainage04.idaccompanion.sega.RankingBoard
import com.brainage04.idaccompanion.sega.ImageRepository
import com.brainage04.idaccompanion.sega.RankingRecord
import com.brainage04.idaccompanion.sega.SegaImages
import com.brainage04.idaccompanion.sega.ScoreKind

private val FILTER_PANEL_WIDTH = 340.dp
private val RANK_COLUMN_WIDTH = 44.dp
private const val ALL_KEY = -1
private val TITLE_BANNER_HEIGHT = 22.dp
private const val TITLE_BANNER_ASPECT = 540f / 92f
private val WHITESPACE = Regex("\\s+")

@Composable
fun RankingsScreen(app: AppController, wide: Boolean, modifier: Modifier = Modifier) {
    val r = app.rankings
    LaunchedEffect(r.loadKey) { r.load() }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf<RankingFilter?>(null) }
    val search = rememberTextFieldState(r.search)
    LaunchedEffect(search, r) { snapshotFlow { search.text.toString() }.collect { r.search = it } }
    Column(modifier.fillMaxSize()) {
        ScreenHeader("Rankings") {
            IconButton(onClick = r::reload, modifier = Modifier.uiTag("reload")) { Icon(Icons.Filled.Refresh, contentDescription = "Reload leaderboard") }
        }
        when (val const = r.const) {
            Loadable.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            is Loadable.Failed -> ErrorState(const.message, r::reload)
            is Loadable.Ready -> if (wide) {
                Row(Modifier.fillMaxSize()) {
                    Column(Modifier.width(FILTER_PANEL_WIDTH).fillMaxHeight().verticalScroll(rememberScrollState()).padding(start = Space.gutter, end = Space.gutter, bottom = Space.gutter)) {
                        RankingFilters(r, const.value, app.glossary, onPick = { picking = it })
                    }
                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    RankingResults(app, search, Modifier.weight(1f))
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    FilterSummary(r, const.value, app.glossary, expanded, onToggle = { expanded = !expanded })
                    if (expanded) {
                        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(horizontal = Space.gutter).padding(bottom = Space.gap)) {
                            RankingFilters(r, const.value, app.glossary, onPick = { picking = it })
                        }
                    }
                    RankingResults(app, search, Modifier.weight(1f))
                }
            }
        }
    }
    (r.const as? Loadable.Ready)?.value?.let { data ->
        picking?.let { filter -> RankingPicker(filter, r, data, app.glossary, onDismiss = { picking = null }) }
    }
}

private enum class RankingFilter { Course, Area, Car, Season, Event }

private fun cleanName(name: String): String = name.trim().replace(WHITESPACE, " ")

private fun routeSummary(r: RankingsController, data: ConstData, glossary: Glossary, language: DisplayLanguage): String {
    if (r.mode == RankingMode.Events) {
        val event = data.json.ttevent.firstOrNull { it.id == r.eventId }
        return event?.name ?: "Events"
    }
    val route = r.courseId?.let(data::route)?.second
    val course = route?.let { glossary.courseTitle(it.name).render(language) } ?: "Course"
    val area = r.areaId?.let { id -> data.areas.firstOrNull { it.id == id }?.let { glossary.area(it.name).render(language) } } ?: "All areas"
    val car = r.carId?.let { data.car(it)?.name }?.let(::cleanName) ?: "All cars"
    return "$course · $area · $car"
}

@Composable
private fun FilterSummary(r: RankingsController, data: ConstData, glossary: Glossary, expanded: Boolean, onToggle: () -> Unit) {
    Panel(Modifier.padding(horizontal = Space.gutter).padding(bottom = Space.gap), onClick = onToggle, id = "filters") {
        Row(Modifier.padding(horizontal = Space.gutter, vertical = Space.gap), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (expanded) "Hide filters" else "Filters", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(routeSummary(r, data, glossary, LocalDisplayLanguage.current), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            r.activeClass?.let { ClassBadge(it, Modifier.padding(start = Space.tight)) }
        }
    }
}

@Composable
private fun RankingFilters(r: RankingsController, data: ConstData, glossary: Glossary, onPick: (RankingFilter) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            RankingMode.entries.forEachIndexed { index, mode ->
                SegmentedButton(
                    selected = r.mode == mode,
                    onClick = { r.mode = mode },
                    modifier = Modifier.uiTag("mode", mode.label),
                    shape = SegmentedButtonDefaults.itemShape(index, RankingMode.entries.size),
                ) { Text(mode.label) }
            }
        }
        if (r.mode == RankingMode.TimeAttack) TimeAttackFilters(r, data, glossary, onPick) else EventFilters(r, data, glossary, onPick)
    }
}

@Composable
private fun RankingPicker(filter: RankingFilter, r: RankingsController, data: ConstData, glossary: Glossary, onDismiss: () -> Unit) {
    val language = LocalDisplayLanguage.current
    val (items, selected) = when (filter) {
        RankingFilter.Course ->
            data.locations.map { PickerItem(it.jp, glossary.location(it.jp).render(language)) } to r.courseId?.let(data::route)?.first?.jp
        RankingFilter.Area ->
            listOf(PickerItem(ALL_KEY, "All areas")) + data.areas.map { PickerItem(it.id, glossary.area(it.name).render(language)) } to (r.areaId ?: ALL_KEY)
        RankingFilter.Car ->
            listOf(PickerItem(ALL_KEY, "All cars")) + data.cars.map { PickerItem(it.id, cleanName(it.name), it.maker) } to (r.carId ?: ALL_KEY)
        RankingFilter.Season -> data.seasons.map { PickerItem(it.id, "Season ${it.id}", it.label) } to r.seasonId
        RankingFilter.Event ->
            data.events(r.seasonId ?: return).filter { it.type == r.eventType }
                .map { PickerItem(it.id, it.name, glossary.eventType(it.type).render(language)) } to r.eventId
    }
    PickerDialog(filter.name, items, selected, onPick = { key ->
        when (filter) {
            RankingFilter.Course -> r.selectLocation(key as String)
            RankingFilter.Area -> r.selectArea((key as Int).takeIf { it != ALL_KEY })
            RankingFilter.Car -> r.selectCar((key as Int).takeIf { it != ALL_KEY })
            RankingFilter.Season -> r.selectSeason(key as Int)
            RankingFilter.Event -> r.selectEvent(key as Int)
        }
        onDismiss()
    }, onDismiss = onDismiss)
}

@Composable
private fun TimeAttackFilters(r: RankingsController, data: ConstData, glossary: Glossary, onPick: (RankingFilter) -> Unit) {
    val route = r.courseId?.let(data::route) ?: return
    val (location, current) = route
    val language = LocalDisplayLanguage.current
    Column(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
        PickerField("Course", glossary.location(location.jp).render(language), onClick = { onPick(RankingFilter.Course) })
        if (location.weathers.size > 1) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.tight)) {
                SectionLabel("Weather")
                ChipRow(location.weathers, current.name.weather, { glossary.weather(it).render(language) }, r::selectWeather, icon = { IdacIcons.weather(it) }, key = { it })
            }
        }
        val routes = location.routesByWeather.getValue(current.name.weather)
        Column(verticalArrangement = Arrangement.spacedBy(Space.tight)) {
            SectionLabel("Route")
            ChipRow(
                routes,
                routes.firstOrNull { it.courseId == current.courseId },
                { glossary.direction(it.name.direction).render(language) },
                { r.selectRoute(it.courseId) },
                icon = { IdacIcons.direction(it.name.direction) },
                key = { it.name.direction },
            )
        }
        PickerField(
            "Area",
            r.areaId?.let { id -> data.areas.firstOrNull { it.id == id }?.let { glossary.area(it.name).render(language) } } ?: "All areas",
            onClick = { onPick(RankingFilter.Area) },
        )
        PickerField("Car", r.carId?.let { data.car(it)?.name }?.let(::cleanName) ?: "All cars", onClick = { onPick(RankingFilter.Car) })
        Column(verticalArrangement = Arrangement.spacedBy(Space.tight)) {
            SectionLabel("Class")
            val available = r.carId?.let { id -> data.stylesOf(id).map { it.routeClass } }
            ChipRow(
                listOf<String?>(null) + RouteClass.codes,
                r.activeClass,
                { it ?: "All" },
                r::selectClass,
                enabled = { code -> available == null || (code != null && code in available) },
                icon = { code -> code?.let(IdacIcons::routeClass) },
            )
        }
    }
}

@Composable
private fun EventFilters(r: RankingsController, data: ConstData, glossary: Glossary, onPick: (RankingFilter) -> Unit) {
    val season = r.seasonId ?: return
    val language = LocalDisplayLanguage.current
    Column(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
        PickerField("Season", "Season $season", onClick = { onPick(RankingFilter.Season) })
        val types = data.eventTypes(season)
        if (types.size > 1) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.tight)) {
                SectionLabel("Type")
                ChipRow(types, r.eventType, { glossary.eventType(it).render(language) }, r::selectEventType, key = { it })
            }
        }
        val events = data.events(season).filter { it.type == r.eventType }
        val current = events.firstOrNull { it.id == r.eventId }
        PickerField("Event", current?.name ?: "No events this season", onClick = { onPick(RankingFilter.Event) }, enabled = events.isNotEmpty())
    }
}

@Composable
private fun RankingResults(app: AppController, search: TextFieldState, modifier: Modifier) {
    val r = app.rankings
    Column(modifier.fillMaxSize()) {
        SearchField(search, "Player, shop or car", Modifier.padding(horizontal = Space.gutter).padding(bottom = Space.tight))
        RefreshBar(r.loader.refreshing)
        r.loader.refreshFailure?.let { RefreshFailure(it) }
        when (val board = r.board) {
            Loadable.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            is Loadable.Failed -> ErrorState(board.message, r::reload)
            is Loadable.Ready -> BoardList(r, board.value, app.images)
        }
    }
}

/** The saved board stays on screen when its refresh fails; this says so. */
@Composable
fun RefreshFailure(message: String) {
    Text(
        "Showing the saved board. $message",
        Modifier.padding(horizontal = Space.gutter, vertical = Space.hairline),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
    )
}

@Composable
private fun BoardList(r: RankingsController, board: RankingBoard, images: ImageRepository) {
    val visible = remember(board, r.search, r.activeClass, r.carId) { r.visibleRecords(board) }
    val leaderMs = board.records.firstOrNull()?.timeMs
    Text(
        text = "Updated ${board.calcDate} · " + if (visible.size == board.records.size) "${board.records.size} records" else "${visible.size} of ${board.records.size} records",
        modifier = Modifier.padding(horizontal = Space.gutter, vertical = Space.tight),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    if (visible.isEmpty()) {
        EmptyState("No records match", body = "Clear the search or the class filter.")
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(visible, key = { it.rank.toString() + it.name + it.updatedAt }) { record ->
            RankingRow(record, leaderMs, board.query.kind, images)
            HorizontalDivider(Modifier.padding(horizontal = Space.gutter), color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RankingRow(record: RankingRecord, leaderMs: Int?, kind: ScoreKind, images: ImageRepository) {
    val extras = LocalExtras.current
    val rankColor = when (record.rank) {
        1 -> extras.gold
        2 -> extras.silver
        3 -> extras.bronze
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = Space.rowMinHeight).padding(horizontal = Space.gutter, vertical = Space.tight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            record.rank.toString(),
            Modifier.width(RANK_COLUMN_WIDTH),
            style = MaterialTheme.typography.titleMedium.merge(NumericStyle),
            color = rankColor,
            fontWeight = if (record.rank <= 3) FontWeight.Bold else FontWeight.Medium,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            // The banner moves under the name when a narrow screen has no room beside it.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.tight), verticalArrangement = Arrangement.spacedBy(2.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Text(record.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (record.titleId.isNotEmpty()) {
                    RemoteImage(images, SegaImages.title(record.titleId), null, Modifier.height(TITLE_BANNER_HEIGHT).aspectRatio(TITLE_BANNER_ASPECT), ContentScale.Fit)
                }
            }
            Text(record.shop, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.tight)) {
                record.carClass?.let { ClassBadge(it) }
                Text(record.carName, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(Space.gap))
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val main = if (kind == ScoreKind.LapTime) LapTime.format(record.timeMs ?: 0) else groupDigits(record.points ?: 0)
            Text(main, style = MaterialTheme.typography.titleMedium.merge(NumericStyle), textAlign = TextAlign.End)
            if (kind == ScoreKind.LapTime && leaderMs != null && record.rank > 1 && record.timeMs != null) {
                Text(
                    LapTime.formatGap(record.timeMs - leaderMs),
                    style = MaterialTheme.typography.bodySmall.merge(NumericStyle),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(record.updatedAt.substringBefore(' '), style = MaterialTheme.typography.labelSmall.merge(NumericStyle), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

internal fun groupDigits(value: Int): String {
    val digits = value.toString()
    val out = StringBuilder()
    digits.forEachIndexed { i, ch ->
        if (i > 0 && (digits.length - i) % 3 == 0 && ch != '-') out.append(',')
        out.append(ch)
    }
    return out.toString()
}
