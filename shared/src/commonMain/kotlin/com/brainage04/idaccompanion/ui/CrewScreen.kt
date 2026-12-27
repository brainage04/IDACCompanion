package com.brainage04.idaccompanion.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.brainage04.idaccompanion.app.AppController
import com.brainage04.idaccompanion.app.Loadable
import com.brainage04.idaccompanion.catalog.EntryKind
import com.brainage04.idaccompanion.domain.ConstData
import com.brainage04.idaccompanion.domain.LapTime
import com.brainage04.idaccompanion.sega.ImageRepository
import com.brainage04.idaccompanion.sega.SegaImages
import com.brainage04.idaccompanion.tracking.Comparison
import com.brainage04.idaccompanion.tracking.DriverProfile
import com.brainage04.idaccompanion.tracking.Friend
import com.brainage04.idaccompanion.tracking.ME
import com.brainage04.idaccompanion.tracking.TrackingController

private const val EDIT_ME = -1
private const val ADD_FRIEND = -2
private val ROSTER_WIDTH = 320.dp

@Composable
internal fun CrewScreen(app: AppController, wide: Boolean) {
    val crew = app.tracking
    val data = crew.courses ?: (app.rankings.const as? Loadable.Ready)?.value
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Crew") {
            IconButton(onClick = crew::refresh, enabled = crew.canEdit && crew.hasDrivers, modifier = Modifier.uiTag("refresh")) {
                Icon(Icons.Filled.Refresh, contentDescription = "Refresh times")
            }
        }
        RefreshBar(crew.scanning || !crew.loaded && crew.problem == null)
        if (!crew.loaded) {
            crew.problem?.let { ErrorState(it, crew::start) }
            return@Column
        }
        ScanStatus(crew)
        Row(Modifier.fillMaxSize().padding(horizontal = Space.gutter), horizontalArrangement = Arrangement.spacedBy(Space.gutter)) {
            if (wide) {
                Column(Modifier.width(ROSTER_WIDTH).uiTag("roster").verticalScroll(rememberScrollState())) {
                    Roster(app, data) { editing = it }
                }
            }
            LazyColumn(Modifier.weight(1f).uiTag("list"), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                if (!wide) item { Roster(app, data) { editing = it } }
                if (crew.courseIds.isEmpty() && !crew.scanning) {
                    item {
                        EmptyState(
                            if (crew.lastScanAt != null) "No matching times" else "Find your crew’s times",
                            body = "Refresh to search SEGA’s public top 1000 on each course. Enter the exact driver name and home shop, or leave the shop blank to match any shop.",
                        )
                    }
                }
                items(crew.courseIds, key = { it }) { id ->
                    val title = data?.route(id)?.second?.name?.let { app.glossary.courseTitle(it) }
                        ?: app.catalog.find(EntryKind.Course, id)?.let { app.glossary.title(it) }
                    Panel(Modifier.fillMaxWidth().uiTag("course", id.toString())) {
                        Column(Modifier.padding(Space.gap), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                            Text(title?.text() ?: "Course $id", style = MaterialTheme.typography.titleMedium)
                            for (row in crew.friendComparison(id)) {
                                HorizontalDivider()
                                DriverRow(row, app.images)
                            }
                        }
                    }
                }
            }
        }
        editing?.let { DriverDialog(app, data, it) { editing = null } }
    }
}

private fun displayDate(value: String) = value.substringBefore(' ').replace('-', '/').split('/').reversed().joinToString("/")

@Composable
private fun ScanStatus(crew: TrackingController) {
    val progress = crew.progress
    val status = when {
        crew.scanning && progress.total == 0 -> "Loading courses…"
        crew.scanning -> "Scanning ${progress.done} / ${progress.total} courses"
        else -> crew.lastScanAt?.let { "Last scan ${displayDate(it)}" }
    }
    Column(Modifier.padding(horizontal = Space.gutter, vertical = Space.tight)) {
        status?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        crew.problem?.let {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(it, Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = crew::retry, enabled = crew.canEdit, modifier = Modifier.uiTag("retry")) { Text("Retry") }
            }
        }
    }
}

