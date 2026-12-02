package com.tamir.hamasa.domain.food

import kotlin.math.roundToInt

/**
 * One food of the food base ("מאגר המאכלים"): its values per 100 grams and a usual portion.
 * The base answers "what is in 200 grams of chicken breast" on the phone, so the AI is asked only about
 * foods the base does not know yet (owner request 2026-11-22).
 */
data class FoodFact(
    val nameHe: String,
    val kcal100: Float,
    val protein100: Float,
    val carbs100: Float,
    val fat100: Float,
    /** Grams of a usual portion; for a countable food ([perUnit]) the weight of one piece. */
    val portionG: Int,
    val perUnit: Boolean = false,
    /** Other ways he may write the same food ("ביצים", "ביצה קשה"). */
    val aliases: List<String> = emptyList(),
    val origin: Int = ORIGIN_SEED
) {
    /** This food at [grams]. */
    fun item(grams: Int): FoodItem {
        val g = grams.coerceIn(0, 5000)
        val f = g / 100f
        return FoodItem(
            nameHe.take(40), g, (kcal100 * f).roundToInt(),
            round1(protein100 * f), round1(carbs100 * f), round1(fat100 * f), 1f
        )
    }

    /** "name|kcal|protein|carbs|fat|portion|unit|alias§alias": the stored form (seed rows and his own rows). */
    fun toRow(): String = listOf(
        clean(nameHe), num(kcal100), num(protein100), num(carbs100), num(fat100),
        portionG.toString(), if (perUnit) "1" else "0", aliases.joinToString("§") { clean(it) }
    ).joinToString("|")

    companion object {
        /** Built into the app (the American food tables and the Israeli dishes). */
        const val ORIGIN_SEED = 0
        /** Learned from a meal he saved. */
        const val ORIGIN_LEARNED = 1
        /** Written or corrected by him. */
        const val ORIGIN_EDITED = 2

        private fun clean(s: String): String = s.replace('|', ' ').replace('§', ' ').replace('\n', ' ').trim()

        private fun num(v: Float): String {
            val r = round1(v)
            return if (r == r.toInt().toFloat()) r.toInt().toString() else r.toString()
        }

        /** Null for a broken row. */
        fun fromRow(row: String, origin: Int): FoodFact? {
            val p = row.split('|')
            if (p.size < 7) return null
            val name = p[0].trim()
            val kcal = p[1].toFloatOrNull() ?: return null
            val pr = p[2].toFloatOrNull() ?: return null
            val c = p[3].toFloatOrNull() ?: return null
            val f = p[4].toFloatOrNull() ?: return null
            val portion = p[5].toIntOrNull() ?: return null
            if (name.isEmpty() || kcal < 0f || portion <= 0) return null
            val aliases = if (p.size > 7 && p[7].isNotBlank()) p[7].split('§').map { it.trim() }.filter { it.isNotEmpty() } else emptyList()
            return FoodFact(name, kcal, pr, c, f, portion, p[6].trim() == "1", aliases, origin)
        }

        /** A food as he ate it once: per-100-gram values from the item. Null when it cannot be trusted. */
        fun fromItem(item: FoodItem, origin: Int): FoodFact? {
            val name = clean(item.nameHe)
            if (FoodText.norm(name).length < 2) return null
            if (item.grams < 5 || item.kcal < 1) return null
            val f = 100f / item.grams
            val kcal = item.kcal * f
            if (kcal > 950f) return null
            return FoodFact(name.take(40), round1(kcal), round1(item.proteinG * f), round1(item.carbsG * f), round1(item.fatG * f), item.grams, false, emptyList(), origin)
        }
    }
}

/** Hebrew text helpers of the food base: one spelling per food, and the amounts he writes. */
object FoodText {
    private val LONE_DOT = Regex("(?<!\\d)\\.|\\.(?!\\d)")
    private val PERCENT_WORD = Regex("\\s*אחוזים|\\s*אחוז")
    private val SPACE_PERCENT = Regex("\\s+%")
    private val SPACES = Regex("\\s+")
    private val DIGIT_THEN_LETTER = Regex("(\\d)([^\\d\\s.%])")
    private val LETTER_THEN_DIGIT = Regex("([^\\d\\s.%])(\\d)")

