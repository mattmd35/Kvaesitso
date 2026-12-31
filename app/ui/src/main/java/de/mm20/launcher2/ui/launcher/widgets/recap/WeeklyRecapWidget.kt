package de.mm20.launcher2.ui.launcher.widgets.recap

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import de.mm20.launcher2.mindfullaunch.MindfulLaunch
import de.mm20.launcher2.mindfullaunch.Recap
import de.mm20.launcher2.mindfullaunch.RecapPeriod
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.mindfullaunch.MindfulText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs

/** Fixed corners, so the cards look the same whatever shape scheme the launcher uses. */
private val CardShape = RoundedCornerShape(20.dp)

private sealed interface RecapState {
    data object Loading : RecapState
    data object NoAccess : RecapState
    data class Ready(val recap: Recap) : RecapState
}

@Composable
fun WeeklyRecapWidget() {
    val context = LocalContext.current
    val mindfulLaunch: MindfulLaunch = koinInject()
    var periodIndex by rememberSaveable { mutableIntStateOf(RecapPeriod.Week.ordinal) }
    val period = RecapPeriod.entries[periodIndex]

    // Recomputed whenever the launcher comes back, so it doesn't go stale. Results are kept per
    // period, so switching back and forth is instant.
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }
    val cache = remember { mutableStateMapOf<RecapPeriod, RecapState>() }
    LaunchedEffect(period, refresh) {
        val recap = withContext(Dispatchers.IO) { mindfulLaunch.recap(period) }
        cache[period] = if (recap == null) RecapState.NoAccess else RecapState.Ready(recap)
    }
    val state = cache[period] ?: RecapState.Loading

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AnimatedContent(
                targetState = period,
                transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(120)) },
                label = "title",
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    stringResource(
                        when (it) {
                            RecapPeriod.Day -> R.string.recap_title_day
                            RecapPeriod.Week -> R.string.recap_title_week
                            RecapPeriod.Month -> R.string.recap_title_month
                        }
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            PeriodSelector(selected = periodIndex, onSelect = { periodIndex = it })
        }

        AnimatedContent(
            targetState = state,
            contentKey = { s -> if (s is RecapState.Ready) s.recap.period else s::class },
            transitionSpec = {
                (fadeIn(tween(280, delayMillis = 60)) togetherWith fadeOut(tween(140)))
            },
            label = "recap",
        ) { s ->
            Column {
                when (s) {
                    RecapState.Loading -> Spacer(Modifier.height(220.dp))
                    RecapState.NoAccess -> {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.recap_no_access),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(12.dp))
                        FilledTonalButton(onClick = {
                            context.startActivity(
                                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }) { Text(stringResource(R.string.recap_grant)) }
                    }

                    is RecapState.Ready -> RecapContent(s.recap)
                }
            }
        }
    }
}

/**
 * Day · Week · Month with a pill that slides to the selection.
 */
@Composable
private fun PeriodSelector(selected: Int, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val labels = listOf(
        stringResource(R.string.recap_period_day),
        stringResource(R.string.recap_period_week),
        stringResource(R.string.recap_period_month),
    )
    val itemWidth = 56.dp
    val pillX by animateDpAsState(
        itemWidth * selected,
        animationSpec = spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow),
        label = "pill",
    )
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(colors.surfaceContainerHigh)
            .padding(3.dp),
    ) {
        Box(
            Modifier
                .offset(x = pillX)
                .width(itemWidth)
                .height(30.dp)
                .clip(CircleShape)
                .background(colors.primary)
        )
        Row {
            labels.forEachIndexed { i, label ->
                val fg by animateColorAsState(
                    if (i == selected) colors.onPrimary else colors.onSurfaceVariant,
                    animationSpec = tween(200),
                    label = "fg",
                )
                Box(
                    modifier = Modifier
                        .width(itemWidth)
                        .height(30.dp)
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onSelect(i) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, style = MaterialTheme.typography.labelMedium, color = fg)
                }
            }
        }
    }
}

