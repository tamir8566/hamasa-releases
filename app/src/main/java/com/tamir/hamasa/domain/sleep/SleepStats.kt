package com.tamir.hamasa.domain.sleep

import java.time.LocalDate
import java.time.YearMonth

/**
 * Owner request 2026-12-10: the average hours of sleep in every month (the monthly summary and its own screen).
 * Nights are keyed by the day he woke up; a night belongs to the month of that morning. Pure logic.
 */
object SleepStats {
    data class Month(val month: YearMonth, val avgMinutes: Int, val nights: Int)

    /** Average of the nights of [month]; null = no night recorded. */
    fun month(nights: Map<Long, Int>, month: YearMonth): Month? {
        val from = month.atDay(1).toEpochDay()
        val to = month.atEndOfMonth().toEpochDay()
        val list = nights.filter { (d, m) -> d in from..to && m > 0 }.values
        if (list.isEmpty()) return null
        return Month(month, Math.round(list.sum().toDouble() / list.size).toInt(), list.size)
    }

    /** Every month that has nights, newest first. */
    fun months(nights: Map<Long, Int>): List<Month> =
        nights.keys.map { YearMonth.from(LocalDate.ofEpochDay(it)) }.distinct()
            .sortedDescending()
            .mapNotNull { month(nights, it) }

    /** "7 שעות 20 דקות", "6 שעות", "שעה ו-45 דקות" style, short. */
    fun hoursHe(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        val hPart = when (h) {
            0 -> ""
            1 -> "שעה"
            2 -> "שעתיים"
            else -> "$h שעות"
        }
        return when {
            m == 0 -> hPart.ifEmpty { "0 דקות" }
            hPart.isEmpty() -> "$m דקות"
            else -> "$hPart ו-$m דקות"
        }
    }

    /** "לילה אחד", "2 לילות" */
    fun nightsHe(n: Int): String = if (n == 1) "לילה אחד" else "$n לילות"

    /** "6:50" for charts and tiles. */
    fun clock(minutes: Int): String = "${minutes / 60}:${(minutes % 60).toString().padStart(2, '0')}"

    /** Minutes of change against the month before; null = no month before to compare with. */
    fun changeMinutes(now: Month?, before: Month?): Int? =
        if (now == null || before == null) null else now.avgMinutes - before.avgMinutes
}