    /** The comparison key of a name: no niqqud, no quote marks, no punctuation, single spaces, "5 אחוז" = "5%". */
    fun norm(s: String): String {
        val sb = StringBuilder()
        for (ch in s.lowercase()) {
            when {
                ch in '֑'..'ׇ' -> Unit
                ch == '׳' || ch == '״' || ch == '\'' || ch == '"' || ch == '`' || ch == '’' -> Unit
                ch == '%' || ch == '.' || ch.isLetterOrDigit() -> sb.append(ch)
                else -> sb.append(' ')
            }
        }
        var t = sb.toString()
        t = LONE_DOT.replace(t, " ")
        t = PERCENT_WORD.replace(t, "%")
        t = SPACE_PERCENT.replace(t, "%")
        return SPACES.replace(t, " ").trim()
    }

    /** The words of a meal text; a comma, a new line or a plus sign becomes the token ",". */
    fun tokens(text: String): List<String> {
        val out = ArrayList<String>()
        val parts = text.replace('\n', ',').replace(';', ',').replace('+', ',').split(',')
        for ((i, part) in parts.withIndex()) {
            var n = norm(part)
            n = DIGIT_THEN_LETTER.replace(n) { m -> m.groupValues[1] + " " + m.groupValues[2] }
            n = LETTER_THEN_DIGIT.replace(n) { m -> m.groupValues[1] + " " + m.groupValues[2] }
            for (w in n.split(' ')) if (w.isNotEmpty()) out.add(w)
            if (i < parts.size - 1) out.add(",")
        }
        return out
    }

    private val NUMBER_WORDS: Map<String, Float> = mapOf(
        "חצי" to 0.5f, "רבע" to 0.25f, "שליש" to 0.33f,
        "אחד" to 1f, "אחת" to 1f,
        "שני" to 2f, "שתי" to 2f, "שניים" to 2f, "שתיים" to 2f, "שתים" to 2f, "שנים" to 2f,
        "שלוש" to 3f, "שלושה" to 3f, "ארבע" to 4f, "ארבעה" to 4f,
        "חמש" to 5f, "חמישה" to 5f, "חמשה" to 5f, "שש" to 6f, "שישה" to 6f, "ששה" to 6f,
        "שבע" to 7f, "שבעה" to 7f, "שמונה" to 8f, "תשע" to 9f, "תשעה" to 9f, "עשר" to 10f, "עשרה" to 10f
    )

    /** Null when [w] is not a number. */
    fun number(w: String): Float? {
        NUMBER_WORDS[w]?.let { return it }
        if (w.isEmpty() || !w[0].isDigit()) return null
        val v = w.toFloatOrNull() ?: return null
        return if (v > 0f && v <= 5000f) v else null
    }

    /** Grams of one of this weight / volume word ("גרם" = 1, "כף" = 15); null when [w] is not one. */
    fun gramsOf(w: String): Float? = when (w) {
        "גרם", "גר", "ג", "גרמים", "g", "gr", "מל", "מיליליטר" -> 1f
        "קילו", "קג", "קילוגרם", "ליטר" -> 1000f
        "כף", "כפות" -> 15f
        "כפית", "כפיות" -> 5f
        else -> null
    }

    /** "כוס", "פרוסה", "יחידה": words that mean "one usual portion of what follows". */
    val PORTION_WORDS: Set<String> = setOf(
        "יחידה", "יחידות", "מנה", "מנות", "כוס", "כוסות", "פרוסה", "פרוסות", "חתיכה", "חתיכות",
        "קערה", "קערות", "צלחת", "צלחות", "פחית", "פחיות", "בקבוק", "בקבוקים", "כדור", "כדורים",
        "משולש", "משולשים", "שקית", "שקיות", "קופסה", "קופסת", "קופסאות",
        "קערת", "צלחת", "מנת", "חתיכת", "פרוסת", "כוסות", "פחית", "בקבוק", "שקית", "גביע", "גביעים", "חבילה", "חבילת"
    )

