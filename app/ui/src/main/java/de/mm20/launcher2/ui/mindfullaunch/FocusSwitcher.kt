package de.mm20.launcher2.ui.mindfullaunch

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.mindfullaunch.ActiveFocus
import de.mm20.launcher2.mindfullaunch.FocusMode
import de.mm20.launcher2.ui.R
import kotlinx.coroutines.delay
import java.util.Date
import kotlin.math.abs

/** A stable, pleasant color per mode, so modes are easy to tell apart. */
private val ModeColors = listOf(
    Color(0xFF7C9CFF), Color(0xFFFF8A80), Color(0xFF66D9A6), Color(0xFFFFC46B),
    Color(0xFFC792EA), Color(0xFF5CC8E6), Color(0xFFFF9EC7), Color(0xFFA5D66B),
)

internal fun FocusMode.color(): Color = ModeColors[abs(id.hashCode()) % ModeColors.size]

@Composable
internal fun ModeAvatar(mode: FocusMode, size: Dp = 32.dp) {
    val c = mode.color()
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(c),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            mode.name.trim().take(1).uppercase(),
            style = if (size > 36.dp) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = if (c.luminance() > 0.5f) Color(0xFF1B1B1F) else Color.White,
        )
    }
}

/**
 * Focus mode switcher on top of the app drawer. Off: a row of mode pills. On: a card with the
 * mode, time left and a progress bar. Starting or switching opens a sheet with the modes and
 * durations.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FocusSwitcher(
    modes: List<FocusMode>,
    active: ActiveFocus?,
    onStart: (id: String, minutes: Int?) -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var sheetFor by remember { mutableStateOf<String?>(null) }

    AnimatedContent(
        targetState = active?.mode?.id,
        transitionSpec = {
            (fadeIn(tween(250)) + scaleIn(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow), initialScale = 0.96f)) togetherWith
                    fadeOut(tween(150))
        },
        label = "focusSwitcher",
        modifier = modifier,
    ) { activeId ->
        val focus = active?.takeIf { it.mode.id == activeId }
        if (focus != null) {
            ActiveFocusCard(
                focus = focus,
                onSwitch = { sheetFor = focus.mode.id },
                onEnd = onEnd,
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (mode in modes) {
                    ModePill(mode) { sheetFor = mode.id }
                }
            }
        }
    }

    val initial = sheetFor
    if (initial != null) {
        FocusStartSheet(
            modes = modes,
            initialModeId = initial,
            activeId = active?.mode?.id,
            onDismiss = { sheetFor = null },
            onStart = { id, minutes ->
                sheetFor = null
                onStart(id, minutes)
            },
        )
    }
}

@Composable
private fun ModePill(mode: FocusMode, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .height(40.dp)
            .clip(CircleShape)
            .background(colors.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .padding(start = 4.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ModeAvatar(mode, 32.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            mode.name,
            style = MaterialTheme.typography.labelLarge,
            color = colors.onSurface,
            maxLines = 1,
        )
    }
}

@Composable
private fun rememberNow(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000)
            now = System.currentTimeMillis()
        }
    }
    return now
}

@Composable
private fun ActiveFocusCard(
    focus: ActiveFocus,
    onSwitch: () -> Unit,
    onEnd: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val accent = focus.mode.color()
    val now = rememberNow()
    val end = focus.endsAt
    val start = focus.startedAt
    val progressTarget = if (end != null && start != null && end > start) {
        ((now - start).toFloat() / (end - start)).coerceIn(0f, 1f)
    } else null
    val progress by animateFloatAsState(progressTarget ?: 0f, tween(600), label = "progress")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(colors.surfaceContainerHigh)
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(28.dp))
            .clickable(onClick = onSwitch)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ModeAvatar(focus.mode, 44.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.focus_card_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = accent,
                )
                Text(
                    focus.mode.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    timeLeftText(end, now),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurface,
                )
                Text(
                    pluralStringResource(
                        R.plurals.focus_allowed_count,
                        focus.mode.allowedPackages.size,
                        focus.mode.allowedPackages.size,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        if (progressTarget != null) {
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.18f))
            ) {
                // Shrinks as time runs out
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth((1f - progress).coerceIn(0.02f, 1f))
                        .clip(CircleShape)
                        .background(accent)
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (end != null) {
                Text(
                    stringResource(R.string.focus_until, DateFormat.getTimeFormat(LocalContext.current).format(Date(end))),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            TextButton(onClick = onSwitch) { Text(stringResource(R.string.focus_switch)) }
            Spacer(Modifier.width(4.dp))
            FilledTonalButton(onClick = onEnd) { Text(stringResource(R.string.focus_end)) }
        }
    }
}

@Composable
private fun timeLeftText(end: Long?, now: Long): String {
    if (end == null) return stringResource(R.string.focus_no_end)
    val minutes = ((end - now) / 60_000).coerceAtLeast(0)
    val text = when {
        minutes < 60 -> "$minutes min"
        minutes % 60 == 0L -> "${minutes / 60} h"
        else -> "${minutes / 60} h ${minutes % 60} min"
    }
    return stringResource(R.string.focus_left, text)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun FocusStartSheet(
    modes: List<FocusMode>,
    initialModeId: String,
    activeId: String?,
    onDismiss: () -> Unit,
    onStart: (id: String, minutes: Int?) -> Unit,
    onEnd: (() -> Unit)? = null,
) {
    var selected by remember { mutableStateOf(initialModeId) }
    val context = LocalContext.current
    val mode = modes.find { it.id == selected } ?: modes.firstOrNull() ?: return
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
        ) {
            Text(
                stringResource(R.string.focus_sheet_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            if (activeId != null) {
                Text(
                    stringResource(R.string.focus_sheet_leave_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
            // Modes
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (m in modes) {
                    val isSel = m.id == selected
                    val bg by animateColorAsState(
                        if (isSel) m.color().copy(alpha = 0.22f) else colors.surfaceContainerHigh,
                        label = "modeBg",
                    )
                    Row(
                        modifier = Modifier
                            .height(44.dp)
                            .clip(CircleShape)
                            .background(bg)
                            .border(
                                if (isSel) 1.5.dp else 0.dp,
                                if (isSel) m.color() else Color.Transparent,
                                CircleShape,
                            )
                            .clickable { selected = m.id }
                            .padding(start = 6.dp, end = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ModeAvatar(m, 32.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(m.name, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
            }
            Text(
                pluralStringResource(R.plurals.focus_allowed_count, mode.allowedPackages.size, mode.allowedPackages.size),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(top = 10.dp, start = 4.dp),
            )
            Spacer(Modifier.height(20.dp))
            Text(
                stringResource(R.string.focus_sheet_how_long),
                style = MaterialTheme.typography.labelLarge,
                color = colors.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            // Durations
            val options: List<Pair<String, Int?>> = listOf(
                pluralStringResource(R.plurals.focus_duration_minutes, 30, 30) to 30,
                pluralStringResource(R.plurals.focus_duration_hours, 1, 1) to 60,
                pluralStringResource(R.plurals.focus_duration_hours, 2, 2) to 120,
                pluralStringResource(R.plurals.focus_duration_hours, 4, 4) to 240,
                stringResource(R.string.focus_until_ended) to null,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                maxItemsInEachRow = 2,
            ) {
                for ((label, minutes) in options) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(64.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(colors.surfaceContainerHigh)
                            .clickable { onStart(mode.id, minutes) }
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Column {
                            Text(
                                label,
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.onSurface,
                            )
                            if (minutes != null) {
                                Text(
                                    stringResource(
                                        R.string.focus_until,
                                        DateFormat.getTimeFormat(context)
                                            .format(Date(System.currentTimeMillis() + minutes * 60_000L)),
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            val activeMode = modes.find { it.id == activeId }
            if (onEnd != null && activeMode != null) {
                Spacer(Modifier.height(12.dp))
                FilledTonalButton(
                    onClick = onEnd,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                ) {
                    Text(stringResource(R.string.focus_end_named, activeMode.name))
                }
            }
        }
    }
}

@Composable
internal fun focusEndText(focus: ActiveFocus): String {
    val context = LocalContext.current
    val end = focus.endsAt ?: return stringResource(R.string.focus_until_ended)
    return stringResource(R.string.focus_until, DateFormat.getTimeFormat(context).format(Date(end)))
}
