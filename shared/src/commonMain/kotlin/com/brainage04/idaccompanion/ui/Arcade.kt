package com.brainage04.idaccompanion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** The steel-blue backdrop: a vertical gradient, faint diagonal slashes and a halftone dot grid. Drawn, not painted from a bitmap. */
@Composable
fun Modifier.arcadeBackground(): Modifier {
    val cs = MaterialTheme.colorScheme
    val slash = cs.onSurface.copy(alpha = 0.04f)
    val dot = cs.onSurface.copy(alpha = 0.07f)
    val top = cs.background
    val mid = cs.surface
    val bottom = cs.surfaceContainerLowest
    return drawBehind {
        drawRect(Brush.verticalGradient(listOf(top, mid, bottom)))
        val step = 56.dp.toPx()
        var x = -size.height
        while (x < size.width) {
            drawLine(slash, Offset(x, 0f), Offset(x + size.height, size.height), strokeWidth = 2.dp.toPx())
            x += step
        }
        val cell = 28.dp.toPx()
        val radius = 1.1.dp.toPx()
        var y = cell / 2f
        while (y < size.height) {
            var cx = cell / 2f
            while (cx < size.width) {
                drawCircle(dot, radius, Offset(cx, y))
                cx += cell
            }
            y += cell
        }
    }
}

/** A slanted section title bar with a hatch mark at its leading end, like the arcade's mode ribbons. */
@Composable
fun SectionRibbon(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = LocalExtras.current.signalRed,
    contentColor: Color = Color.White,
) {
    Row(modifier.height(24.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(7.dp).fillMaxHeight().background(contentColor.copy(alpha = 0.55f), SlantShape(3.dp)))
        Spacer(Modifier.width(3.dp))
        Box(
            Modifier.fillMaxHeight().background(color, SlantShape(4.dp)).padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text.uppercase(), style = LocalArcadeType.current.ribbon, color = contentColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The primary action: amber plate, dark bold label. */
@Composable
fun ArcadeButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalContentColor provides cs.onPrimary) {
        Box(
            modifier.heightIn(min = 40.dp).clip(SmallShape)
                .background(if (enabled) cs.primary else cs.primary.copy(alpha = 0.35f))
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), content = content)
        }
    }
}

/** A small slanted action tag, used for secondary actions like Edit. */
@Composable
fun ArcadePlateButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    background: Color = LocalExtras.current.signalRed,
    contentColor: Color = Color.White,
) {
    Box(
        modifier.heightIn(min = 32.dp).clip(SlantShape(6.dp))
            .background(if (enabled) background else background.copy(alpha = 0.4f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label.uppercase(), style = LocalArcadeType.current.ribbon, color = contentColor, maxLines = 1)
    }
}

/** A slanted filter toggle: amber fill with a bright edge when selected, steel plate otherwise. */
@Composable
fun ArcadeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
) {
    val cs = MaterialTheme.colorScheme
    val extras = LocalExtras.current
    val shape = SlantShape(8.dp)
    val bg = if (selected) extras.paper else cs.surfaceContainerHigh
    val fg = when {
        !enabled -> cs.onSurfaceVariant.copy(alpha = 0.45f)
        selected -> extras.onPaper
        else -> cs.onSurface
    }
    Row(
        modifier.heightIn(min = 36.dp).clip(shape).background(bg)
            .border(if (selected) 2.dp else 1.dp, if (selected) extras.amber else cs.outlineVariant, shape)
            .selectable(selected = selected, enabled = enabled, role = Role.Checkbox, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, Modifier.size(18.dp), tint = fg)
        Text(label, style = MaterialTheme.typography.labelLarge, color = fg, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (trailingIcon != null) Icon(trailingIcon, contentDescription = null, Modifier.size(18.dp), tint = fg)
    }
}

/** A row of slanted tabs, one per option (Rankings mode, Garage sections). */
@Composable
fun <T> ArcadeSegments(
    items: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    tagRole: String,
) {
    val cs = MaterialTheme.colorScheme
    val extras = LocalExtras.current
    Row(modifier.height(44.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEach { item ->
            val isSelected = item == selected
            val shape = SlantShape(8.dp)
            Box(
                Modifier.weight(1f).fillMaxHeight().uiTag(tagRole, label(item))
                    .selectable(selected = isSelected, role = Role.RadioButton, onClick = { onSelect(item) })
                    .clip(shape).background(if (isSelected) extras.paper else cs.surfaceContainerHigh)
                    .border(if (isSelected) 2.dp else 1.dp, if (isSelected) extras.amber else cs.outlineVariant, shape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(item).uppercase(),
                    Modifier.padding(horizontal = 6.dp),
                    style = LocalArcadeType.current.ribbon,
                    color = if (isSelected) extras.onPaper else cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