    /** Words between foods that carry no food. */
    val SKIP: Set<String> = setOf("עם", "ו", "וגם", "גם", "אכלתי", "שתיתי", "ועוד", "עוד", "בתוספת", "פלוס", "ליד", "של")

    /**
     * Words of a free sentence that are not food ("בבוקר אכלתי קצת..."). They end an unknown piece and are dropped
     * from it; a food name that holds one ("לחם מלא") is still found first, by the longest match.
     */
    val FILLER: Set<String> = setOf(
        "אכלתי", "שתיתי", "נשנשתי", "לקחתי", "היה", "היו", "גם", "קצת", "הרבה", "בערך", "כמעט", "מלא", "מלאה",
        "בבוקר", "בצהריים", "בצהרים", "בערב", "בלילה", "היום", "אתמול", "ארוחת", "לארוחת", "בארוחת", "בוקר",
        "צהריים", "צהרים", "ערב", "לפני", "אחרי", "האימון", "אימון", "בבית", "בעבודה", "בחוץ", "ואז", "אז",
        "סתם", "כזה", "כזאת", "איזה", "איזו", "משהו", "אני", "לי", "שלי", "בסוף", "בתור", "כמו", "ממש", "רק",
        "על", "ועל", "כל", "כול", "בכל", "מהם", "מהן", "מעל", "בתוך", "במסעדה", "מסעדה", "אמא", "אבא", "סבתא", "סבא", "דודה", "חבר", "חברה", "ביתי", "ביתית", "מהבית", "טעים", "טעימה"
    )

    /** Filler words that still tell foods apart inside a name ("לחם מלא", "עוגה ביתית"). */
    private val KEEP_IN_NAME: Set<String> = setOf("מלא", "מלאה", "ביתי", "ביתית")

    /** One-letter Hebrew prefixes glued to a word: ו, ה, ב, ל, מ, ש, כ ("והחומוס", "בפיתה"). */
    const val PREFIXES = "והבלמשכ"

    /**
     * The key of "the same food" (owner request 2026-12-02: "סרוולד" was saved four times): the name without
     * amounts, units, portion words and filler words, the words in order. "3 פרוסות סרוולד", "סרוולד" and
     * "פרוסת סרוולד" share one key; "קוטג׳ 5%" and "קוטג׳ 9%" do not. Empty when nothing is left.
     */
    fun canonical(name: String): String =
        norm(name).split(' ').filter { w ->
            w.isNotEmpty() && w !in PORTION_WORDS && gramsOf(w) == null && (w !in FILLER || w in KEEP_IN_NAME) && number(w) == null &&
                !w.all { it.isDigit() || it == '.' }
        }.sorted().joinToString(" ")

    private fun finalForm(stem: String): String {
        if (stem.isEmpty()) return stem
        val last = when (stem.last()) {
            'מ' -> 'ם'
            'נ' -> 'ן'
            'כ' -> 'ך'
            'פ' -> 'ף'
            'צ' -> 'ץ'
            else -> return stem
        }
        return stem.dropLast(1) + last
    }

    /** Singular guesses for a name whose first word is plural ("פיתות" -> "פיתה", "מלפפונים" -> "מלפפון"). */
    fun singulars(key: String): List<String> {
        val sp = key.indexOf(' ')
        val first = if (sp < 0) key else key.substring(0, sp)
        val rest = if (sp < 0) "" else key.substring(sp)
        if (first.length < 4) return emptyList()
        val out = ArrayList<String>()
        if (first.endsWith("ות")) {
            val stem = first.dropLast(2)
            out.add(stem + "ה" + rest)
            out.add(stem + "ת" + rest)
            out.add(finalForm(stem) + rest)
        } else if (first.endsWith("ים")) {
            val stem = first.dropLast(2)
            out.add(finalForm(stem) + rest)
            out.add(stem + "ה" + rest)
        }
        return out
    }
}

