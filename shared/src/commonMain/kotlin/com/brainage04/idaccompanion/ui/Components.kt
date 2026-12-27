package com.brainage04.idaccompanion.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.compositionLocalOf
import com.brainage04.idaccompanion.platform.exposeTags
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.brainage04.idaccompanion.catalog.normalizeSearch

/** Name of the screen being composed. Tags read it, so `idac.<screen>.<role>[.<id>]` needs no per-call screen argument. */
val LocalScreen = compositionLocalOf { "shell" }

private val TAG_UNSAFE = Regex("[^a-z0-9_]+")

private fun slug(text: String) = text.lowercase().replace(TAG_UNSAFE, "-").trim('-')

/** Stable tag `idac.<screen>.<role>[.<id>]`, exposed to UIAutomator as the resource-id on Android. */
@Composable
fun Modifier.uiTag(role: String, id: String? = null): Modifier =
    testTag(listOfNotNull("idac", LocalScreen.current, role, id?.let(::slug)?.takeIf { it.isNotEmpty() }).joinToString("."))

/** Lossless tag id for a picker or chip key: a sign or a non-ASCII character must not collapse into another key's tag. */
private fun pickerKeyId(key: Any): String = when (key) {
    is Number -> key.toString().replace('-', 'm')
    else -> key.toString().map { if (it.code < 128 && it.isLetterOrDigit()) it.lowercaseChar().toString() else "_" + it.code.toString(16) }
        .joinToString("").ifEmpty { "none" }
}

@Composable
fun Panel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, id: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    val border = BorderStroke(1.dp, colors.outlineVariant)
    if (onClick == null) {
        Surface(modifier, shape = PanelShape, color = colors.surfaceContainer, border = border) { Column(content = content) }
    } else {
        Surface(onClick, modifier.uiTag("panel", id), shape = PanelShape, color = colors.surfaceContainer, border = border) { Column(content = content) }
    }
}

@Composable
fun ClassBadge(code: String, modifier: Modifier = Modifier) {
    val extras = LocalExtras.current
    val (background, foreground) = when (code) {
        "DH" -> extras.dh to extras.onDh
        "AR" -> extras.ar to extras.onAr
        else -> extras.hc to extras.onHc
    }
    Row(
        modifier.clip(SmallShape).background(background).padding(start = 5.dp, end = 7.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(IdacIcons.routeClass(code), contentDescription = null, Modifier.size(BADGE_ICON_SIZE), tint = foreground)
        Text(code, color = foreground, style = LocalArcadeType.current.badge, fontWeight = FontWeight.Bold)
    }
}

private val BADGE_ICON_SIZE = 13.dp

@Composable
fun ScreenHeader(title: String, modifier: Modifier = Modifier, actions: @Composable () -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().height(Space.field).padding(start = Space.gutter, end = Space.hairline),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(5.dp).height(24.dp).background(LocalExtras.current.amber, SlantShape(3.dp)))
        Text(
            title.uppercase(),
            Modifier.padding(start = 10.dp).weight(1f).semantics { heading() },
            style = LocalArcadeType.current.display,
            maxLines = 1,
        )
        actions()
        ChromeButtons()
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.width(3.dp).height(12.dp).background(LocalExtras.current.amber, SlantShape(2.dp)))
        Text(text.uppercase(), style = LocalArcadeType.current.ribbon.copy(fontSize = 11.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun SearchField(state: TextFieldState, placeholder: String, modifier: Modifier = Modifier, role: String = "search") {
    val colors = MaterialTheme.colorScheme
    OutlinedTextField(
        state = state,
        modifier = modifier.fillMaxWidth().uiTag(role),
        lineLimits = TextFieldLineLimits.SingleLine,
        placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = {
            if (state.text.isNotEmpty()) {
                IconButton(onClick = { state.clearText() }, modifier = Modifier.uiTag("$role-clear")) { Icon(Icons.Filled.Close, contentDescription = "Clear search") }
            }
        },
        shape = PanelShape,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = colors.surfaceContainer,
            unfocusedContainerColor = colors.surfaceContainer,
            focusedBorderColor = LocalExtras.current.amber,
            unfocusedBorderColor = colors.outlineVariant,
            cursorColor = LocalExtras.current.amber,
        ),
    )
}

@Composable
fun TextInput(
    state: TextFieldState,
    label: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    isError: Boolean = false,
    supporting: String? = null,
) {
    OutlinedTextField(
        state = state,
        modifier = modifier.fillMaxWidth().uiTag("field", label),
        lineLimits = if (singleLine) TextFieldLineLimits.SingleLine else TextFieldLineLimits.Default,
        label = { Text(label) },
        isError = isError,
        supportingText = supporting?.let { { Text(it) } },
        shape = PanelShape,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = LocalExtras.current.amber,
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            cursorColor = LocalExtras.current.amber,
        ),
    )
}

