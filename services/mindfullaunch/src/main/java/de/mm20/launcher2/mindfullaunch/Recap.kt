package de.mm20.launcher2.mindfullaunch

enum class RecapPeriod(val days: Int) {
    /** Today so far, compared to yesterday */
    Day(1),
    /** Last 7 days (today included), compared to the 7 before */
    Week(7),
    /** Last 30 days, compared to the 30 before */
    Month(30),
}

/**
 * Screen time and pause screen numbers for a [period] compared to the one before. Times in millis.
 *
 * @param bars start of each slot and its screen time, oldest first: hours for [RecapPeriod.Day],
 * days otherwise
 * @param topApps most used apps, package name to time
 * @param opens / skips how often the pause screen led to opening the app / to not opening it
 */
data class Recap(
    val period: RecapPeriod,
    val bars: List<Pair<Long, Long>>,
    val total: Long,
    val previousTotal: Long,
    val watchedTotal: Long,
    val previousWatchedTotal: Long,
    val topApps: List<Pair<String, Long>>,
    val opens: Int,
    val skips: Int,
    val previousSkips: Int,
    /** Times the phone was unlocked */
    val unlocks: Int = 0,
    val previousUnlocks: Int = 0,
)