/**
 * The searchable food base: [facts] in order, a later fact wins over an earlier one with the same name
 * (his own rows come after the built-in ones). Pure, no Android.
 */
class FoodIndex(val facts: List<FoodFact>) {
    private val byKey = HashMap<String, FoodFact>()
    /** The latest fact of each food name: his corrected row answers for the built-in food's aliases too. */
    private val byName = HashMap<String, FoodFact>()

    init {
        for (f in facts) {
            for (a in f.aliases) {
                val k = FoodText.norm(a)
                if (k.isNotEmpty() && (f.origin != FoodFact.ORIGIN_SEED || !byKey.containsKey(k))) byKey[k] = f
            }
        }
        // a food's own name always wins over another food's alias
        for (f in facts) {
            val k = FoodText.norm(f.nameHe)
            if (k.isNotEmpty()) {
                byKey[k] = f
                byName[k] = f
            }
        }
    }

    /** Same food by [FoodText.canonical]: the latest fact wins (his rows come last). */
    private val byCanon = HashMap<String, FoodFact>()

    init {
        for (f in facts) {
            for (n in listOf(f.nameHe) + f.aliases) {
                val c = FoodText.canonical(n)
                if (c.isNotEmpty() && (f.origin != FoodFact.ORIGIN_SEED || !byCanon.containsKey(c))) byCanon[c] = f
            }
        }
    }

    private fun latest(f: FoodFact): FoodFact = byName[FoodText.norm(f.nameHe)] ?: f

    /** The food called [name] (exact name or alias, or its plural), or null. Never a guess by similarity. */
    fun find(name: String): FoodFact? = find(name, loose = true)

    /**
     * [loose] = also a name variant ("3 פרוסות סרוולד" -> "סרוולד"). The sentence reader asks without it: there the
     * amount is read on its own, and "אנטריקוט 300 גרם" must not become the food "אנטריקוט" at its usual portion.
     */
    private fun find(name: String, loose: Boolean): FoodFact? {
        val key = FoodText.norm(name)
        if (key.isEmpty()) return null
        byKey[key]?.let { return latest(it) }
        for (c in FoodText.singulars(key)) byKey[c]?.let { return latest(it) }
        // "3 פרוסות סרוולד" is the food "סרוולד"
        val canon = FoodText.canonical(key)
        if (loose && canon.isNotEmpty() && canon != key) byCanon[canon]?.let { return latest(it) }
        return null
    }

    private fun findWords(words: List<String>): FoodFact? {
        if (words.contains(",")) return null
        find(words.joinToString(" "), loose = false)?.let { return it }
        // "ואורז", "והחומוס", "בפיתה": up to two prefix letters glued to the first word
        var first = words[0]
        for (k in 0 until 2) {
            if (first.length <= 2 || first[0] !in FoodText.PREFIXES) break
            first = first.substring(1)
            find((listOf(first) + words.drop(1)).joinToString(" "), loose = false)?.let { return it }
        }
        return null
    }

    /** Names of one word, for the typo search ([closeTo]). */
    private val oneWordKeys: List<String> by lazy { byKey.keys.filter { !it.contains(' ') && it.length >= 3 } }

