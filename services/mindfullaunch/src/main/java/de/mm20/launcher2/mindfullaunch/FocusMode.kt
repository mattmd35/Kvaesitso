package de.mm20.launcher2.mindfullaunch

import kotlinx.serialization.Serializable
import java.util.Calendar

/**
 * While a focus mode is active, only [allowedPackages] show up in the app drawer and in search.
 * Other apps can still be opened from elsewhere (favorites, dock), but always go through the pause
 * screen, without the grace period.
 */
@Serializable
data class FocusMode(
    val id: String,
    val name: String,
    val allowedPackages: Set<String> = emptySet(),
    val schedule: FocusSchedule? = null,
)

/**
 * @param days ISO days of week, 1 = Monday … 7 = Sunday
 * @param startMinute minutes since midnight
 * @param endMinute minutes since midnight; if it's not after [startMinute], the window runs past
 * midnight and ends the next day.
 */
@Serializable
data class FocusSchedule(
    val enabled: Boolean = true,
    val days: Set<Int> = setOf(1, 2, 3, 4, 5),
    val startMinute: Int = 9 * 60,
    val endMinute: Int = 17 * 60,
) {
    /**
     * When the window that contains [now] ends, or null if [now] is outside of the schedule.
     */
    fun endOfWindowContaining(now: Long): Long? {
        if (!enabled || days.isEmpty()) return null
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val minute = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val today = cal.isoDay()
        val yesterday = if (today == 1) 7 else today - 1
        val overnight = endMinute <= startMinute

        val startedToday = today in days && minute >= startMinute &&
                (overnight || minute < endMinute)
        val startedYesterday = overnight && yesterday in days && minute < endMinute

        return when {
            startedToday -> cal.atMinute(endMinute, addDays = if (overnight) 1 else 0)
            startedYesterday -> cal.atMinute(endMinute, addDays = 0)
            else -> null
        }
    }

    private fun Calendar.isoDay(): Int {
        // Calendar: SUNDAY = 1 … SATURDAY = 7
        val d = get(Calendar.DAY_OF_WEEK)
        return if (d == Calendar.SUNDAY) 7 else d - 1
    }

    private fun Calendar.atMinute(minuteOfDay: Int, addDays: Int): Long {
        val c = clone() as Calendar
        c.add(Calendar.DAY_OF_YEAR, addDays)
        c.set(Calendar.HOUR_OF_DAY, minuteOfDay / 60)
        c.set(Calendar.MINUTE, minuteOfDay % 60)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }
}

/**
 * A focus mode that was started by hand.
 * @param until end time in millis, or 0 to run until it is ended
 */
@Serializable
data class ManualFocus(
    val modeId: String,
    val until: Long = 0L,
    /** When it was started, 0 if unknown */
    val since: Long = 0L,
)

/**
 * The focus mode that is on right now.
 * @param endsAt when it ends on its own, or null if it runs until ended
 */
data class ActiveFocus(
    val mode: FocusMode,
    val endsAt: Long?,
    val scheduled: Boolean,
    /** When it started, if known; together with [endsAt] gives the progress */
    val startedAt: Long? = null,
) {
    fun allows(packageName: String) = packageName in mode.allowedPackages
}

internal fun MindfulLaunchData.activeFocusAt(now: Long): ActiveFocus? {
    val manual = focusManual
    if (manual != null && (manual.until == 0L || now < manual.until)) {
        val mode = focusModes.find { it.id == manual.modeId }
        if (mode != null) return ActiveFocus(
            mode,
            manual.until.takeIf { it > 0 },
            scheduled = false,
            startedAt = manual.since.takeIf { it > 0 },
        )
    }
    if (now < focusSkipUntil) return null
    for (mode in focusModes) {
        val schedule = mode.schedule ?: continue
        val end = schedule.endOfWindowContaining(now) ?: continue
        val length = ((schedule.endMinute - schedule.startMinute + 1440) % 1440).let { if (it == 0) 1440 else it }
        return ActiveFocus(mode, end, scheduled = true, startedAt = end - length * 60_000L)
    }
    return null
}
