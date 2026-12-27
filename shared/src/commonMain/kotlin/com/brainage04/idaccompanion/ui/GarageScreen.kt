package com.brainage04.idaccompanion.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.brainage04.idaccompanion.platform.exposeTags
import com.brainage04.idaccompanion.app.AppController
import com.brainage04.idaccompanion.app.GapState
import com.brainage04.idaccompanion.app.GarageController
import com.brainage04.idaccompanion.app.GarageSection
import com.brainage04.idaccompanion.catalog.CatalogEntry
import com.brainage04.idaccompanion.catalog.EntryKind
import com.brainage04.idaccompanion.catalog.RouteClass
import com.brainage04.idaccompanion.catalog.StrKey
import com.brainage04.idaccompanion.domain.CourseName
import com.brainage04.idaccompanion.domain.Gap
import com.brainage04.idaccompanion.domain.TOP_CUTOFF_RANK
import com.brainage04.idaccompanion.domain.LapTime
import com.brainage04.idaccompanion.garage.Garage
import com.brainage04.idaccompanion.garage.GarageCar
import com.brainage04.idaccompanion.garage.PersonalBest
import com.brainage04.idaccompanion.garage.Profile
import com.brainage04.idaccompanion.garage.UnlockCategory
import com.brainage04.idaccompanion.sega.SegaImages
import kotlinx.coroutines.flow.drop

/** Window width from which the Garage lays its cards out in columns under a full-width header. */
private val ROOMY_MIN_WIDTH = 840.dp
private val CARD_MIN_WIDTH = 360.dp
private val STAT_TILE_MIN_WIDTH = 150.dp
private val GAP_LABEL_WIDTH = 96.dp
private val ACTIONS_HEIGHT = 40.dp
private val CAR_THUMB_WIDTH = 72.dp
private val CAR_THUMB_HEIGHT = 54.dp
private const val ANY_CAR = -1

private enum class UnlockGroup(val label: String) { Styles("Car styles"), Colors("Paint colors"), Custom("Avatar and decor") }

private fun styleIdOf(carId: Int, classCode: String): Int = (RouteClass.codes.indexOf(classCode) shl STYLE_CLASS_SHIFT) or carId

private const val STYLE_CLASS_SHIFT = 16

private fun LazyGridScope.fullWidth(key: Any? = null, content: @Composable LazyGridItemScope.() -> Unit) =
    item(key = key, span = { GridItemSpan(maxLineSpan) }, content = content)

/** What the Garage screen needs to tell its sections: one column on a phone, adaptive columns when there is room. */
private class GarageLayout(val roomy: Boolean) {
    val columns: GridCells = if (roomy) GridCells.Adaptive(CARD_MIN_WIDTH) else GridCells.Fixed(1)
}

@Composable
fun GarageScreen(app: AppController, wide: Boolean, modifier: Modifier = Modifier) {
    val g = app.garage
    var isEditingProfile by rememberSaveable { mutableStateOf(false) }
    val totals = remember(app.catalog) { UnlockTotals.of(app.catalog.entries.filter { it.kind == EntryKind.Car }) }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val layout = GarageLayout(roomy = maxWidth >= ROOMY_MIN_WIDTH)
        Column(Modifier.fillMaxSize()) {
            ScreenHeader("Garage") {
                if (g.section == GarageSection.Times && g.garage.bests.isNotEmpty()) {
                    IconButton(onClick = g::refreshGaps, modifier = Modifier.uiTag("refresh-gaps")) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh gaps") }
                }
            }
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                g.problem?.let { problem ->
                    Panel(Modifier.padding(horizontal = Space.gutter)) {
                        Text(problem, Modifier.padding(Space.gutter), color = MaterialTheme.colorScheme.error)
                    }
                }
                if (layout.roomy) {
                    Row(Modifier.padding(horizontal = Space.gutter).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
                        ProfileCard(g, { isEditingProfile = true }, Modifier.weight(PROFILE_WEIGHT).fillMaxHeight())
                        StatTile("Best times", "${g.garage.bests.size}", Modifier.weight(1f))
                        StatTile("Cars", "${g.garage.cars.size}", Modifier.weight(1f))
                        StatTile("Car styles", "${g.garage.unlockedStyles.size} / ${totals.styles}", Modifier.weight(1f))
                        StatTile("Paint colors", "${g.garage.unlockedColors.size} / ${totals.colors}", Modifier.weight(1f))
                    }
                } else {
                    ProfileCard(g, { isEditingProfile = true }, Modifier.padding(horizontal = Space.gutter))
                }
                ArcadeSegments(
                    items = GarageSection.entries,
                    selected = g.section,
                    label = { it.label },
                    onSelect = { g.section = it },
                    modifier = if (layout.roomy) Modifier.padding(start = Space.gutter).widthIn(max = SEGMENTS_MAX_WIDTH) else Modifier.fillMaxWidth().padding(horizontal = Space.gutter),
                    tagRole = "section",
                )
                Box(Modifier.weight(1f)) {
                    when (g.section) {
                        GarageSection.Times -> TimesSection(app, layout)
                        GarageSection.Cars -> CarsSection(app, layout)
                        GarageSection.Unlocks -> UnlocksSection(app, layout, totals)
                    }
                }
            }
        }
    }
    if (isEditingProfile) ProfileDialog(g, onDismiss = { isEditingProfile = false })
}