    /**
     * One mistyped word ("פיטה", "חומס"): the base name one letter away (a letter wrong, missing, extra or two
     * letters swapped), the same first letter. The usual Hebrew slips weigh less: a missing or extra ו / י, and
     * letters that sound alike (ט/ת, כ/ק, ס/ש/צ, א/ע, ו/ב, ח/כ). Words under 4 letters and a tie give null: a wrong
     * food is worse than an unknown one.
     */
    fun closeTo(word: String): FoodFact? {
        val w = FoodText.norm(word)
        if (w.length < 4 || w.contains(' ') || w.any { it.isDigit() }) return null
        var best: FoodFact? = null
        var bestScore = Int.MAX_VALUE
        var tie = false
        for (k in oneWordKeys) {
            if (k[0] != w[0] || kotlin.math.abs(k.length - w.length) > 1) continue
            val score = slipScore(w, k) ?: continue
            val f = byKey[k] ?: continue
            if (score < bestScore) { best = f; bestScore = score; tie = false }
            else if (score == bestScore && best !== f) tie = true
        }
        return if (best == null || tie) null else latest(best)
    }

    private fun soundAlike(a: Char, b: Char): Boolean = SOUND_ALIKE.any { a in it && b in it }

    /** 1 = letters that sound alike, 2 = a missing or extra ו / י, 3 = any other one-letter slip, null = further. */
    private fun slipScore(a: String, b: String): Int? {
        if (a == b) return null
        if (a.length == b.length) {
            val diff = a.indices.filter { a[it] != b[it] }
            if (diff.size == 1) return if (soundAlike(a[diff[0]], b[diff[0]])) 1 else 3
            if (diff.size == 2 && diff[1] == diff[0] + 1 && a[diff[0]] == b[diff[1]] && a[diff[1]] == b[diff[0]]) return 3
            return null
        }
        val (s, l) = if (a.length < b.length) Pair(a, b) else Pair(b, a)
        var i = 0
        while (i < s.length && s[i] == l[i]) i++
        if (s.substring(i) != l.substring(i + 1)) return null
        return if (l[i] == 'ו' || l[i] == 'י') 2 else 3
    }

    /** Longest food name starting at [from]: the food and how many words it took, or null. */
    private fun longest(tokens: List<String>, from: Int): Pair<FoodFact, Int>? {
        val max = minOf(MAX_WORDS, tokens.size - from)
        for (len in max downTo 1) {
            val f = findWords(tokens.subList(from, from + len))
            if (f != null) return Pair(f, len)
        }
        return null
    }

    /** [longest], then one mistyped word. */
    private fun longestOrClose(tokens: List<String>, from: Int): Pair<FoodFact, Int>? {
        longest(tokens, from)?.let { return it }
        val t = tokens[from]
        if (t == "," || t in FoodText.SKIP || t in FoodText.FILLER) return null
        return closeTo(t)?.let { Pair(it, 1) }
    }

    /** A part of a free meal text: a food the base knows (computed here), or words it does not know. */
    sealed class Piece {
        data class Known(val item: FoodItem) : Piece()
        /** [words] as he wrote them; [grams] when he gave a weight, [count] when he gave a number; 0 = not given. */
        data class Unknown(val words: String, val grams: Int = 0, val count: Float = 0f) : Piece() {
            /** The words with the amount, for the AI and for the review ("2 בורקס", "150 גרם קינואה"). */
            val text: String
                get() = when {
                    grams > 0 -> "$grams גרם $words"
                    count > 0f -> (if (count == count.toInt().toFloat()) count.toInt().toString() else count.toString()) + " " + words
                    else -> words
                }
        }
    }

