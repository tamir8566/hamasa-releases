package com.tamir.hamasa.data.ai

import java.util.Locale
import kotlin.math.roundToInt

/**
 * Owner request 2026-12-28: a recipe's numbers per 100 grams, and what the grams he actually ate come to.
 * A recipe keeps its numbers for [ChefRecipe.grams] grams (his own recipes: exactly 100 g); everything here is a
 * plain proportion of those. Pure.
 */
object Per100 {
    private fun r1(x: Float): Float = (x * 10f).roundToInt() / 10f

    fun kcal100(r: ChefRecipe): Int = if (r.grams <= 0) 0 else (r.kcal * 100f / r.grams).roundToInt()
    fun protein100(r: ChefRecipe): Float = if (r.grams <= 0) 0f else r1(r.proteinG * 100f / r.grams)
    fun carbs100(r: ChefRecipe): Float = if (r.grams <= 0) 0f else r1(r.carbsG * 100f / r.grams)
    fun fat100(r: ChefRecipe): Float = if (r.grams <= 0) 0f else r1(r.fatG * 100f / r.grams)

    /** The recipe as [g] grams of it: kcal and macros in proportion. */
    fun scaled(r: ChefRecipe, g: Int): ChefRecipe {
        if (r.grams <= 0 || g <= 0) return r
        val f = g.toFloat() / r.grams
        return r.copy(grams = g, kcal = (r.kcal * f).roundToInt(), proteinG = r1(r.proteinG * f), carbsG = r1(r.carbsG * f), fatG = r1(r.fatG * f))
    }

    fun fmt(x: Float): String = if (x == x.toInt().toFloat()) x.toInt().toString() else String.format(Locale.US, "%.1f", x)

    /** "ב-100 גרם: 145 קלוריות · חלבון 12.4 · פחמימות 14.3 · שומן 3.8" */
    fun lineHe(r: ChefRecipe): String =
        "ב-100 גרם: ${kcal100(r)} קלוריות · חלבון ${fmt(protein100(r))} · פחמימות ${fmt(carbs100(r))} · שומן ${fmt(fat100(r))}"

    /** "יוצא: 363 קלוריות · חלבון 31 · פחמימות 35.8 · שומן 9.5" */
    fun totalHe(r: ChefRecipe): String =
        "יוצא: ${r.kcal} קלוריות · חלבון ${fmt(r.proteinG)} · פחמימות ${fmt(r.carbsG)} · שומן ${fmt(r.fatG)}"
}
