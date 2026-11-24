package de.mm20.launcher2.ui.launcher.widgets.clock

import android.Manifest
import android.app.AlarmManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.mindfullaunch.MindfulLaunch
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.mindfullaunch.MindfulLaunchGate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import java.util.Date
import kotlin.math.abs

/**
 * Process wide stopwatch, so it keeps running while the launcher is in the background.
 */
internal object ClockStopwatch {
    var running by mutableStateOf(false)
        private set
    private var startedAt by mutableLongStateOf(0L)
    private var accumulated by mutableLongStateOf(0L)

    fun elapsed(now: Long = System.currentTimeMillis()): Long =
        accumulated + if (running) now - startedAt else 0L

    val isZero: Boolean get() = !running && accumulated == 0L

    fun toggle() {
        val now = System.currentTimeMillis()
        if (running) {
            accumulated += now - startedAt
            running = false
        } else {
            startedAt = now
            running = true
        }
    }

    fun reset() {
        running = false
        accumulated = 0L
    }
}

/**
 * Wraps the clock with gestures:
 * - tap: next alarm and calendar event slide out below
 * - swipe sideways: switch between clock and stopwatch
 * - long press: start a focus mode
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ClockGestureHost(
    enabled: Boolean,
    clock: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var stopwatch by remember { mutableStateOf(false) }
    var showInfo by remember { mutableStateOf(false) }
    var showFocusMenu by remember { mutableStateOf(false) }

    LaunchedEffect(showInfo) {
        if (showInfo) {
            delay(7000)
            showInfo = false
        }
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .then(
                    if (enabled) Modifier
                        .pointerInput(Unit) {
                            var total = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { total = 0f },
                                onDragEnd = {
                                    if (abs(total) > 48.dp.toPx()) {
                                        stopwatch = !stopwatch
                                        showInfo = false
                                        haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                                    }
                                },
                            ) { change, amount ->
                                change.consume()
                                total += amount
                            }
                        }
                        .combinedClickable(
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() },
                            onClick = { if (!stopwatch) showInfo = !showInfo },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                showFocusMenu = true
                            },
                        )
                    else Modifier
                ),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = stopwatch,
                transitionSpec = {
                    val dir = if (targetState) 1 else -1
                    (slideInHorizontally(spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)) { dir * it / 3 } +
                            fadeIn(tween(250))) togetherWith
                            (slideOutHorizontally(tween(200)) { -dir * it / 3 } + fadeOut(tween(150)))
                },
                contentAlignment = Alignment.Center,
                label = "clockOrStopwatch",
            ) { sw ->
                if (sw) StopwatchFace() else clock()
            }
            FocusMenu(expanded = showFocusMenu, onDismiss = { showFocusMenu = false })
        }

        // Running stopwatch peeking out while the clock is shown
        AnimatedVisibility(
            visible = !stopwatch && !ClockStopwatch.isZero,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            StopwatchChip(onClick = { stopwatch = true })
        }

        AnimatedVisibility(
            visible = showInfo && !stopwatch,
            enter = fadeIn(tween(250)) + expandVertically(spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)),
            exit = fadeOut(tween(150)) + shrinkVertically(tween(200)),
        ) {
            UpNextCard(context)
        }
    }
}

@Composable
private fun rememberStopwatchTime(): Long {
    val time by produceState(ClockStopwatch.elapsed(), ClockStopwatch.running) {
        value = ClockStopwatch.elapsed()
        while (ClockStopwatch.running) {
            delay(31)
            value = ClockStopwatch.elapsed()
        }
    }
    return time
}

private fun formatStopwatch(ms: Long, centis: Boolean = true): String {
    val totalSeconds = ms / 1000
    val h = totalSeconds / 3600
    val m = (totalSeconds / 60) % 60
    val s = totalSeconds % 60
    val cs = (ms / 10) % 100
    val base = if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    return if (centis) "$base.%02d".format(cs) else base
}

@Composable
private fun StopwatchFace() {
    val time = rememberStopwatchTime()
    val content = LocalContentColor.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            formatStopwatch(time),
            fontSize = 56.sp,
            fontWeight = FontWeight.Light,
            fontFamily = FontFamily.Monospace,
            color = content,
        )
        Spacer(Modifier.size(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RoundControl(
                icon = if (ClockStopwatch.running) R.drawable.pause_24px_filled else R.drawable.play_arrow_24px,
                filled = true,
                onClick = { ClockStopwatch.toggle() },
            )
            RoundControl(
                icon = R.drawable.restart_alt_24px,
                filled = false,
                onClick = { ClockStopwatch.reset() },
            )
        }
    }
}

@Composable
private fun RoundControl(icon: Int, filled: Boolean, onClick: () -> Unit) {
    val content = LocalContentColor.current
    val haptic = LocalHapticFeedback.current
    Box(
        modifier = Modifier
            .size(52.dp)
            .clip(CircleShape)
            .background(if (filled) content.copy(alpha = 0.22f) else content.copy(alpha = 0.08f))
            .combinedClickable(onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
                onClick()
            }),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = content)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StopwatchChip(onClick: () -> Unit) {
    val time = rememberStopwatchTime()
    val content = LocalContentColor.current
    Row(
        modifier = Modifier
            .padding(top = 4.dp)
            .clip(CircleShape)
            .background(content.copy(alpha = 0.12f))
            .combinedClickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.timer_24px), null, tint = content, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            formatStopwatch(time, centis = false),
            style = MaterialTheme.typography.labelLarge,
            fontFamily = FontFamily.Monospace,
            color = content,
        )
    }
}

private data class UpNext(
    val alarmTime: Long?,
    val eventTitle: String?,
    val eventStart: Long?,
    val eventId: Long?,
)

private suspend fun loadUpNext(context: Context): UpNext = withContext(Dispatchers.IO) {
    val alarm = context.getSystemService(AlarmManager::class.java)?.nextAlarmClock?.triggerTime
    var title: String? = null
    var start: Long? = null
    var id: Long? = null
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED) {
        val now = System.currentTimeMillis()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, now)
            ContentUris.appendId(it, now + 7 * 24 * 3_600_000L)
        }.build()
        try {
            context.contentResolver.query(
                uri,
                arrayOf(
                    CalendarContract.Instances.TITLE,
                    CalendarContract.Instances.BEGIN,
                    CalendarContract.Instances.EVENT_ID,
                    CalendarContract.Instances.ALL_DAY,
                ),
                "${CalendarContract.Instances.END} >= ? AND ${CalendarContract.Instances.ALL_DAY} = 0",
                arrayOf(now.toString()),
                "${CalendarContract.Instances.BEGIN} ASC",
            )?.use { c ->
                if (c.moveToFirst()) {
                    title = c.getString(0)
                    start = c.getLong(1)
                    id = c.getLong(2)
                }
            }
        } catch (e: Exception) {
            // no calendar provider
        }
    }
    UpNext(alarm, title, start, id)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun UpNextCard(context: Context) {
    val upNext by produceState<UpNext?>(null) { value = loadUpNext(context) }
    val content = LocalContentColor.current
    val timeFormat = DateFormat.getTimeFormat(context)
    val data = upNext ?: return
    Column(
        modifier = Modifier
            .padding(top = 8.dp)
            .widthIn(max = 320.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(content.copy(alpha = 0.10f))
            .padding(vertical = 6.dp),
    ) {
        if (data.alarmTime == null && data.eventStart == null) {
            Text(
                stringResource(R.string.clock_up_next_nothing),
                style = MaterialTheme.typography.bodyMedium,
                color = content.copy(alpha = 0.8f),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        data.alarmTime?.let { t ->
            UpNextRow(
                icon = R.drawable.alarm_24px,
                title = timeFormat.format(Date(t)),
                subtitle = relativeTime(t),
                onClick = {
                    context.tryStartActivity(
                        Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                },
            )
        }
        if (data.eventStart != null) {
            UpNextRow(
                icon = R.drawable.event_24px,
                title = data.eventTitle ?: "",
                subtitle = timeFormat.format(Date(data.eventStart)) + " · " + relativeTime(data.eventStart),
                onClick = {
                    val id = data.eventId ?: return@UpNextRow
                    context.tryStartActivity(
                        Intent(Intent.ACTION_VIEW)
                            .setData(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                },
            )
        }
    }
}

@Composable
private fun relativeTime(t: Long): String {
    val minutes = ((t - System.currentTimeMillis()) / 60_000).coerceAtLeast(0)
    return when {
        minutes < 1 -> stringResource(R.string.clock_up_next_now)
        minutes < 60 -> stringResource(R.string.clock_up_next_in, "$minutes min")
        minutes < 48 * 60 -> stringResource(
            R.string.clock_up_next_in,
            if (minutes % 60 == 0L) "${minutes / 60} h" else "${minutes / 60} h ${minutes % 60} min"
        )
        else -> stringResource(R.string.clock_up_next_in, pluralStringResource(R.plurals.clock_days, (minutes / 1440).toInt(), (minutes / 1440).toInt()))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun UpNextRow(icon: Int, title: String, subtitle: String, onClick: () -> Unit) {
    val content = LocalContentColor.current
    Row(
        modifier = Modifier
            .combinedClickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), null, tint = content, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = content.copy(alpha = 0.75f),
                maxLines = 1,
            )
        }
    }
}

/**
 * Pick a focus mode, then how long. Leaving an active one goes through the pause screen.
 */
