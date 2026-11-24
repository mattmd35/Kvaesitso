package de.mm20.launcher2.ui.mindfullaunch

import android.text.format.DateFormat
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.mindfullaunch.ActiveFocus
import de.mm20.launcher2.mindfullaunch.FocusMode
import de.mm20.launcher2.ui.R
import java.util.Date

/**
 * Quick focus mode switcher on top of the app drawer: "Off" plus one chip per mode. Tapping a
 * mode asks for how long, the active one shows until when it runs.
 */
@Composable
fun FocusSwitcher(
    modes: List<FocusMode>,
    active: ActiveFocus?,
    onStart: (id: String, minutes: Int?) -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(R.drawable.do_not_disturb_on_24px),
            contentDescription = stringResource(R.string.focus_modes),
            tint = if (active != null) MaterialTheme.colorScheme.tertiary
            else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(start = 4.dp)
                .size(20.dp),
        )
        FocusChip(
            label = stringResource(R.string.focus_off),
            selected = active == null,
            onClick = { if (active != null) onEnd() },
        )
        for (mode in modes) {
            val isActive = active?.mode?.id == mode.id
            var menu by remember { mutableStateOf(false) }
            Box {
                FocusChip(
                    label = if (isActive) "${mode.name} · ${focusEndText(active!!)}" else mode.name,
                    selected = isActive,
                    onClick = { menu = true },
                )
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    for (minutes in listOf(30, 60, 120, 240)) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (minutes < 60) pluralStringResource(R.plurals.focus_duration_minutes, minutes, minutes)
                                    else pluralStringResource(R.plurals.focus_duration_hours, minutes / 60, minutes / 60)
                                )
                            },
                            onClick = {
                                menu = false
                                onStart(mode.id, minutes)
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.focus_until_ended)) },
                        onClick = {
                            menu = false
                            onStart(mode.id, null)
                        },
                    )
                    if (isActive) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.focus_end)) },
                            onClick = {
                                menu = false
                                onEnd()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FocusChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        if (selected) colors.tertiaryContainer else colors.surfaceContainerHigh,
        animationSpec = tween(250),
        label = "bg",
    )
    val fg by animateColorAsState(
        if (selected) colors.onTertiaryContainer else colors.onSurfaceVariant,
        animationSpec = tween(250),
        label = "fg",
    )
    Box(
        modifier = Modifier
            .height(34.dp)
            .clip(CircleShape)
            .background(bg)
            .clickable(onClick = onClick)
            .animateContentSize(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow))
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1)
    }
}

@Composable
internal fun focusEndText(focus: ActiveFocus): String {
    val context = LocalContext.current
    val end = focus.endsAt ?: return stringResource(R.string.focus_until_ended)
    return stringResource(R.string.focus_until, DateFormat.getTimeFormat(context).format(Date(end)))
}
