package de.mm20.launcher2.ui.settings.mindfullaunch

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.mindfullaunch.FocusMode
import de.mm20.launcher2.mindfullaunch.FocusSchedule
import de.mm20.launcher2.mindfullaunch.MindfulLaunch
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.common.SearchablePicker
import de.mm20.launcher2.ui.component.DismissableBottomSheet
import de.mm20.launcher2.ui.component.ShapedLauncherIcon
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.component.preferences.SwitchPreference
import de.mm20.launcher2.ui.component.preferences.TextPreference
import de.mm20.launcher2.ui.ktx.toPixels
import de.mm20.launcher2.ui.locals.LocalBackStack
import de.mm20.launcher2.ui.mindfullaunch.MindfulLaunchGate
import kotlinx.serialization.Serializable
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Calendar
import java.util.Locale

@Serializable
data class FocusModeSettingsRoute(val id: String) : NavKey

class FocusModeSettingsScreenVM : ViewModel(), KoinComponent {
    private val mindfulLaunch: MindfulLaunch by inject()

    val data = mindfulLaunch.data
    val activeFocus = mindfulLaunch.activeFocus

    fun update(id: String, block: (FocusMode) -> FocusMode) = mindfulLaunch.updateFocusMode(id, block)
    fun remove(id: String) = mindfulLaunch.removeFocusMode(id)
    fun start(id: String, minutes: Int?) = mindfulLaunch.startFocus(id, minutes)
    fun end() = mindfulLaunch.endFocus()
}