@Composable
private fun FocusMenu(expanded: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val mindfulLaunch: MindfulLaunch = koinInject()
    val data by mindfulLaunch.data.collectAsStateWithLifecycle()
    val active by mindfulLaunch.activeFocus.collectAsStateWithLifecycle()
    var picked by remember(expanded) { mutableStateOf<String?>(null) }
    val modes = data?.focusModes ?: emptyList()

    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        val modeId = picked
        if (modes.isEmpty()) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.clock_focus_none)) },
                onClick = onDismiss,
                enabled = false,
            )
        } else if (modeId == null) {
            for (mode in modes) {
                DropdownMenuItem(
                    text = {
                        Text(
                            if (active?.mode?.id == mode.id) "${mode.name} ✓" else mode.name,
                            fontWeight = if (active?.mode?.id == mode.id) FontWeight.SemiBold else null,
                        )
                    },
                    leadingIcon = { Icon(painterResource(R.drawable.do_not_disturb_on_24px), null) },
                    onClick = { picked = mode.id },
                )
            }
            if (active != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.focus_end)) },
                    onClick = {
                        onDismiss()
                        MindfulLaunchGate.changeFocus(context) { mindfulLaunch.endFocus() }
                    },
                )
            }
        } else {
            for (minutes in listOf(30, 60, 120, 240)) {
                DropdownMenuItem(
                    text = {
                        Text(
                            if (minutes < 60) pluralStringResource(R.plurals.focus_duration_minutes, minutes, minutes)
                            else pluralStringResource(R.plurals.focus_duration_hours, minutes / 60, minutes / 60)
                        )
                    },
                    onClick = {
                        onDismiss()
                        MindfulLaunchGate.changeFocus(context) { mindfulLaunch.startFocus(modeId, minutes) }
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.focus_until_ended)) },
                onClick = {
                    onDismiss()
                    MindfulLaunchGate.changeFocus(context) { mindfulLaunch.startFocus(modeId, null) }
                },
            )
        }
    }
}
