package com.tamir.hamasa.domain.progress

import java.util.Locale

/**
 * "כמה הרמתי החודש" (owner request 2026-12-02): the month's lifted weight (weight x reps of every finished set with
 * a weight) as a picture he can hold: "כמו 8.3 אוטובוסים". Pure, so the tests can read it.
 *
 * The things are real, rounded weights. The pick is the heaviest thing that fits at least twice, so the number
 * stays small and readable; the second line uses the next lighter thing.
 */
object LiftCompare {

    data class Thing(
        /** Rounded weight in kilograms. */
        val kg: Double,
        /** "פיל אפריקאי" (one). */
        val one: String,
        /** "פילים אפריקאיים" (many, also for fractions). */
        val many: String,
        /** A short id for tests and for the drawing. */
        val id: String,
        /** Feminine noun: "אחת" instead of "אחד". */
        val fem: Boolean = false
    )

    val things: List<Thing> = listOf(
        Thing(80.0, "מקרר ביתי", "מקררים ביתיים", "fridge"),
        Thing(250.0, "פסנתר", "פסנתרים", "piano"),
        Thing(500.0, "סוס", "סוסים", "horse"),
        Thing(1_500.0, "מכונית משפחתית", "מכוניות משפחתיות", "car", fem = true),
        Thing(2_300.0, "קרנף", "קרנפים", "rhino"),
        Thing(6_000.0, "פיל אפריקאי", "פילים אפריקאיים", "elephant"),
        Thing(12_000.0, "אוטובוס עירוני", "אוטובוסים עירוניים", "bus"),
        Thing(65_000.0, "טנק מרכבה", "טנקי מרכבה", "tank"),
        Thing(150_000.0, "לווייתן כחול", "לווייתנים כחולים", "whale"),
        Thing(225_000.0, "פסל החירות", "פסלי חירות", "liberty")
    )

    data class Match(val thing: Thing, val count: Double) {
        /** "8.3 אוטובוסים עירוניים", "אוטובוס עירוני אחד". */
        val text: String get() = countText(count, thing)
    }

    data class Result(val main: Match, val second: Match?)

    /** Null when nothing was lifted. */
    fun compare(kg: Double): Result? {
        if (kg <= 0.0) return null
        val idx = things.indices.lastOrNull { kg / things[it].kg >= 2.0 } ?: 0
        val main = Match(things[idx], kg / things[idx].kg)
        val second = if (idx > 0) Match(things[idx - 1], kg / things[idx - 1].kg) else null
        return Result(main, second)
    }

    /** One decimal under 10 (2.4), a whole number from 10 (37), with thousands separators. */
    fun countNumber(c: Double): String =
        if (c < 10.0) {
            val r = Math.round(c * 10.0) / 10.0
            if (r == Math.floor(r)) r.toLong().toString() else String.format(Locale.US, "%.1f", r)
        } else String.format(Locale.US, "%,d", Math.round(c))

    fun countText(c: Double, t: Thing): String {
        val num = countNumber(c)
        return if (num == "1") "${t.one} ${if (t.fem) "אחת" else "אחד"}" else "$num ${t.many}"
    }

    /** The big number: "740 ק\"ג" under a ton, "12.4 טון" from a ton. */
    fun amountText(kg: Double): String = "${amountNumber(kg)} ${amountUnit(kg)}"

    fun amountNumber(kg: Double): String =
        if (kg < 1_000.0) String.format(Locale.US, "%,d", Math.round(kg))
        else {
            val t = kg / 1_000.0
            if (t >= 100.0) String.format(Locale.US, "%,d", Math.round(t)) else String.format(Locale.US, "%.1f", t)
        }

    fun amountUnit(kg: Double): String = if (kg < 1_000.0) "ק\"ג" else "טון"

    /** The change against the previous month in whole percent; null when there is nothing to compare with. */
    fun changePercent(kg: Double, prevKg: Double): Int? =
        if (prevKg <= 0.0 || kg <= 0.0) null else Math.round((kg - prevKg) / prevKg * 100.0).toInt()

    /** Shambiuluk's line under the number. */
    fun lineHe(kg: Double): String = when {
        kg <= 0.0 -> "הברזל נח החודש. גם הוא התגעגע."
        kg < 10_000.0 -> "התחלה. הרצפה כבר מרגישה."
        kg < 50_000.0 -> "הרצפה ספגה הכול. היא שתקה. בקושי."
        kg < 150_000.0 -> "טונות. הברזל ביקש הפסקה. לא קיבל."
        else -> "האיש והאגדה. בעיקר הטונות."
    }
}