/** A closed picker: small label over the current value. Opens a [PickerDialog] from [onClick]. */
@Composable
fun PickerField(label: String, value: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().height(Space.field).uiTag("picker", label),
        enabled = enabled,
        shape = PanelShape,
        color = colors.surfaceContainer,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Row(Modifier.padding(start = Space.gutter, end = Space.tight), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label.uppercase(), style = LocalArcadeType.current.ribbon.copy(fontSize = 10.sp), color = colors.onSurfaceVariant)
                Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = colors.onSurfaceVariant)
        }
    }
}

class PickerItem(val key: Any, val title: String, val subtitle: String = "")

@Composable
fun PickerDialog(
    title: String,
    items: List<PickerItem>,
    selectedKey: Any?,
    onPick: (Any) -> Unit,
    onDismiss: () -> Unit,
    searchable: Boolean = items.size > 8,
) {
    val search = rememberTextFieldState()
    val query = search.text.toString()
    val shown = remember(items, query) {
        val tokens = normalizeSearch(query).split(' ').filter { it.isNotEmpty() }
        if (tokens.isEmpty()) items else items.filter { item ->
            val haystack = normalizeSearch("${item.title} ${item.subtitle}")
            tokens.all { haystack.contains(it) }
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.exposeTags().widthIn(max = 440.dp).fillMaxWidth().padding(horizontal = Space.gutter).heightIn(max = 600.dp),
            shape = PanelShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(Modifier.padding(vertical = Space.gutter)) {
                SectionRibbon(title, Modifier.padding(horizontal = Space.gutter), color = LocalExtras.current.signalRed)
                if (searchable) {
                    SearchField(search, "Search", Modifier.padding(horizontal = Space.gutter, vertical = Space.gap), role = "picker-search")
                } else {
                    Box(Modifier.height(Space.gap))
                }
                LazyColumn(Modifier.weight(1f, fill = false)) {
                    items(shown, key = { it.key }) { item ->
                        val selected = item.key == selectedKey
                        val extras = LocalExtras.current
                        Surface(
                            onClick = { onPick(item.key) },
                            color = if (selected) extras.amber else Color.Transparent,
                            contentColor = if (selected) extras.onAmber else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.fillMaxWidth().uiTag("picker-item", pickerKeyId(item.key)),
                        ) {
                            Row(
                                Modifier.heightIn(min = Space.control + Space.hairline).padding(horizontal = Space.gutter, vertical = Space.tight),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(item.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (item.subtitle.isNotEmpty()) {
                                        Text(
                                            item.subtitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (selected) extras.onAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                if (selected) Icon(Icons.Filled.Check, contentDescription = "Selected")
                            }
                        }
                    }
                }
                if (shown.isEmpty()) {
                    Text("No matches.", Modifier.padding(Space.gutter), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = Space.tight), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss, modifier = Modifier.uiTag("picker-cancel")) { Text("Cancel") }
                }
            }
        }
    }
}

/** [key] names a chip in its tag. Pass it when [label] follows the display language. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> ChipRow(
    items: List<T>,
    selected: T?,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: (T) -> Boolean = { true },
    icon: (T) -> ImageVector? = { null },
    key: ((T) -> Any)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(Space.tight), verticalArrangement = Arrangement.spacedBy(Space.tight), itemVerticalAlignment = Alignment.CenterVertically) {
        for (item in items) {
            ArcadeChip(
                label = label(item),
                selected = item == selected,
                onClick = { onSelect(item) },
                enabled = enabled(item),
                icon = icon(item),
                modifier = Modifier.uiTag("chip", key?.let { pickerKeyId(it(item)) } ?: label(item)),
            )
        }
        trailing?.invoke()
    }
}

@Composable
fun EmptyState(title: String, modifier: Modifier = Modifier, body: String? = null) {
    Column(modifier.fillMaxSize().padding(Space.section).uiTag("empty"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (body != null) {
            Text(body, Modifier.padding(top = Space.tight), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

@Composable
fun ErrorState(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().padding(Space.section).uiTag("error"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(message, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        ArcadeButton(onClick = onRetry, modifier = Modifier.padding(top = Space.gutter).uiTag("error-retry")) { Text("Try again") }
    }
}

@Composable
fun Fact(label: String, value: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = Space.hairline), verticalAlignment = Alignment.Top) {
        Text(label, Modifier.width(FACT_LABEL_WIDTH), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}

private val FACT_LABEL_WIDTH = 120.dp

@Composable
fun Swatch(hex: String, modifier: Modifier = Modifier) {
    val color = parseHexColor(hex)
    Box(modifier.size(20.dp).background(color, CircleShape))
}

internal fun parseHexColor(hex: String): Color {
    val value = hex.removePrefix("#").toLongOrNull(16) ?: return Color.Gray
    return Color(0xFF000000 or value)
}
