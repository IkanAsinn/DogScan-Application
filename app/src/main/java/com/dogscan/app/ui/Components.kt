package com.dogscan.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dogscan.app.R

@Composable
fun DogIcon(@DrawableRes icon: Int, modifier: Modifier = Modifier, size: Dp = 24.dp, tint: Color = LocalContentColor.current) =
    Icon(painterResource(icon), contentDescription = null, modifier = modifier.size(size), tint = tint)

/** Round 48 dp icon button. [label] is read out by screen readers. */
@Composable
fun IconAction(
    @DrawableRes icon: Int, label: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current, enabled: Boolean = true,
) = Box(
    modifier.size(48.dp).clip(CircleShape).alpha(if (enabled) 1f else .4f)
        .clickable(enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = label },
    contentAlignment = Alignment.Center,
) { DogIcon(icon, tint = tint) }

/** Title row with a back button, used by every screen except home. Pads for the status bar. */
@Composable
fun ScreenHeader(
    title: String, subtitle: String?, onBack: () -> Unit, modifier: Modifier = Modifier, dark: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) = Row(
    modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp),
    horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
) {
    val color = if (dark) Color.White else DogColors.Ink
    IconAction(R.drawable.ic_back, stringResource(R.string.back), onBack, tint = color)
    Column(Modifier.weight(1f)) {
        Text(title, Modifier.semantics { heading() }, color = color, style = MaterialTheme.typography.titleLarge,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (subtitle != null) Text(subtitle, color = if (dark) DogColors.DarkMuted else DogColors.Muted,
            style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    actions()
}

/** The one yellow button that moves the user forward. As wide as its text: it sits at the right end of an [ActionBar]. */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null, enabled: Boolean = true) =
    FilledButton(text, onClick, modifier.height(44.dp), DogColors.Yellow, DogColors.Ink, icon, enabled)

/** Dark or gray button next to or instead of the yellow one. */
@Composable
fun SecondaryButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null,
    container: Color = DogColors.Ink, content: Color = Color.White, enabled: Boolean = true,
) = FilledButton(text, onClick, modifier.height(44.dp), container, content, icon, enabled)

@Composable
private fun FilledButton(
    text: String, onClick: () -> Unit, modifier: Modifier, container: Color, content: Color, @DrawableRes icon: Int?, enabled: Boolean,
) = Row(
    modifier.alpha(if (enabled) 1f else .45f).clip(DogShapes.Main).background(container)
        .clickable(enabled, role = Role.Button, onClick = onClick).padding(horizontal = 18.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
) {
    if (icon != null) DogIcon(icon, size = 20.dp, tint = content)
    Text(text, color = content, style = MaterialTheme.typography.titleSmall, maxLines = 1)
}

/** White button with a thin dark border. */
@Composable
fun OutlineButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null) = Row(
    modifier.height(44.dp).clip(DogShapes.Main).border(BorderStroke(1.dp, DogColors.Ink), DogShapes.Main)
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 20.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
) {
    if (icon != null) DogIcon(icon, size = 20.dp, tint = DogColors.Ink)
    Text(text, color = DogColors.Ink, style = MaterialTheme.typography.titleSmall, maxLines = 1)
}

/** Filter chip: dark when selected. */
@Composable
fun FilterButton(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) = Box(
    modifier.height(44.dp).clip(DogShapes.Small).background(if (selected) DogColors.Ink else Color.White)
        .border(1.dp, if (selected) DogColors.Ink else DogColors.Line, DogShapes.Small)
        .selectable(selected, role = Role.RadioButton, onClick = onClick).padding(horizontal = 14.dp),
    contentAlignment = Alignment.Center,
) { Text(text, color = if (selected) Color.White else DogColors.Ink, style = MaterialTheme.typography.labelLarge, maxLines = 1) }

/** Two or more equal choices in one track, for example "Same as PC" and "Reading view". */
@Composable
fun SegmentedChoice(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, dark: Boolean = false) = Row(
    modifier.fillMaxWidth().clip(DogShapes.Main).background(if (dark) DogColors.DarkPanel else DogColors.Segment).padding(4.dp),
) {
    options.forEachIndexed { index, text ->
        val on = index == selected
        Box(
            Modifier.weight(1f).height(40.dp).clip(DogShapes.Small)
                .background(if (!on) Color.Transparent else if (dark) DogColors.DarkSelected else Color.White)
                .selectable(on, role = Role.RadioButton) { onSelect(index) },
            contentAlignment = Alignment.Center,
        ) { Text(text, color = if (dark) Color.White else DogColors.Ink, style = MaterialTheme.typography.titleSmall, maxLines = 1) }
    }
}

/**
 * The white bar at the bottom of a screen that changes something: small [tools] on the left, one compact [action] on
 * the right. The rest of the screen belongs to the document.
 */
@Composable
fun ActionBar(
    action: String, onAction: () -> Unit, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null, enabled: Boolean = true,
    tools: @Composable RowScope.() -> Unit = {},
) = Column(modifier.fillMaxWidth().background(Color.White)) {
    HorizontalDivider(color = DogColors.Line)
    val density = LocalDensity.current
    // A fixed height, so very large system fonts stop growing at 130 %.
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.3f))) {
        Row(
            Modifier.navigationBarsPadding().fillMaxWidth().height(64.dp).padding(start = 8.dp, end = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp), content = tools)
            PrimaryButton(action, onAction, icon = icon, enabled = enabled)
        }
    }
}

/** A small icon above a label, for the left side of an [ActionBar]. */
@Composable
fun ToolAction(
    @DrawableRes icon: Int, text: String, onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean = false, enabled: Boolean = true,
) = Column(
    modifier.widthIn(min = 60.dp).height(52.dp).alpha(if (enabled) 1f else .4f).clip(DogShapes.Small)
        .clickable(enabled, role = Role.Button, onClick = onClick).padding(horizontal = 6.dp),
    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
) {
    val tint = if (selected) DogColors.Ink else DogColors.Muted
    DogIcon(icon, size = 20.dp, tint = tint)
    Text(text, color = tint, style = if (selected) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium, maxLines = 1)
}

/** Icon above a label, sharing the width equally, for bars without a main button. */
@Composable
fun RowScope.BarAction(@DrawableRes icon: Int, text: String, onClick: () -> Unit, selected: Boolean = false, color: Color? = null) = Column(
    Modifier.weight(1f).height(56.dp).clip(DogShapes.Small)
        .clickable(role = Role.Button, onClick = onClick),
    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
) {
    val tint = color ?: if (selected) DogColors.Ink else DogColors.Muted
    DogIcon(icon, size = 22.dp, tint = tint)
    Text(text, color = tint, style = if (selected) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium, maxLines = 1)
}
