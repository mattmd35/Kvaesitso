package de.mm20.launcher2.mindfullaunch

/**
 * The last 7 days (rolling, today included) compared to the 7 days before. Times in millis.
 *
 * @param days start of each day and its screen time, oldest first
 * @param topApps most used apps this week, package name to time
 * @param opens / skips how often the pause screen led to opening the app / to not opening it
 */
data class WeeklyRecap(
    val days: List<Pair<Long, Long>>,
    val total: Long,
    val previousTotal: Long,
    val watchedTotal: Long,
    val previousWatchedTotal: Long,
    val topApps: List<Pair<String, Long>>,
    val opens: Int,
    val skips: Int,
    val previousSkips: Int,
)