@Composable
fun FocusModeSettingsScreen(id: String) {
    val viewModel: FocusModeSettingsScreenVM = viewModel()
    val appsVM: MindfulLaunchSettingsScreenVM = viewModel()
    val data by viewModel.data.collectAsStateWithLifecycle()
    val active by viewModel.activeFocus.collectAsStateWithLifecycle()
    val backStack = LocalBackStack.current
    val context = LocalContext.current

    var showPicker by rememberSaveable { mutableStateOf(false) }
    var showStart by rememberSaveable { mutableStateOf(false) }
    var showDelete by rememberSaveable { mutableStateOf(false) }
    var editTime by rememberSaveable { mutableStateOf<Boolean?>(null) } // true = start, false = end

    val mode = data?.focusModes?.find { it.id == id }

    PreferenceScreen(title = mode?.name ?: stringResource(R.string.focus_modes)) {
        if (mode == null) return@PreferenceScreen
        val isActive = active?.mode?.id == id
        item {
            PreferenceCategory {
                if (isActive) {
                    Preference(
                        title = stringResource(R.string.focus_status_on),
                        summary = active?.let { focusEndSummary(context, it.endsAt) },
                        icon = R.drawable.do_not_disturb_on_24px,
                        onClick = { MindfulLaunchGate.changeFocus(context) { viewModel.end() } },
                        controls = {
                            TextButton(onClick = { MindfulLaunchGate.changeFocus(context) { viewModel.end() } }) {
                                Text(stringResource(R.string.focus_end))
                            }
                        },
                    )
                } else {
                    Preference(
                        title = stringResource(R.string.focus_start),
                        summary = stringResource(R.string.focus_start_summary),
                        icon = R.drawable.play_arrow_24px,
                        onClick = { showStart = true },
                    )
                }
                TextPreference(
                    title = stringResource(R.string.focus_name),
                    value = mode.name,
                    onValueChanged = { name ->
                        if (name.isNotBlank()) viewModel.update(id) { it.copy(name = name.trim()) }
                    },
                )
            }
        }
        item {
            PreferenceCategory(stringResource(R.string.focus_allowed_apps)) {
                Preference(
                    title = { Text(stringResource(R.string.focus_allowed_apps_hint)) },
                    enabled = false,
                )
                for (pkg in mode.allowedPackages.sorted()) {
                    FocusAppPreference(appsVM, pkg, removable = !isActive) {
                        viewModel.update(id) { it.copy(allowedPackages = it.allowedPackages - pkg) }
                    }
                }
                Preference(
                    title = stringResource(R.string.focus_choose_apps),
                    summary = if (isActive) stringResource(R.string.focus_locked_while_on) else null,
                    icon = R.drawable.add_24px,
                    enabled = !isActive,
                    onClick = { showPicker = true },
                )
            }
        }
        item {
            val schedule = mode.schedule ?: FocusSchedule(enabled = false)
            PreferenceCategory(stringResource(R.string.focus_schedule)) {
                SwitchPreference(
                    title = stringResource(R.string.focus_schedule_enabled),
                    summary = if (schedule.enabled) scheduleSummary(context, schedule) else null,
                    icon = R.drawable.schedule_24px,
                    value = schedule.enabled,
                    enabled = !isActive,
                    onValueChanged = { on ->
                        viewModel.update(id) { it.copy(schedule = schedule.copy(enabled = on)) }
                    },
                )
                if (schedule.enabled) {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (day in 1..7) {
                            val selected = day in schedule.days
                            FilterChip(
                                selected = selected,
                                enabled = !isActive,
                                onClick = {
                                    val days = if (selected) schedule.days - day else schedule.days + day
                                    viewModel.update(id) { it.copy(schedule = schedule.copy(days = days)) }
                                },
                                label = {
                                    Text(DayOfWeek.of(day).getDisplayName(TextStyle.SHORT, Locale.getDefault()))
                                },
                            )
                        }
                    }
                    Preference(
                        title = stringResource(R.string.focus_schedule_from),
                        summary = formatMinute(context, schedule.startMinute),
                        enabled = !isActive,
                        onClick = { editTime = true },
                    )
                    Preference(
                        title = stringResource(R.string.focus_schedule_to),
                        summary = formatMinute(context, schedule.endMinute),
                        enabled = !isActive,
                        onClick = { editTime = false },
                    )
                }
            }
        }
        item {
            PreferenceCategory {
                Preference(
                    title = {
                        Text(
                            stringResource(R.string.focus_delete),
                            color = MaterialTheme.colorScheme.error,
                        )
                    },
                    icon = {
                        Icon(
                            painterResource(R.drawable.delete_24px),
                            null,
                            tint = MaterialTheme.colorScheme.error,
                        )
                    },
                    enabled = !isActive,
                    onClick = { showDelete = true },
                )
            }
        }
    }

    if (mode == null) return

    DismissableBottomSheet(
        expanded = showPicker,
        onDismissRequest = { showPicker = false },
    ) {
        AppChecklist(
            viewModel = appsVM,
            selected = mode.allowedPackages,
            onToggle = { pkg, checked ->
                viewModel.update(id) {
                    it.copy(
                        allowedPackages = if (checked) it.allowedPackages + pkg
                        else it.allowedPackages - pkg
                    )
                }
            },
        )
    }

    if (showStart) {
        FocusStartDialog(
            name = mode.name,
            onDismiss = { showStart = false },
            onStart = { minutes ->
                showStart = false
                MindfulLaunchGate.changeFocus(context) { viewModel.start(id, minutes) }
            },
        )
    }

    editTime?.let { isStart ->
        val schedule = mode.schedule ?: FocusSchedule()
        val minute = if (isStart) schedule.startMinute else schedule.endMinute
        val state = rememberTimePickerState(
            initialHour = minute / 60,
            initialMinute = minute % 60,
            is24Hour = DateFormat.is24HourFormat(context),
        )
        AlertDialog(
            onDismissRequest = { editTime = null },
            confirmButton = {
                TextButton(onClick = {
                    val m = state.hour * 60 + state.minute
                    viewModel.update(id) {
                        it.copy(
                            schedule = if (isStart) schedule.copy(startMinute = m)
                            else schedule.copy(endMinute = m)
                        )
                    }
                    editTime = null
                }) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = {
                TextButton(onClick = { editTime = null }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
            text = { TimePicker(state = state) },
        )
    }

    if (showDelete) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text(stringResource(R.string.focus_delete_confirm, mode.name)) },
            confirmButton = {
                TextButton(onClick = {
                    showDelete = false
                    viewModel.remove(id)
                    backStack.removeLastOrNull()
                }) { Text(stringResource(R.string.focus_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { showDelete = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
}

/**
 * How long to run a focus mode that's started by hand.
 */
@Composable
internal fun FocusStartDialog(
    name: String,
    onDismiss: () -> Unit,
    onStart: (minutes: Int?) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.focus_start_title, name)) },
        text = {
            Column {
                for (minutes in listOf(30, 60, 120, 240)) {
                    TextButton(onClick = { onStart(minutes) }, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            if (minutes < 60) pluralStringResource(R.plurals.focus_duration_minutes, minutes, minutes)
                            else pluralStringResource(R.plurals.focus_duration_hours, minutes / 60, minutes / 60)
                        )
                    }
                }
                TextButton(onClick = { onStart(null) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.focus_until_ended))
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}

@Composable
private fun FocusAppPreference(
    viewModel: MindfulLaunchSettingsScreenVM,
    packageName: String,
    removable: Boolean = true,
    onRemove: () -> Unit,
) {
    val app by remember(packageName) { viewModel.getApp(packageName) }
        .collectAsStateWithLifecycle(null)
    val iconSize = 32.dp
    val iconPx = iconSize.toPixels().toInt()
    val icon by remember(app) { viewModel.getIcon(app, iconPx) }
        .collectAsStateWithLifecycle(null)
    Preference(
        title = { Text(app?.let { it.labelOverride ?: it.label } ?: packageName) },
        icon = { ShapedLauncherIcon(size = iconSize, icon = { icon }) },
        controls = if (removable) {
            {
                IconButton(onClick = onRemove) {
                    Icon(painterResource(R.drawable.close_24px), null)
                }
            }
        } else null,
    )
}

internal fun formatMinute(context: Context, minuteOfDay: Int): String {
    val cal = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, minuteOfDay / 60)
        set(Calendar.MINUTE, minuteOfDay % 60)
    }
    return DateFormat.getTimeFormat(context).format(cal.time)
}

internal fun focusEndSummary(context: Context, endsAt: Long?): String {
    if (endsAt == null) return context.getString(R.string.focus_until_ended)
    return context.getString(R.string.focus_until, DateFormat.getTimeFormat(context).format(java.util.Date(endsAt)))
}

internal fun scheduleSummary(context: Context, schedule: FocusSchedule): String {
    val days = schedule.days.sorted().joinToString(", ") {
        DayOfWeek.of(it).getDisplayName(TextStyle.SHORT, Locale.getDefault())
    }
    return "$days · ${formatMinute(context, schedule.startMinute)}–${formatMinute(context, schedule.endMinute)}"
}

/**
 * One line about a focus mode for the list: on/off, apps, schedule.
 */
internal fun focusModeSummary(context: Context, mode: FocusMode, activeEndsAt: Long?, isActive: Boolean): String {
    val parts = mutableListOf<String>()
    if (isActive) parts += context.getString(R.string.focus_status_on) + " · " + focusEndSummary(context, activeEndsAt)
    parts += context.resources.getQuantityString(
        R.plurals.focus_allowed_count, mode.allowedPackages.size, mode.allowedPackages.size
    )
    val schedule = mode.schedule
    if (schedule != null && schedule.enabled) parts += scheduleSummary(context, schedule)
    return parts.joinToString(" · ")
}

/**
 * All apps with a checkbox each: tap to toggle, the sheet stays open. Allowed apps come first.
 */
@Composable
private fun AppChecklist(
    viewModel: MindfulLaunchSettingsScreenVM,
    selected: Set<String>,
    onToggle: (String, Boolean) -> Unit,
) {
    val apps by viewModel.allApps.collectAsStateWithLifecycle(emptyList())
    var filter by rememberSaveable { mutableStateOf("") }
    // Order is fixed when the sheet opens, so rows don't jump around while ticking them
    val initiallySelected = remember { selected }
    val shown = remember(apps, filter) {
        val q = filter.trim().lowercase()
        apps.filter { q.isEmpty() || (it.labelOverride ?: it.label).lowercase().contains(q) }
            .sortedByDescending { it.componentName.packageName in initiallySelected }
    }
    Column(Modifier.fillMaxSize()) {
        androidx.compose.material3.OutlinedTextField(
            value = filter,
            onValueChange = { filter = it },
            singleLine = true,
            placeholder = { Text(stringResource(R.string.focus_filter_apps)) },
            leadingIcon = { Icon(painterResource(R.drawable.search_24px), null) },
            shape = androidx.compose.foundation.shape.CircleShape,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        )
        Text(
            pluralStringResource(R.plurals.focus_allowed_count, selected.size, selected.size),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
        )
        androidx.compose.foundation.lazy.LazyColumn(
            contentPadding = PaddingValues(
                bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp
            ),
        ) {
            items(shown.size, key = { shown[it].componentName.packageName }) { i ->
                val app = shown[i]
                val pkg = app.componentName.packageName
                val checked = pkg in selected
                val iconSize = 36.dp
                val iconPx = iconSize.toPixels().toInt()
                val icon by remember(app) { viewModel.getIcon(app, iconPx) }
                    .collectAsStateWithLifecycle(null)
                androidx.compose.foundation.layout.Row(
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(value = checked, onValueChange = { onToggle(pkg, it) })
                        .padding(horizontal = 24.dp, vertical = 8.dp),
                ) {
                    ShapedLauncherIcon(size = iconSize, icon = { icon })
                    androidx.compose.foundation.layout.Spacer(Modifier.padding(start = 16.dp))
                    Text(
                        app.labelOverride ?: app.label,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    androidx.compose.material3.Checkbox(checked = checked, onCheckedChange = null)
                }
            }
        }
    }
}
