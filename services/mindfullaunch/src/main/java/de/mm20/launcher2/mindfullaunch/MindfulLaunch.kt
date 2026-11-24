package de.mm20.launcher2.mindfullaunch

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import android.provider.Settings
import androidx.core.content.getSystemService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.UUID

/**
 * Adds friction to attention-trap apps: watched apps show a short pause before they open,
 * so opening them is a decision rather than a reflex. Nothing is blocked.
 */
class MindfulLaunch internal constructor(
    private val context: Context,
    private val store: MindfulLaunchStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * Kept hot so launch interception can be decided synchronously.
     */
    val data: StateFlow<MindfulLaunchData?> = store.data
        .stateIn(scope, SharingStarted.Eagerly, null)

    /**
     * When each watched app was last opened through the pause screen (this process only; usage
     * stats cover the rest).
     */
    private val lastOpened = mutableMapOf<String, Long>()

    /**
     * Re-evaluated every 15 s so schedules and timed sessions start and end on their own.
     */
    private val ticker = flow {
        while (true) {
            emit(Unit)
            delay(15_000)
        }
    }

    /**
     * The focus mode that is on right now, if any.
     */
    val activeFocus: StateFlow<ActiveFocus?> = combine(store.data, ticker) { data, _ ->
        data.activeFocusAt(System.currentTimeMillis())
    }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, null)

    /**
     * Up to date even between ticks.
     */
    fun currentFocus(): ActiveFocus? = data.value?.activeFocusAt(System.currentTimeMillis())

    /**
     * The focus mode that keeps [packageName] out of reach right now, if any.
     */
    fun focusBlocking(packageName: String): ActiveFocus? {
        if (packageName == context.packageName) return null
        return currentFocus()?.takeIf { !it.allows(packageName) }
    }

    fun shouldPause(packageName: String): Boolean {
        val data = data.value ?: return false
        // Outside the active focus mode: always pause, no grace period
        if (focusBlocking(packageName) != null) return true
        if (!data.enabled || packageName !in data.watchedPackages) return false
        return !wasUsedWithin(packageName, data.graceSeconds)
    }

    fun addFocusMode(name: String): String {
        val id = UUID.randomUUID().toString()
        scope.launch {
            store.update { it.copy(focusModes = it.focusModes + FocusMode(id, name.trim())) }
        }
        return id
    }

    fun updateFocusMode(id: String, block: (FocusMode) -> FocusMode) {
        scope.launch {
            store.update { data ->
                data.copy(focusModes = data.focusModes.map { if (it.id == id) block(it) else it })
            }
        }
    }

    fun removeFocusMode(id: String) {
        scope.launch {
            store.update { data ->
                data.copy(
                    focusModes = data.focusModes.filterNot { it.id == id },
                    focusManual = data.focusManual?.takeIf { it.modeId != id },
                )
            }
        }
    }

    /**
     * @param minutes how long, or null to run until ended
     */
    fun startFocus(id: String, minutes: Int?) {
        val now = System.currentTimeMillis()
        val until = minutes?.let { now + it * 60_000L } ?: 0L
        scope.launch { store.update { it.copy(focusManual = ManualFocus(id, until, since = now)) } }
    }

    /**
     * Ends whatever focus mode is on. A scheduled one stays off until its window is over.
     */
    fun endFocus() {
        scope.launch {
            store.update { data ->
                // Ending a manual session during a scheduled window shouldn't
                // immediately start the scheduled one either
                val cleared = data.copy(focusManual = null)
                val scheduled = cleared.activeFocusAt(System.currentTimeMillis())
                cleared.copy(
                    focusSkipUntil = scheduled?.endsAt ?: data.focusSkipUntil,
                )
            }
        }
    }

    /**
     * Whether the app was opened or in the foreground within the last [seconds].
     */
    private fun wasUsedWithin(packageName: String, seconds: Int): Boolean {
        if (seconds <= 0) return false
        val now = System.currentTimeMillis()
        val since = now - seconds * 1000L
        if ((lastOpened[packageName] ?: 0L) >= since) return true
        if (!hasUsageAccess()) return false
        val usm = context.getSystemService<UsageStatsManager>() ?: return false
        val lastUsed = try {
            usm.queryAndAggregateUsageStats(since - 60_000L, now)[packageName]?.lastTimeUsed ?: 0L
        } catch (e: Exception) {
            0L
        }
        return lastUsed >= since
    }

    fun setGraceSeconds(seconds: Int) {
        scope.launch { store.update { it.copy(graceSeconds = seconds.coerceIn(0, 3600)) } }
    }

    fun opensToday(packageName: String): Int {
        val data = data.value ?: return 0
        if (data.day != today()) return 0
        return data.opensToday[packageName] ?: 0
    }

    fun setWatched(packageName: String, watched: Boolean) {
        scope.launch {
            store.update {
                it.copy(
                    watchedPackages = if (watched) it.watchedPackages + packageName
                    else it.watchedPackages - packageName
                )
            }
        }
    }

    fun setEnabled(enabled: Boolean) {
        scope.launch { store.update { it.copy(enabled = enabled) } }
    }

    fun setDelay(seconds: Int) {
        scope.launch { store.update { it.copy(delaySeconds = seconds.coerceIn(1, 60)) } }
    }

    /**
     * The user went through with opening the app.
     */
    fun recordOpen(packageName: String) {
        lastOpened[packageName] = System.currentTimeMillis()
        count(packageName, skipped = false)
    }

    /**
     * The user decided not to open the app.
     */
    fun recordSkip(packageName: String) = count(packageName, skipped = true)

    private fun count(packageName: String, skipped: Boolean) {
        scope.launch {
            store.update {
                val today = today()
                val base = if (it.day == today) it
                else it.copy(day = today, opensToday = emptyMap(), skipsToday = emptyMap())
                // Seed from today's counters, which existed before the per day history did
                val day = base.history[today] ?: base.todayFromCounters(today)
                val history = (base.history + (today to if (skipped) day.copy(skips = day.skips + 1)
                else day.copy(opens = day.opens + 1)))
                    // keep two months, enough to compare one month with the one before
                    .filterKeys { it in recentDays(62) }
                if (skipped) {
                    base.copy(skipsToday = base.skipsToday.increment(packageName), history = history)
                } else {
                    base.copy(opensToday = base.opensToday.increment(packageName), history = history)
                }
            }
        }
    }

    fun setInterruptions(enabled: Boolean? = null, minutes: Int? = null) {
        scope.launch {
            store.update {
                it.copy(
                    interruptionsEnabled = enabled ?: it.interruptionsEnabled,
                    interruptionMinutes = (minutes ?: it.interruptionMinutes).coerceIn(1, 120),
                )
            }
        }
    }

    fun setSpicy(spicy: Boolean) {
        scope.launch { store.update { it.copy(spicy = spicy) } }
    }

    fun setNfcUnlock(enabled: Boolean) {
        scope.launch { store.update { it.copy(nfcUnlock = enabled) } }
    }

    fun setInsteadEnabled(enabled: Boolean) {
        scope.launch { store.update { it.copy(insteadEnabled = enabled) } }
    }

    fun addInsteadTask(task: String) {
        val t = task.trim()
        if (t.isEmpty()) return
        scope.launch { store.update { it.copy(insteadTasks = (it.insteadTasks + t).distinct()) } }
    }

    fun removeInsteadTask(task: String) {
        scope.launch { store.update { it.copy(insteadTasks = it.insteadTasks - task) } }
    }

    fun setInsteadApp(packageName: String, added: Boolean) {
        scope.launch {
            store.update {
                it.copy(
                    insteadApps = if (added) (it.insteadApps + packageName).distinct()
                    else it.insteadApps - packageName
                )
            }
        }
    }

    fun setUnlockMath(enabled: Boolean) {
        scope.launch { store.update { it.copy(unlockMath = enabled) } }
    }

    fun setUnlockTyping(enabled: Boolean) {
        scope.launch { store.update { it.copy(unlockTyping = enabled) } }
    }

    fun addNfcTag(id: ByteArray) {
        val hex = id.toHex()
        scope.launch { store.update { it.copy(nfcTagIds = it.nfcTagIds + hex) } }
    }

    fun clearNfcTags() {
        scope.launch { store.update { it.copy(nfcTagIds = emptySet(), nfcUnlock = false) } }
    }

    /**
     * Whether opening watched apps currently needs an NFC tag scan.
     */
    fun requiresNfc(): Boolean {
        val data = data.value ?: return false
        return data.nfcUnlock && data.nfcTagIds.isNotEmpty()
    }

    fun isKnownTag(id: ByteArray): Boolean = data.value?.nfcTagIds?.contains(id.toHex()) == true

    fun hasUsageAccess(): Boolean {
        val appOps = context.getSystemService<AppOpsManager>() ?: return false
        return appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName
        ) == AppOpsManager.MODE_ALLOWED
    }

    fun canDrawOverlays(): Boolean = Settings.canDrawOverlays(context)

    /**
     * Foreground time of [packageName] since midnight, or null without usage access.
     */
    fun foregroundTimeToday(packageName: String): Long? {
        if (!hasUsageAccess()) return null
        val usm = context.getSystemService<UsageStatsManager>() ?: return null
        val start = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val stats = usm.queryAndAggregateUsageStats(start, System.currentTimeMillis())
        return stats[packageName]?.totalTimeInForeground ?: 0L
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }

    private fun Map<String, Int>.increment(key: String) = this + (key to ((this[key] ?: 0) + 1))

    /**
     * Screen time and pause screen numbers for the current [period] compared to the one before.
     * Blocking, call off the main thread. Null without usage access.
     */
    fun recap(period: RecapPeriod): Recap? {
        if (!hasUsageAccess()) return null
        val usm = context.getSystemService<UsageStatsManager>() ?: return null
        val ignored = setOf(context.packageName, "android", "com.android.systemui")
        val now = System.currentTimeMillis()
        val midnight = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val n = period.days
        // oldest first; the last n days are the current period, the n before the previous one
        val perDay = (2 * n - 1 downTo 0).map { daysAgo ->
            val start = (midnight.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -daysAgo) }
            val end = (start.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
            val stats = try {
                usm.queryAndAggregateUsageStats(start.timeInMillis, minOf(end.timeInMillis, now))
            } catch (e: Exception) {
                emptyMap()
            }
            RecapDay(
                start = start.timeInMillis,
                perApp = stats.filterKeys { it !in ignored }
                    .mapValues { it.value.totalTimeInForeground }
                    .filterValues { it > 0 },
            )
        }
        val previous = perDay.take(n)
        var current = perDay.drop(n)

        // Today is better counted from events: daily buckets lag behind and can't do hours
        val hours = hourlyToday(usm, midnight.timeInMillis, now, ignored)
        if (hours != null) {
            current = current.dropLast(1) + RecapDay(midnight.timeInMillis, hours.second)
        }

        val data = data.value
        val watched = data?.watchedPackages ?: emptySet()
        val days = recentDays(2 * n)
        val history = (data?.history ?: emptyMap()).let { h ->
            val today = today()
            if (data != null && today !in h) h + (today to data.todayFromCounters(today)) else h
        }
        val currentDays = days.takeLast(n)
        val previousDays = days.take(n)

        val top = current.flatMap { it.perApp.entries }
            .groupBy({ it.key }, { it.value })
            .mapValues { it.value.sum() }
            .entries.sortedByDescending { it.value }
            .take(3)
            .map { it.key to it.value }

        val currentStart = (midnight.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -(n - 1)) }.timeInMillis
        val previousStart = (midnight.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -(2 * n - 1)) }.timeInMillis
        val (unlocks, previousUnlocks) = countUnlocks(usm, previousStart, currentStart, now)

        val bars = if (period == RecapPeriod.Day && hours != null) {
            hours.first.mapIndexed { h, ms -> (midnight.timeInMillis + h * 3_600_000L) to ms }
        } else {
            current.map { it.start to it.perApp.values.sum() }
        }

        return Recap(
            period = period,
            bars = bars,
            total = current.sumOf { it.perApp.values.sum() },
            previousTotal = previous.sumOf { it.perApp.values.sum() },
            watchedTotal = current.sumOf { d -> d.perApp.filterKeys { it in watched }.values.sum() },
            previousWatchedTotal = previous.sumOf { d -> d.perApp.filterKeys { it in watched }.values.sum() },
            topApps = top,
            opens = currentDays.sumOf { history[it]?.opens ?: 0 },
            skips = currentDays.sumOf { history[it]?.skips ?: 0 },
            previousSkips = previousDays.sumOf { history[it]?.skips ?: 0 },
            unlocks = unlocks,
            previousUnlocks = previousUnlocks,
        )
    }

    /**
     * Unlocks (keyguard dismissed) in [split, now) and [from, split). Android keeps usage events
     * for a limited time only, so long ranges may come up short.
     */
    private fun countUnlocks(usm: UsageStatsManager, from: Long, split: Long, now: Long): Pair<Int, Int> {
        val events = try {
            usm.queryEvents(from, now)
        } catch (e: Exception) {
            return 0 to 0
        }
        var current = 0
        var previous = 0
        val event = android.app.usage.UsageEvents.Event()
        while (events.getNextEvent(event)) {
            if (event.eventType != android.app.usage.UsageEvents.Event.KEYGUARD_HIDDEN) continue
            if (event.timeStamp >= split) current++ else previous++
        }
        return current to previous
    }

    private val _usageFade = kotlinx.coroutines.flow.MutableStateFlow<Map<String, Float>>(emptyMap())

    /**
     * How faded the icon of each watched app should be, 0..1, by how much it was used today
     * (full after [FadeFullMinutes]). Updated by [refreshUsageFade].
     */
    val usageFade: StateFlow<Map<String, Float>> = _usageFade
    private var lastFadeRefresh = 0L

    /**
     * Recomputes [usageFade], at most every 30 s.
     */
    fun refreshUsageFade() {
        val now = System.currentTimeMillis()
        if (now - lastFadeRefresh < 30_000) return
        lastFadeRefresh = now
        scope.launch {
            val watched = data.value?.watchedPackages ?: emptySet()
            if (watched.isEmpty() || !hasUsageAccess()) {
                _usageFade.value = emptyMap()
                return@launch
            }
            val usm = context.getSystemService<UsageStatsManager>() ?: return@launch
            val midnight = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val stats = try {
                usm.queryAndAggregateUsageStats(midnight, now)
            } catch (e: Exception) {
                return@launch
            }
            _usageFade.value = watched.associateWith { pkg ->
                val minutes = (stats[pkg]?.totalTimeInForeground ?: 0L) / 60_000f
                (minutes / FadeFullMinutes).coerceIn(0f, 1f)
            }.filterValues { it > 0f }
        }
    }

    /**
     * Foreground time since [from], per hour of the day (24 slots) and per app, from usage events.
     */
    private fun hourlyToday(
        usm: UsageStatsManager,
        from: Long,
        now: Long,
        ignored: Set<String>,
    ): Pair<LongArray, Map<String, Long>>? {
        val events = try {
            usm.queryEvents(from, now)
        } catch (e: Exception) {
            return null
        }
        val hours = LongArray(24)
        val perApp = mutableMapOf<String, Long>()
        var openPkg: String? = null
        var openSince = 0L

        fun close(at: Long) {
            val pkg = openPkg ?: return
            openPkg = null
            if (pkg in ignored || at <= openSince) return
            perApp[pkg] = (perApp[pkg] ?: 0L) + (at - openSince)
            var t = openSince
            while (t < at) {
                val hour = ((t - from) / 3_600_000L).toInt().coerceIn(0, 23)
                val hourEnd = from + (hour + 1) * 3_600_000L
                val until = minOf(at, hourEnd)
                hours[hour] += until - t
                t = until
            }
        }

        val event = android.app.usage.UsageEvents.Event()
        while (events.getNextEvent(event)) {
            when (event.eventType) {
                android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED -> {
                    if (openPkg != event.packageName) {
                        close(event.timeStamp)
                        openPkg = event.packageName
                        openSince = event.timeStamp
                    }
                }

                android.app.usage.UsageEvents.Event.ACTIVITY_PAUSED,
                android.app.usage.UsageEvents.Event.SCREEN_NON_INTERACTIVE -> {
                    if (event.eventType == android.app.usage.UsageEvents.Event.SCREEN_NON_INTERACTIVE ||
                        event.packageName == openPkg
                    ) close(event.timeStamp)
                }
            }
        }
        // Still open right now (only if the screen is on, which it is when this is shown)
        close(now)
        return hours to perApp
    }

    private class RecapDay(val start: Long, val perApp: Map<String, Long>)

    private fun MindfulLaunchData.todayFromCounters(today: Int): PauseDay {
        if (day != today) return PauseDay()
        return PauseDay(opens = opensToday.values.sum(), skips = skipsToday.values.sum())
    }

    companion object {
        const val FadeFullMinutes = 90f

        fun today(): Int {
            val cal = Calendar.getInstance()
            return cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR)
        }

        /**
         * Keys of the last [count] days in the format of [today], oldest first.
         */
        fun recentDays(count: Int): List<Int> {
            return (count - 1 downTo 0).map { daysAgo ->
                val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -daysAgo) }
                cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR)
            }
        }
    }
}