private const val PROFILE_WEIGHT = 1.6f
private val SEGMENTS_MAX_WIDTH = 480.dp

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier) {
    val arcade = LocalArcadeType.current
    Panel(modifier.widthIn(min = STAT_TILE_MIN_WIDTH)) {
        Column(Modifier.padding(horizontal = Space.gutter, vertical = Space.gap), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label.uppercase(), style = arcade.ribbon.copy(fontSize = 10.sp), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Text(value, style = arcade.numberBig, color = MaterialTheme.colorScheme.primary, maxLines = 1)
        }
    }
}

@Composable
private fun ProfileCard(g: GarageController, onEdit: () -> Unit, modifier: Modifier) {
    val profile = g.garage.profile
    val extras = LocalExtras.current
    val arcade = LocalArcadeType.current
    val name = profile.playerName.ifBlank { "Player name not set" }
    Surface(
        modifier.fillMaxWidth(),
        shape = PanelShape,
        color = extras.paper,
        contentColor = extras.onPaper,
        border = BorderStroke(1.dp, extras.onPaper.copy(alpha = 0.35f)),
    ) {
        Row(
            Modifier.padding(start = Space.gap, top = Space.tight, bottom = Space.tight, end = Space.tight),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.gap),
        ) {
            Box(Modifier.size(46.dp).clip(SmallShape).background(extras.onPaper), contentAlignment = Alignment.Center) {
                Text(name.take(1).uppercase(), style = arcade.numberBig, color = extras.amber)
            }
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium, color = extras.onPaper, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    profile.cardNote.ifBlank { "No Aime card note" },
                    style = MaterialTheme.typography.bodySmall,
                    color = extras.onPaper.copy(alpha = 0.75f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            ArcadePlateButton(
                label = "Edit",
                onClick = onEdit,
                enabled = g.problem == null,
                modifier = Modifier.uiTag("edit-profile"),
                background = extras.onPaper,
                contentColor = extras.amber,
            )
        }
    }
}

@Composable
private fun ProfileDialog(g: GarageController, onDismiss: () -> Unit) {
    val name = rememberTextFieldState(g.garage.profile.playerName)
    val note = rememberTextFieldState(g.garage.profile.cardNote)
    FormDialog("Profile", "Save", onConfirm = { g.setProfile(Profile(name.text.trim().toString(), note.text.trim().toString())); onDismiss() }, onDismiss = onDismiss) {
        TextInput(name, "Player name")
        TextInput(note, "Aime card note")
    }
}

@Composable
private fun SectionBar(count: String, actionLabel: String, onAction: () -> Unit, enabled: Boolean, scan: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().heightIn(min = ACTIONS_HEIGHT), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.tight)) {
        SectionLabel(count, Modifier.weight(1f))
        Row(Modifier.width(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(Space.tight)) {
            if (scan != null) {
                ArcadeButton(onClick = scan, enabled = enabled, modifier = Modifier.weight(1f).uiTag("scan-photo")) { Text("Scan photo") }
            }
            ArcadeButton(onClick = onAction, enabled = enabled, modifier = Modifier.weight(1f).uiTag("section-action", actionLabel)) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Text(actionLabel)
            }
        }
    }
}