    /**
     * A whole free meal text ("בבוקר אכלתי 2 פיתות עם חומוס ומשהו של בורקס") as pieces, in order: every food the
     * base knows (also with a glued prefix or one wrong letter) becomes an item here; the words in between that are
     * not food become one unknown piece each. Null when the text has nothing at all.
     */
    fun pieces(text: String): List<Piece>? {
        val tokens = FoodText.tokens(text)
        if (tokens.isEmpty()) return null
        val out = ArrayList<Piece>()
        var i = 0
        while (i < tokens.size) {
            val t = tokens[i]
            if (t == "," || t in FoodText.SKIP || t in FoodText.FILLER) {
                // a filler word is skipped, unless a food name starts with it ("מלא" alone is not food)
                if (t == "," || longest(tokens, i) == null) { i++; continue }
            }
            var amount: Float? = FoodText.number(t)
            // "ושתי פיתות": the "and" glued to the number word
            if (amount == null && t.length > 1 && t[0] == 'ו') amount = FoodText.number(t.substring(1))
            var j = i
            if (amount != null) {
                j = i + 1
                if (j < tokens.size && tokens[j] == "וחצי") { amount = amount + 0.5f; j++ }
            }
            if (j >= tokens.size) break
            var grams: Float? = null
            val unit = FoodText.gramsOf(tokens[j])
            if (unit != null && (amount != null || unit > 1f) && j + 1 < tokens.size) {
                // "200 גרם ...", "כף ...", "2 כפות ..."
                grams = (amount ?: 1f) * unit
                j++
            }
            while (j < tokens.size && tokens[j] == "של") j++
            if (j >= tokens.size) break
            // a big bare number before a food is a weight: "150 אורז" = 150 grams
            if (grams == null && amount != null && amount > MAX_BARE_COUNT) { grams = amount; amount = null }
            var hit = longestOrClose(tokens, j)
            if (hit == null && grams == null && tokens[j] in FoodText.PORTION_WORDS && j + 1 < tokens.size) {
                // "כוס אורז", "2 פרוסות לחם מלא": the word only says "a portion"
                var k = j + 1
                while (k < tokens.size && tokens[k] == "של") k++
                if (k < tokens.size) {
                    val h = longestOrClose(tokens, k)
                    if (h != null) { hit = h; j = k }
                }
            }
            if (hit != null) {
                val fact = hit.first
                var end = j + hit.second
                // the weight after the food: "אנטריקוט 300 גרם"
                if (grams == null && amount == null && end + 1 < tokens.size) {
                    val n = FoodText.number(tokens[end])
                    val u = FoodText.gramsOf(tokens[end + 1])
                    if (n != null && u != null) { grams = n * u; end += 2 }
                }
                val g = when {
                    grams != null -> grams
                    amount != null -> amount * fact.portionG
                    else -> fact.portionG.toFloat()
                }
                out.add(Piece.Known(fact.item(g.roundToInt().coerceIn(1, 5000))))
                i = end
                continue
            }
            // not food the base knows: collect the words up to the next comma, joining word, amount or known food
            val words = ArrayList<String>()
            var k = j
            while (k < tokens.size) {
                val w = tokens[k]
                // "של" joins the words of one dish ("תבשיל של סבתא"); the other joining words end the piece
                if (w == "," || (w in FoodText.SKIP && w != "של")) break
                if (k > j && (FoodText.number(w) != null || (w.length > 1 && w[0] == 'ו' && FoodText.number(w.substring(1)) != null))) break
                if (k > j) {
                    val next = longest(tokens, k)
                    if (next != null) {
                        // "פשטידת ברוקולי": a known food right after unknown words is part of the same dish
                        if (words.isNotEmpty() && tokens[k - 1] == words.last() || (words.isNotEmpty() && tokens[k - 1].endsWith(words.last()))) {
                            for (x in k until k + next.second) words.add(tokens[x])
                            k += next.second
                        }
                        break
                    }
                }
                if (w !in FoodText.FILLER && w !in FoodText.PORTION_WORDS) {
                    // "ותבשיל": the "and" glued to the first word goes ("וופל" keeps its double letter)
                    val clean = if (words.isEmpty() && w.length >= 4 && w[0] == 'ו' && w[1] != 'ו') w.substring(1) else w
                    words.add(clean)
                }
                k++
            }
            while (words.isNotEmpty() && words.last() == "של") words.removeAt(words.size - 1)
            if (k == j) k = j + 1
            if (words.isNotEmpty()) {
                out.add(Piece.Unknown(words.joinToString(" "), grams?.roundToInt()?.coerceIn(0, 5000) ?: 0, amount ?: 0f))
            }
            i = k
        }
        return if (out.isEmpty() || out.size > MAX_ITEMS) null else out
    }

