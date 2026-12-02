package com.tamir.hamasa.flows

/*
 * Owner report of 2026-12-02: describing a meal in words used up the AI and failed on long sentences ("שגיאה"),
 * although the server had no usage problem: the whole sentence went to the expensive model, which thinks long
 * on Hebrew, and the meal screen stopped waiting before the answer came.
 *
 *  1. freeTextPieces   the food base reads a free sentence by itself: known foods (also with a glued prefix, a
 *                      typo, filler words around them, a weight after the food) are computed on the phone; only
 *                      the words it does not know are left as unknown parts, a dish kept whole.
 *  2. ownerSentence    his exact sentence: bread, bread ends, hummus and pastrami from the base; only "גבנץ" and
 *                      "3 סרוולד" are asked, in one call, and come back under his own words.
 *  3. noAnswer         when the AI does not answer, the review still opens: the unknown parts wait with 0 calories.
 */

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.tamir.hamasa.data.AppGraph
import com.tamir.hamasa.data.ai.MealEstimator
import com.tamir.hamasa.data.food.FoodSeed
import com.tamir.hamasa.domain.food.FoodIndex
import com.tamir.hamasa.domain.food.FoodItem
import com.tamir.hamasa.ui.food.FoodViewModel
import com.tamir.hamasa.ui.food.PhotoPhase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "iw-ldrtl-w411dp-h915dp-xxhdpi")
class FreeTextFlowsTest {

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        if (runCatching { AppGraph.workouts }.isFailure) AppGraph.init(context)
    }

    @After
    fun tearDown() {
        MealEstimator.piecesOverride = null
    }

    private val idx by lazy { FoodIndex(FoodSeed.facts) }

    private fun known(p: FoodIndex.Piece): FoodItem = (p as FoodIndex.Piece.Known).item
    private fun unknown(p: FoodIndex.Piece): FoodIndex.Piece.Unknown = p as FoodIndex.Piece.Unknown

    private fun waitReview(flow: String, vm: FoodViewModel): PhotoPhase.Review {
        val start = System.currentTimeMillis()
        while (true) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            val ph = vm.phase.value
            if (ph is PhotoPhase.Review) return ph
            if (System.currentTimeMillis() - start > 20_000L) fail("[$flow] no review, phase $ph")
            Thread.sleep(50)
        }
    }

    // ------------------------------------------------------------------ 1

    @Test
    fun freeTextPieces() {
        val flow = "freeTextPieces"
        val a = idx.pieces("בצהריים היה לי שניצל עם פירה ואז בורקס גבינה")!!
        assertEquals("[$flow] fillers dropped, three foods", listOf("שניצל עוף", "פירה", "בורקס גבינה"), a.map { known(it).nameHe })

        val b = idx.pieces("פיטה עם חומס ושניצל")!!
        assertEquals("[$flow] typos: pita and hummus", listOf("פיתה", "חומוס", "שניצל עוף"), b.map { known(it).nameHe })

        val c = idx.pieces("אכלתי במסעדה סטייק אנטריקוט 300 גרם עם תפוחי אדמה")!!
        assertEquals("[$flow] the weight after the food", 300, known(c[0]).grams)
        assertEquals("[$flow] two foods", 2, c.size)

        val d = idx.pieces("200 גרם חזה עוף ותבשיל עוף")!!
        assertEquals("[$flow] chicken known", 200, known(d[0]).grams)
        assertEquals("[$flow] the unknown dish kept whole", "תבשיל עוף", unknown(d[1]).words)

        val e = idx.pieces("2 פשטידות ברוקולי וסלט")!!
        assertEquals("[$flow] dish with a count", "2 פשטידות ברוקולי", unknown(e[0]).text)

        assertEquals("[$flow] a bowl is not food", listOf("קורנפלקס", "חלב 3%"), idx.pieces("קערת קורנפלקס עם חלב")!!.map { known(it).nameHe })
    }

    // ------------------------------------------------------------------ 2

    @Test
    fun ownerSentence() {
        val flow = "ownerSentence"
        val text = "פרוסה של לחם מלא ושתי קצוות ועל כול אחד מהם חומוס פסטרמה גבנץ ו3 פרוסות סרוולד"
        val p = idx.pieces(text)!!
        assertEquals("[$flow] six parts", 6, p.size)
        assertEquals("[$flow] the base parts", listOf("לחם מלא", "קצה לחם", "חומוס", "פסטרמה"), p.take(4).map { known(it).nameHe })
        assertEquals("[$flow] two bread ends", 80, known(p[1]).grams)

        val asked = ArrayList<List<String>>()
        MealEstimator.piecesOverride = { parts ->
            asked.add(parts)
            parts.map { FoodItem("שם של המודל", 30, 90, 4f, 1f, 8f, 0.7f) }
        }
        val vm = FoodViewModel()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        vm.describe(text)
        val review = waitReview(flow, vm)
        assertEquals("[$flow] one call", 1, asked.size)
        assertEquals("[$flow] only the unknown parts were asked", listOf("גבנץ", "3 סרוולד"), asked[0])
        assertEquals("[$flow] six items in his order", 6, review.items.size)
        assertEquals("[$flow] his words name the answers", listOf("גבנץ", "סרוולד"), review.items.takeLast(2).map { it.nameHe })
        assertTrue("[$flow] the note says what came from where", review.noteHe.contains("מהמאגר"))
        vm.cancelReview()
    }

    // ------------------------------------------------------------------ 3

    @Test
    fun noAnswer() {
        val flow = "noAnswer"
        MealEstimator.piecesOverride = { null }
        val vm = FoodViewModel()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        vm.describe("200 גרם חזה עוף ותבשיל של סבתא")
        val review = waitReview(flow, vm)
        assertEquals("[$flow] chicken and the unknown dish", 2, review.items.size)
        assertEquals("[$flow] the dish waits with 0 calories", 0, review.items[1].kcal)
        assertEquals("[$flow] under his words", "תבשיל", review.items[1].nameHe)
        assertTrue("[$flow] the note explains", review.noteHe.contains("לא זוהה"))
        vm.cancelReview()
    }
}