private val GRID_PADDING = PaddingValues(start = Space.gutter, end = Space.gutter, bottom = Space.gutter)

@Composable
private fun CarsSection(app: AppController, layout: GarageLayout) {
    val g = app.garage
    var adding by rememberSaveable { mutableStateOf(false) }
    LazyVerticalGrid(layout.columns, Modifier.fillMaxSize(), contentPadding = GRID_PADDING, horizontalArrangement = Arrangement.spacedBy(Space.tight), verticalArrangement = Arrangement.spacedBy(Space.tight)) {
        fullWidth("bar") { SectionBar("${g.garage.cars.size} ${if (g.garage.cars.size == 1) "car" else "cars"}", "Add car", { adding = true }, g.problem == null) }
        if (g.garage.cars.isEmpty()) {
            fullWidth("empty") { EmptyState("No cars yet", Modifier.heightIn(min = EMPTY_MIN_HEIGHT), body = "Add the cars you drive.") }
        } else {
            items(g.garage.cars, key = { it.id }) { car -> GarageCarCard(app, car, Modifier) }
        }
    }
    if (adding) AddCarDialog(app, null, onDismiss = { adding = false })
}

private val EMPTY_MIN_HEIGHT = 200.dp

@Composable
private fun GarageCarCard(app: AppController, car: GarageCar, modifier: Modifier) {
    val entry = app.catalog.find(EntryKind.Car, car.carId)
    Panel(modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = Space.tight, top = Space.tight, bottom = Space.tight, end = Space.tight), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
            RemoteImage(
                app.images,
                SegaImages.carFront(car.carId, 0),
                null,
                Modifier.size(CAR_THUMB_WIDTH, CAR_THUMB_HEIGHT).clip(SmallShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                missing = { MissingImage(IdacIcons.Car) },
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(car.nickname.ifBlank { entry?.title ?: "Car ${car.carId}" }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (car.nickname.isNotBlank()) {
                    Text(entry?.title ?: "Car ${car.carId}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (car.notes.isNotBlank()) Text(car.notes, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            ClassBadge(car.styleClass, Modifier.padding(horizontal = Space.tight))
            IconButton(onClick = { app.garage.removeCar(car.id) }, enabled = app.garage.problem == null, modifier = Modifier.uiTag("remove-car", car.id.toString())) {
                Icon(Icons.Filled.Delete, contentDescription = "Remove car")
            }
        }
    }
}

@Composable
private fun TimesSection(app: AppController, layout: GarageLayout) {
    val g = app.garage
    var adding by rememberSaveable { mutableStateOf(false) }
    LazyVerticalGrid(layout.columns, Modifier.fillMaxSize(), contentPadding = GRID_PADDING, horizontalArrangement = Arrangement.spacedBy(Space.tight), verticalArrangement = Arrangement.spacedBy(Space.tight)) {
        fullWidth("bar") {
            SectionBar(
                "${g.garage.bests.size} ${if (g.garage.bests.size == 1) "time" else "times"}",
                "Add time", { adding = true }, g.problem == null, app.photoPicker?.let { it::choose },
            )
        }
        if (g.garage.bests.isEmpty()) {
            fullWidth("empty") { EmptyState("No times yet", Modifier.heightIn(min = EMPTY_MIN_HEIGHT), body = "Log a best time to see its gap to the live record and top 100.") }
        } else {
            items(g.garage.bests, key = { it.id }) { best -> BestCard(app, best, Modifier) }
        }
    }
    if (adding) AddTimeDialog(app, onDismiss = { adding = false })
}

@Composable
private fun BestCard(app: AppController, best: PersonalBest, modifier: Modifier) {
    val g = app.garage
    val course = app.catalog.find(EntryKind.Course, best.courseId)
    val carId = best.styleId?.and(STYLE_ID_CAR_MASK)
    val carClass = best.styleId?.let { RouteClass.codes.getOrNull(it ushr STYLE_CLASS_SHIFT) }
    Panel(modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = Space.gutter, top = Space.tight, bottom = Space.gap, end = Space.tight)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(course?.let { app.glossary.title(it).text() } ?: "Course ${best.courseId}", style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.tight)) {
                        carClass?.let { ClassBadge(it) }
                        Text(
                            carId?.let { app.catalog.find(EntryKind.Car, it)?.title } ?: "Any car",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(onClick = { g.removeBest(best.id) }, enabled = g.problem == null, modifier = Modifier.uiTag("remove-time", best.id.toString())) { Icon(Icons.Filled.Delete, contentDescription = "Remove time") }
            }
            Row(Modifier.padding(top = Space.tight, end = Space.gutter), verticalAlignment = Alignment.Bottom) {
                Text(LapTime.format(best.timeMs), Modifier.weight(1f), style = LocalArcadeType.current.numberBig)
                Text(best.recordedOn, style = MaterialTheme.typography.bodySmall.merge(NumericStyle), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (best.driverName.isNotBlank() || best.grade.isNotBlank()) {
                Text(listOf(best.driverName, best.grade).filter(String::isNotBlank).joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
            }
            if (best.sectionSplitsMs.isNotEmpty()) {
                Text(best.sectionSplitsMs.joinToString(" · ", prefix = "Splits  ", transform = LapTime::format), style = MaterialTheme.typography.bodySmall.merge(NumericStyle))
            }
            if (best.note.isNotBlank()) {
                Text(best.note, Modifier.padding(end = Space.gutter, top = Space.hairline), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box(Modifier.padding(top = Space.gap, end = Space.gutter)) {
                when (val state = g.gaps[best.id]) {
                    null, GapState.Loading -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
                        CircularProgressIndicator(Modifier.padding(Space.hairline), strokeWidth = 2.dp)
                        Text("Comparing with the live board", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    is GapState.Unavailable -> Text(state.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    is GapState.Ready -> GapBlock(state.gap, state.calcDate)
                }
            }
        }
    }
}

private const val STYLE_ID_CAR_MASK = 0xFFFF

@Composable
private fun GapBlock(gap: Gap, calcDate: String) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.hairline)) {
        GapRow("Record", LapTime.format(gap.worldRecordMs), LapTime.formatGap(gap.toWorldRecordMs), faster = false)
        if (gap.topCutoffMs != null && gap.toTopCutoffMs != null) {
            GapRow("Top $TOP_CUTOFF_RANK", LapTime.format(gap.topCutoffMs), LapTime.formatGap(gap.toTopCutoffMs), faster = gap.toTopCutoffMs <= 0)
        }
        val place = gap.rank?.let { "Would rank #${groupDigits(it)} of ${groupDigits(gap.boardSize)}" } ?: "Slower than all ${groupDigits(gap.boardSize)} listed times"
        Text(place, Modifier.padding(top = Space.hairline), style = MaterialTheme.typography.bodyMedium)
        Text("Board updated $calcDate", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun GapRow(label: String, boardTime: String, gap: String, faster: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.widthIn(min = GAP_LABEL_WIDTH), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(boardTime, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium.merge(NumericStyle))
        Text(
            gap,
            style = LocalArcadeType.current.number,
            color = if (faster) LocalExtras.current.faster else LocalExtras.current.cyan,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun UnlocksSection(app: AppController, layout: GarageLayout, totals: UnlockTotals) {
    val g = app.garage
    var group by rememberSaveable { mutableStateOf(UnlockGroup.Styles) }
    val styles = g.garage.unlockedStyles.size
    val colors = g.garage.unlockedColors.size
    val header: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(Space.tight)) {
            Text(
                "$styles of ${totals.styles} car styles · $colors of ${totals.colors} paint colors",
                style = MaterialTheme.typography.bodyMedium.merge(NumericStyle),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ChipRow(UnlockGroup.entries, group, UnlockGroup::label, { group = it })
        }
    }
    when (group) {
        UnlockGroup.Styles -> StyleChecklist(app, layout, header)
        UnlockGroup.Colors -> ColorChecklist(app, layout, header)
        UnlockGroup.Custom -> CustomChecklist(app, layout, header)
    }
}

private class UnlockTotals(val styles: Int, val colors: Int) {
    companion object {
        fun of(cars: List<CatalogEntry>) = UnlockTotals(
            styles = cars.sumOf { it.classCodes.size },
            colors = cars.sumOf { car -> car.text(StrKey.COLORS).split('、').count { it.isNotEmpty() } },
        )
    }
}

@Composable
private fun StyleChecklist(app: AppController, layout: GarageLayout, header: @Composable () -> Unit) {
    val g = app.garage
    val cars = remember(app.catalog) { app.catalog.entries.filter { it.kind == EntryKind.Car } }
    LazyVerticalGrid(layout.columns, Modifier.fillMaxSize(), contentPadding = GRID_PADDING, horizontalArrangement = Arrangement.spacedBy(Space.tight), verticalArrangement = Arrangement.spacedBy(Space.tight)) {
        fullWidth("header") { header() }
        items(cars, key = { it.key }) { car ->
            Panel(Modifier.fillMaxWidth()) {
                Row(Modifier.heightIn(min = Space.rowMinHeight).padding(horizontal = Space.gutter, vertical = Space.tight), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(car.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(app.glossary.maker(car).text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(Modifier.padding(start = Space.gap), horizontalArrangement = Arrangement.spacedBy(Space.tight)) {
                        for (code in car.classCodes) {
                            val styleId = styleIdOf(car.id, code)
                            ArcadeChip(
                                label = code,
                                selected = styleId in g.garage.unlockedStyles,
                                onClick = { g.toggleStyle(styleId) },
                                enabled = g.problem == null,
                                icon = IdacIcons.routeClass(code),
                                modifier = Modifier.uiTag("style", styleId.toString()),
                            )
                        }
                    }
                }
            }
        }
    }
}

private val CHIP_ICON = 18.dp

@Composable
private fun ColorChecklist(app: AppController, layout: GarageLayout, header: @Composable () -> Unit) {
    val g = app.garage
    val cars = remember(app.catalog) { app.catalog.entries.filter { it.kind == EntryKind.Car } }
    var expanded by remember { mutableStateOf<Int?>(null) }
    LazyVerticalGrid(layout.columns, Modifier.fillMaxSize(), contentPadding = GRID_PADDING, horizontalArrangement = Arrangement.spacedBy(Space.tight), verticalArrangement = Arrangement.spacedBy(Space.tight)) {
        fullWidth("header") { header() }
        items(cars, key = { it.key }) { car ->
            val paints = paints(car)
            val owned = paints.indices.count { Garage.colorKey(car.id, it) in g.garage.unlockedColors }
            Panel(Modifier.fillMaxWidth()) {
                Surface(onClick = { expanded = if (expanded == car.id) null else car.id }, color = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface, modifier = Modifier.fillMaxWidth().uiTag("car-row", car.id.toString())) {
                    Row(Modifier.heightIn(min = Space.rowMinHeight).padding(horizontal = Space.gutter, vertical = Space.tight), verticalAlignment = Alignment.CenterVertically) {
                        Text(car.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("$owned/${paints.size}", style = MaterialTheme.typography.bodyMedium.merge(NumericStyle), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (expanded == car.id) {
                    paints.forEachIndexed { index, (name, hex) ->
                        val key = Garage.colorKey(car.id, index)
                        Row(Modifier.fillMaxWidth().heightIn(min = Space.control).padding(horizontal = Space.gutter), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
                            Checkbox(checked = key in g.garage.unlockedColors, onCheckedChange = { g.toggleColor(car.id, index) }, enabled = g.problem == null, modifier = Modifier.uiTag("color", key))
                            Swatch(hex)
                            Text(paintName(index, name).text(), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomChecklist(app: AppController, layout: GarageLayout, header: @Composable () -> Unit) {
    val g = app.garage
    var adding by rememberSaveable { mutableStateOf(false) }
    LazyVerticalGrid(layout.columns, Modifier.fillMaxSize(), contentPadding = GRID_PADDING, horizontalArrangement = Arrangement.spacedBy(Space.tight), verticalArrangement = Arrangement.spacedBy(Space.tight)) {
        fullWidth("header") { header() }
        fullWidth("bar") { SectionBar("${g.garage.customUnlocks.count { it.done }} of ${g.garage.customUnlocks.size} done", "Add item", { adding = true }, g.problem == null) }
        if (g.garage.customUnlocks.isEmpty()) {
            fullWidth("empty") { EmptyState("Nothing here yet", Modifier.heightIn(min = EMPTY_MIN_HEIGHT), body = "Track avatar parts, car decor and anything else you are unlocking.") }
        } else {
            items(g.garage.customUnlocks, key = { it.id }) { item ->
                Panel(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().heightIn(min = Space.rowMinHeight).padding(start = Space.gutter, end = Space.tight), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
                        Checkbox(checked = item.done, onCheckedChange = { g.toggleCustomUnlock(item.id) }, enabled = g.problem == null, modifier = Modifier.uiTag("unlock", item.id.toString()))
                        Column(Modifier.weight(1f)) {
                            Text(item.title, style = MaterialTheme.typography.bodyLarge)
                            Text(item.category.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { g.removeCustomUnlock(item.id) }, enabled = g.problem == null, modifier = Modifier.uiTag("remove-unlock", item.id.toString())) { Icon(Icons.Filled.Delete, contentDescription = "Remove item") }
                    }
                }
            }
        }
    }
    if (adding) {
        var category by rememberSaveable { mutableStateOf(UnlockCategory.Avatar) }
        val title = rememberTextFieldState()
        FormDialog("New unlock", "Add", enabled = title.text.isNotBlank(), onConfirm = { g.addCustomUnlock(category, title.text.toString()); adding = false }, onDismiss = { adding = false }) {
            ChipRow(UnlockCategory.entries, category, UnlockCategory::label, { category = it })
            TextInput(title, "Name")
        }
    }
}

@Composable
internal fun AddCarDialog(app: AppController, prefill: CatalogEntry?, onDismiss: () -> Unit) {
    val language = LocalDisplayLanguage.current
    val cars = remember(app.catalog) { app.catalog.entries.filter { it.kind == EntryKind.Car } }
    var carId by rememberSaveable { mutableStateOf((prefill ?: cars.first()).id) }
    val car = cars.find { it.id == carId } ?: cars.first()
    var styleClass by rememberSaveable { mutableStateOf(car.classCodes.first()) }
    val nickname = rememberTextFieldState()
    val notes = rememberTextFieldState()
    var picking by rememberSaveable { mutableStateOf(false) }
    FormDialog("Add car", "Add", onConfirm = { app.garage.addCar(car.id, styleClass, nickname.text.toString(), notes.text.toString()); onDismiss() }, onDismiss = onDismiss) {
        PickerField("Car", car.title, onClick = { picking = true })
        SectionLabel("Class")
        ChipRow(car.classCodes, styleClass, { it }, { styleClass = it })
        TextInput(nickname, "Nickname (optional)")
        TextInput(notes, "Notes (optional)", singleLine = false)
    }
    if (picking) {
        PickerDialog("Car", cars.map { PickerItem(it.id, it.title, app.glossary.maker(it).render(language)) }, car.id, onPick = { id ->
            val picked = cars.first { it.id == id }
            carId = picked.id
            if (styleClass !in picked.classCodes) styleClass = picked.classCodes.first()
            picking = false
        }, onDismiss = { picking = false })
    }
}

@Composable
internal fun AddTimeDialog(app: AppController, onDismiss: () -> Unit, scan: ScannedTime? = null) {
    val language = LocalDisplayLanguage.current
    val courses = remember(app.catalog) { app.catalog.entries.filter { it.kind == EntryKind.Course } }
    val cars = remember(app.catalog) { app.catalog.entries.filter { it.kind == EntryKind.Car } }
    var courseId by rememberSaveable { mutableStateOf(if (scan == null) courses.first().id else scan.courseId) }
    val course = courses.find { it.id == courseId }
    var carId by rememberSaveable { mutableStateOf(scan?.carId) }
    val car = cars.find { it.id == carId }
    fun defaultClass(picked: CatalogEntry?, selected: CatalogEntry?): String? {
        if (scan == null) return picked?.classCodes?.firstOrNull()
        val routeClass = selected?.classCodes?.firstOrNull()
        return routeClass?.takeIf { it in picked?.classCodes.orEmpty() } ?: picked?.classCodes?.firstOrNull()
    }
    var classTouched by rememberSaveable { mutableStateOf(false) }
    var styleClass by rememberSaveable { mutableStateOf(defaultClass(car, course)) }
    LaunchedEffect(courseId, carId) {
        if (scan != null && !classTouched) styleClass = defaultClass(car, course)
    }
    val time = rememberTextFieldState(scan?.time.orEmpty())
    val driver = rememberTextFieldState(scan?.driver.orEmpty())
    val grade = rememberTextFieldState(scan?.grade.orEmpty())
    val splits = rememberTextFieldState(scan?.splits.orEmpty())
    var splitError by rememberSaveable { mutableStateOf(false) }
    val note = rememberTextFieldState()
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(time) { snapshotFlow { time.text.toString() }.drop(1).collect { error = null } }
    FormDialog(if (scan == null) "Add time" else "Check result", "Save", onConfirm = {
        if (course == null) return@FormDialog
        val splitTimes = if (splits.text.isBlank()) emptyList() else splits.text.split(',').map {
            LapTime.parse(it) ?: run {
                splitError = true
                return@FormDialog
            }
        }
        splitError = false
        val styleId = car?.let { chosen -> styleClass?.let { styleIdOf(chosen.id, it) } }
        error = app.garage.addBest(
            course.id, styleId, time.text.toString(), if (scan == null) note.text.toString() else "Scanned photo",
            splitTimes, grade.text.toString(), driver.text.toString(),
        )
        if (error == null) onDismiss()
    }, onDismiss = onDismiss, enabled = course != null && app.garage.loaded && app.garage.problem == null, scanning = scan != null) {
        PickerField("Course", course?.let { app.glossary.title(it).text() } ?: "Choose course", onClick = { picking = "course" }, modifier = scanTag(scan, "course"))
        if (scan != null && course != null) {
            val variants = remember(app.catalog) { CourseVariants(app.catalog) }.of(course)
            if (variants.size > 1) VariantSwitcher(app, course, CourseName.parse(course.titleJa), variants) { courseId = it.id }
        }
        PickerField("Car", car?.title ?: "Any car", onClick = { picking = "car" }, modifier = scanTag(scan, "car"))
        car?.let { chosen -> ChipRow(chosen.classCodes, styleClass, { it }, { styleClass = it; classTouched = true }) }
        TextInput(time, "Time (m:ss.mmm)", scanTag(scan, "time"), isError = error != null, supporting = error)
        if (scan == null) {
            TextInput(note, "Note (optional)")
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.tight)) {
                TextInput(driver, "Driver name", Modifier.weight(2f).uiTag("driver"))
                TextInput(grade, "Grade", Modifier.weight(1f).uiTag("grade"))
            }
            TextInput(splits, "Section splits", Modifier.uiTag("splits"), singleLine = false, isError = splitError,
                supporting = if (splitError) "Separate times with commas, for example 1:02.123, 2:05.456." else null)
        }
    }
    when (picking) {
        "course" -> PickerDialog("Course", courses.map { PickerItem(it.id, app.glossary.title(it).render(language)) }, courseId, onPick = { id ->
            courseId = id as Int
            picking = null
        }, onDismiss = { picking = null })
        "car" -> PickerDialog("Car", listOf(PickerItem(ANY_CAR, "Any car")) + cars.map { PickerItem(it.id, it.title, app.glossary.maker(it).render(language)) }, car?.id ?: ANY_CAR, onPick = { id ->
            val picked = cars.find { it.id == id }
            carId = picked?.id
            if (scan == null || !classTouched || styleClass !in picked?.classCodes.orEmpty()) {
                styleClass = defaultClass(picked, course)
            }
            picking = null
        }, onDismiss = { picking = null })
    }
}

@Composable
internal fun FormDialog(
    title: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    enabled: Boolean = true,
    scanning: Boolean = false,
    content: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.exposeTags().widthIn(max = 440.dp).fillMaxWidth().padding(horizontal = Space.gutter).heightIn(max = 640.dp),
            shape = PanelShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(Modifier.padding(Space.gutter), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                SectionRibbon(title, color = LocalExtras.current.signalRed)
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) { content() }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss, modifier = Modifier.uiTag(if (scanning) "close" else "dialog-cancel")) { Text("Cancel") }
                    if (confirmLabel.isNotEmpty()) {
                        ArcadeButton(onClick = onConfirm, enabled = enabled, modifier = Modifier.padding(start = Space.tight).uiTag(if (scanning) "save" else "dialog-confirm")) { Text(confirmLabel) }
                    }
                }
            }
        }
    }
}
