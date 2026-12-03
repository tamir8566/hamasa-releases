package com.tamir.hamasa.domain.game

import com.tamir.hamasa.domain.Days

/**
 * Streak rule (owner, 2026-12-03):
 * - Friday and Saturday are rest days: a missed Friday or Saturday never costs anything.
 * - Every missed day from Sunday to Thursday burns one shield, and the streak goes on.
 * - A missed Sunday..Thursday with no shield left resets the streak to 0 (the shields that covered the days
 *   before it are burned: they protected the streak while it lasted).
 * - A day a shield covered counts in the streak (Tamir); a free Friday/Saturday does not add to it.
 * - The day of a workout adds 1 (a streak at 0 starts again at 1).
 * Missed days are settled once a day when the app opens (GameRepository.settleStreak), so the shield burns
 * the morning after the missed day; a workout settles whatever is still open first.
 * Pure logic, no IO.
 */
object StreakRules {
    data class Outcome(
        val streak: Int,
        /** Shields burned for the missed days. */
        val shieldsUsed: Int,
        /** True when a missed day found no shield and the streak went back to 0. */
        val broken: Boolean
    )

    /** Longest gap we walk day by day; anything longer breaks the streak (it holds far more weekdays than shields). */
    private const val MAX_GAP_DAYS = 60L

    /** Friday and Saturday: rest days that never cost a shield. */
    fun isFreeDay(day: Long): Boolean = Days.isWeekend(day)

    /**
     * Settles the missed days [from] .. [untilExclusive] - 1 (none of them had a workout).
     * A streak at 0 has nothing to protect: nothing changes and no shield burns.
     */
    fun cover(from: Long, untilExclusive: Long, streak: Int, shields: Int): Outcome {
        if (streak <= 0 || from >= untilExclusive) return Outcome(maxOf(streak, 0), 0, false)
        if (untilExclusive - from > MAX_GAP_DAYS) return Outcome(0, maxOf(shields, 0), true)
        var used = 0
        var s = streak
        var d = from
        while (d < untilExclusive) {
            if (!isFreeDay(d)) {
                if (used < shields) {
                    used++
                    s++
                } else {
                    return Outcome(0, maxOf(shields, 0), true)
                }
            }
            d++
        }
        return Outcome(s, used, false)
    }

    /**
     * A workout on [day]. [lastActiveDay] is the last day with a workout, [checkedDay] the last day already
     * settled (0 = none): only the days after both are still open.
     */
    fun onActivity(lastActiveDay: Long, checkedDay: Long, day: Long, streak: Int, shields: Int): Outcome {
        if (lastActiveDay == 0L) return Outcome(1, 0, false)
        // Same day, or the clock moved back: never break the streak for that.
        if (day <= lastActiveDay) return Outcome(streak, 0, false)
        val c = cover(maxOf(lastActiveDay, checkedDay) + 1, day, streak, shields)
        return Outcome(c.streak + 1, c.shieldsUsed, c.broken)
    }
}