    /**
     * A whole meal text as items, ONLY when every food in it is known (see [pieces]); null otherwise.
     * A food without an amount gets its usual portion.
     */
    fun parse(text: String): List<FoodItem>? {
        val p = pieces(text) ?: return null
        if (p.any { it is Piece.Unknown }) return null
        return p.map { (it as Piece.Known).item }
    }

    /**
     * Items that came from the AI, with the numbers of every food the base knows taken from the base (same food,
     * same numbers, every time). The name, the grams and the confidence stay. Second value: how many were known.
     */
    fun applyKnown(items: List<FoodItem>): Pair<List<FoodItem>, Int> {
        var known = 0
        val out = items.map { x ->
            val f = if (x.grams > 0) find(x.nameHe) else null
            if (f == null) x else {
                known++
                f.item(x.grams).copy(nameHe = x.nameHe, confidence = x.confidence)
            }
        }
        return Pair(out, known)
    }

    companion object {
        /** Most aliases a merged row keeps. */
        const val MAX_ALIASES = 12

        /**
         * His rows with one row per food (owner request 2026-12-02): a LEARNED row that the built-in base already
         * has goes; rows that are the same food ([FoodText.canonical]) become one, the one he wrote by hand first,
         * else the newest, and the other names stay as its aliases so they are still found. Order kept.
         */
        fun tidy(user: List<FoodFact>, seed: List<FoodFact>): List<FoodFact> {
            val seedKeys = HashSet<String>()
            for (f in seed) for (n in listOf(f.nameHe) + f.aliases) {
                seedKeys.add(FoodText.norm(n))
                FoodText.canonical(n).takeIf { it.isNotEmpty() }?.let { seedKeys.add(it) }
            }
            val mine = user.filter { f ->
                f.origin == FoodFact.ORIGIN_EDITED ||
                    (FoodText.norm(f.nameHe) !in seedKeys && FoodText.canonical(f.nameHe).let { it.isEmpty() || it !in seedKeys })
            }
            fun keyOf(f: FoodFact): String = FoodText.canonical(f.nameHe).ifEmpty { "=" + FoodText.norm(f.nameHe) }
            val groups = LinkedHashMap<String, MutableList<Int>>()
            mine.forEachIndexed { i, f -> groups.getOrPut(keyOf(f)) { ArrayList() }.add(i) }
            val keepAt = HashMap<Int, FoodFact>()
            for (idxs in groups.values) {
                val rows = idxs.map { mine[it] }
                val keptIdx = idxs.lastOrNull { mine[it].origin == FoodFact.ORIGIN_EDITED } ?: idxs.last()
                var kept = mine[keptIdx]
                // the shown name: his own when he wrote the row, else the plainest one ("סרוולד", not "3 פרוסות סרוולד")
                if (kept.origin != FoodFact.ORIGIN_EDITED) {
                    val plain = rows.map { it.nameHe }
                        .filter { n -> FoodText.norm(n).split(' ').sorted().joinToString(" ") == FoodText.canonical(n) }
                        .minByOrNull { it.length }
                    if (plain != null) kept = kept.copy(nameHe = plain)
                }
                val own = FoodText.norm(kept.nameHe)
                val names = LinkedHashMap<String, String>()
                for (r in rows) for (n in kept.aliases + listOf(r.nameHe) + r.aliases) {
                    val k = FoodText.norm(n)
                    if (k.isNotEmpty() && k != own && !names.containsKey(k)) names[k] = n.trim()
                }
                keepAt[keptIdx] = kept.copy(aliases = names.values.take(MAX_ALIASES))
            }
            return mine.indices.mapNotNull { keepAt[it] }
        }

        private val SOUND_ALIKE = listOf("טת", "כק", "סש", "אע", "וב", "חכ")
        const val MAX_WORDS = 6
        const val MAX_ITEMS = 12
        const val MAX_BARE_COUNT = 12f
    }
}