@Composable
private fun RecapContent(recap: Recap) {
    val colors = MaterialTheme.colorScheme
    Column {
        Spacer(Modifier.height(4.dp))
        Text(
            MindfulText.duration(recap.total),
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold,
            color = colors.onSurface,
        )
        Spacer(Modifier.height(6.dp))
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (recap.previousTotal > 0) {
                DeltaChip(current = recap.total, previous = recap.previousTotal, period = recap.period)
            }
            if (recap.unlocks > 0) {
                UnlockChip(recap.unlocks, recap.previousUnlocks)
            }
        }

        Spacer(Modifier.height(16.dp))
        Bars(recap)

        if (recap.topApps.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            val max = recap.topApps.first().second.coerceAtLeast(1)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for ((pkg, time) in recap.topApps) {
                    TopAppRow(pkg, time, time.toFloat() / max)
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile(
                label = stringResource(R.string.recap_watched),
                value = MindfulText.duration(recap.watchedTotal),
                detail = if (recap.previousWatchedTotal > 0) {
                    deltaText(recap.watchedTotal, recap.previousWatchedTotal, recap.period)
                } else null,
                modifier = Modifier.weight(1f),
            )
            StatTile(
                label = stringResource(R.string.recap_pause),
                value = if (recap.skips + recap.opens == 0) stringResource(R.string.recap_no_pauses)
                else pluralStringResource(R.plurals.recap_skips, recap.skips, recap.skips),
                detail = if (recap.skips + recap.opens == 0) null
                else pluralStringResource(R.plurals.recap_opens, recap.opens, recap.opens),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * "↓ 2 h less than last week": less screen time is the good direction.
 */
@Composable
private fun DeltaChip(current: Long, previous: Long, period: RecapPeriod) {
    val less = current <= previous
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (less) colors.tertiaryContainer else colors.errorContainer)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            deltaText(current, previous, period),
            style = MaterialTheme.typography.labelMedium,
            color = if (less) colors.onTertiaryContainer else colors.onErrorContainer,
        )
    }
}

/**
 * "84 unlocks · ↓ 12": fewer unlocks is the good direction.
 */
@Composable
private fun UnlockChip(unlocks: Int, previous: Int) {
    val colors = MaterialTheme.colorScheme
    val diff = unlocks - previous
    val text = buildString {
        append(pluralStringResource(R.plurals.recap_unlocks, unlocks, unlocks))
        if (previous > 0 && diff != 0) {
            append(" · ")
            append(if (diff < 0) "↓ ${-diff}" else "↑ $diff")
        }
    }
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(colors.secondaryContainer)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = colors.onSecondaryContainer)
    }
}

@Composable
private fun deltaText(current: Long, previous: Long, period: RecapPeriod): String {
    val than = stringResource(
        when (period) {
            RecapPeriod.Day -> R.string.recap_than_day
            RecapPeriod.Week -> R.string.recap_than_week
            RecapPeriod.Month -> R.string.recap_than_month
        }
    )
    val diff = abs(current - previous)
    if (diff < 60_000) return stringResource(R.string.recap_same, than)
    return if (current < previous) stringResource(R.string.recap_less, MindfulText.duration(diff), than)
    else stringResource(R.string.recap_more, MindfulText.duration(diff), than)
}

/**
 * Hours for a day, days for a week or month. The bars grow in one after the other.
 */
@Composable
private fun Bars(recap: Recap) {
    val colors = MaterialTheme.colorScheme
    val bars = recap.bars
    val max = bars.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
    val grow = remember(recap.period) { Animatable(0f) }
    LaunchedEffect(recap.period) { grow.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    val gap = when (recap.period) {
        RecapPeriod.Week -> 6.dp
        else -> 2.dp
    }
    val zone = ZoneId.systemDefault()
    val now = System.currentTimeMillis()
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        bars.forEachIndexed { i, (start, time) ->
            val isCurrent = when (recap.period) {
                RecapPeriod.Day -> now in start until start + 3_600_000L
                else -> i == bars.lastIndex
            }
            // Staggered: each bar starts growing a little after the one before
            val delay = i.toFloat() / bars.size * 0.5f
            val t = ((grow.value - delay) / (1f - delay)).coerceIn(0f, 1f)
            val label = when (recap.period) {
                RecapPeriod.Week -> Instant.ofEpochMilli(start).atZone(zone).dayOfWeek
                    .getDisplayName(TextStyle.NARROW, Locale.getDefault())
                RecapPeriod.Day -> if (i % 6 == 0) i.toString() else null
                RecapPeriod.Month -> {
                    val d = Instant.ofEpochMilli(start).atZone(zone).dayOfMonth
                    if (i % 7 == 0 || i == bars.lastIndex) d.toString() else null
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .fillMaxHeight((time.toFloat() / max * t).coerceAtLeast(0.04f))
                            .clip(RoundedCornerShape(if (recap.period == RecapPeriod.Week) 6.dp else 3.dp))
                            .background(if (isCurrent) colors.primary else colors.primaryContainer)
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    label ?: "",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isCurrent) colors.onSurface else colors.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun TopAppRow(packageName: String, time: Long, fraction: Float) {
    val context = LocalContext.current
    val app by produceState<Pair<String, ImageBitmap?>>(packageName to null, packageName) {
        value = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            try {
                val info = pm.getApplicationInfo(packageName, 0)
                pm.getApplicationLabel(info).toString() to
                        pm.getApplicationIcon(info).toBitmap(96, 96).asImageBitmap()
            } catch (e: Exception) {
                packageName to null
            }
        }
    }
    val colors = MaterialTheme.colorScheme
    val grow = remember { Animatable(0f) }
    LaunchedEffect(fraction) { grow.animateTo(fraction, tween(700, easing = FastOutSlowInEasing)) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        val icon = app.second
        if (icon != null) {
            Image(icon, contentDescription = null, modifier = Modifier.size(28.dp))
        } else {
            Box(
                Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(colors.surfaceContainerHighest)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row {
                Text(
                    app.first,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    MindfulText.duration(time),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(4.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(colors.surfaceContainerHighest)
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(grow.value.coerceIn(0.02f, 1f))
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(colors.secondary)
                )
            }
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, detail: String?, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier
            .clip(CardShape)
            .background(colors.surfaceContainerHigh)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        Spacer(Modifier.height(2.dp))
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (detail != null) {
            Text(
                detail,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