@Composable
private fun Roster(app: AppController, data: ConstData?, edit: (Int) -> Unit) {
    val crew = app.tracking
    val me = crew.settings.me
    val extras = LocalExtras.current
    Column(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
        SectionRibbon("My driver")
        Surface(Modifier.fillMaxWidth(), shape = PanelShape, color = extras.paper, contentColor = extras.onPaper) {
            Row(Modifier.padding(Space.gap), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
                Column(Modifier.weight(1f)) {
                    Text(me.name.ifBlank { "Set your driver name" }, style = MaterialTheme.typography.titleMedium)
                    if (me.shop.isNotBlank()) Text(me.shop, style = MaterialTheme.typography.bodyMedium)
                    data?.areas?.firstOrNull { it.id == me.areaId }?.let { Text(app.glossary.area(it.name).text(), style = MaterialTheme.typography.bodyMedium) }
                }
                ArcadePlateButton("Edit", { edit(EDIT_ME) }, Modifier.uiTag("edit-me"), crew.canEdit, extras.onPaper, extras.amber)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            SectionRibbon("Friends")
            ArcadeButton({ edit(ADD_FRIEND) }, Modifier.uiTag("add-friend"), crew.canEdit) { Text("Add friend") }
        }
        crew.settings.friends.forEachIndexed { index, friend ->
            Panel(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(start = Space.gap), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.tight)) {
                    Column(Modifier.weight(1f).padding(vertical = Space.tight)) {
                        Text(friend.name, style = MaterialTheme.typography.titleMedium)
                        if (friend.shop.isNotBlank()) Text(friend.shop, style = MaterialTheme.typography.bodyMedium)
                    }
                    ArcadePlateButton("Edit", { edit(index) }, Modifier.uiTag("edit-friend", "$index"), crew.canEdit)
                    IconButton({ crew.removeFriend(index) }, Modifier.uiTag("remove-friend", "$index"), enabled = crew.canEdit) {
                        Icon(Icons.Filled.Close, contentDescription = "Remove ${friend.name}")
                    }
                }
            }
        }
    }
}

@Composable
private fun DriverDialog(app: AppController, data: ConstData?, index: Int, dismiss: () -> Unit) {
    val crew = app.tracking
    val me = crew.settings.me
    val friend = crew.settings.friends.getOrNull(index)
    val own = index == EDIT_ME
    val name = rememberTextFieldState(if (own) me.name else friend?.name.orEmpty())
    val shop = rememberTextFieldState(if (own) me.shop else friend?.shop.orEmpty())
    var area by rememberSaveable { mutableStateOf(me.areaId) }
    var picking by rememberSaveable { mutableStateOf(false) }
    val title = when (index) {
        EDIT_ME -> "My driver"
        ADD_FRIEND -> "Add friend"
        else -> "Edit friend"
    }
    FormDialog(title, "Save", onConfirm = {
        val driver = name.text.trim().toString()
        val home = shop.text.trim().toString()
        when (index) {
            EDIT_ME -> crew.setMe(DriverProfile(driver, home, area))
            ADD_FRIEND -> crew.addFriend(Friend(driver, home))
            else -> crew.updateFriend(index, Friend(driver, home))
        }
        dismiss()
    }, onDismiss = dismiss, enabled = name.text.isNotBlank()) {
        TextInput(name, "Driver name")
        TextInput(shop, "Home shop (optional)")
        if (own) {
            if (data == null) {
                TextButton(app.rankings::loadConst, Modifier.uiTag("load-areas"), enabled = app.rankings.const is Loadable.Failed) { Text("Load areas") }
            } else {
                val language = LocalDisplayLanguage.current
                val areas = listOf(PickerItem("none", "Not set")) + data.areas.map { PickerItem(it.id, app.glossary.area(it.name).render(language)) }
                val selected = area ?: "none"
                PickerField("Area", areas.firstOrNull { it.key == selected }?.title ?: "Unknown area", { picking = true })
                if (picking) PickerDialog("Area", areas, selected, { area = it as? Int; picking = false }, { picking = false })
            }
        }
    }
}

@Composable
private fun DriverRow(row: Comparison, images: ImageRepository) {
    val hit = row.hit
    val own = row.driver.id == ME
    val extras = LocalExtras.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.hairline)) {
            Text(if (own) "${row.driver.name} (you)" else row.driver.name, style = MaterialTheme.typography.titleMedium)
            if (hit != null && hit.titleId.isNotEmpty()) {
                RemoteImage(images, SegaImages.title(hit.titleId), null, Modifier.height(TITLE_BANNER_HEIGHT).aspectRatio(TITLE_BANNER_ASPECT), ContentScale.Fit)
            }
            val shop = hit?.shop ?: row.driver.shop
            if (shop.isNotBlank()) Text(shop, style = MaterialTheme.typography.bodySmall)
            if (hit != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.tight)) {
                    hit.carClass?.let { ClassBadge(it) }
                    Text(hit.carName, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (hit == null) {
            Text("Not in top 1000", style = MaterialTheme.typography.bodyMedium)
        } else {
            Column(horizontalAlignment = Alignment.End) {
                Text("#${hit.rank} of ${hit.boardSize}", style = MaterialTheme.typography.labelMedium)
                Text(LapTime.format(hit.timeMs), style = LocalArcadeType.current.numberBig)
                row.gapMs?.let { Text(LapTime.formatGap(it), style = LocalArcadeType.current.number, color = if (it < 0) extras.faster else extras.cyan) }
                if (hit.updatedAt.isNotBlank()) Text(displayDate(hit.updatedAt), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
