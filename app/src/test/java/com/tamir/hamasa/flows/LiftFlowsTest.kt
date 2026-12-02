package com.tamir.hamasa.flows

/*
 * Owner request of 2026-12-02: the monthly summary says how much he lifted in the month (kilograms or tons),
 * compares it to something he can picture (an elephant, a bus, a tank...), and looks colorful and alive.
 *
 *  1. liftCompareLogic   the pure comparison: the heaviest thing that fits at least twice, the next lighter one as
 *                        the second line, numbers under 10 with one decimal, tons from 1,000 kg, "אחת" for a car.
 *  2. liftFromDb         MonthlyStats.summary over real rows: only finished sets with a weight count, and last
 *                        month's total comes along for the change line.
 *  3. monthlyScreenLift  the real summary screen: the lift card shows "9.8 טון", "כמו 4.3 קרנפים" and "+100%"
 *                        against the month before; "החודש הקודם" moves to that month (4.9 טון, "כמו 2.1 קרנפים",
 *                        no change line).
 *                        Images: build/screenshots/flows/lift_*.png
 */

import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.tamir.hamasa.data.AppGraph
import com.tamir.hamasa.data.db.SessionEntity
import com.tamir.hamasa.data.db.SessionStatus
import com.tamir.hamasa.data.db.SessionType
import com.tamir.hamasa.data.db.SetLogEntity
import com.tamir.hamasa.data.repo.MonthlyStats
import com.tamir.hamasa.domain.progress.LiftCompare
import com.tamir.hamasa.ui.progress.MonthlySummaryScreen
import com.tamir.hamasa.ui.theme.HamasaTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "iw-ldrtl-w411dp-h915dp-xxhdpi")
class LiftFlowsTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        if (runCatching { AppGraph.workouts }.isFailure) AppGraph.init(context)
    }

    private fun pump(ms: Long) {
        var waited = 0L
        while (waited < ms) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            composeRule.mainClock.advanceTimeBy(50)
            Thread.sleep(20)
            waited += 50
        }
    }

    private fun count(m: SemanticsMatcher): Int = runCatching {
        composeRule.onAllNodes(m).fetchSemanticsNodes(atLeastOneRootRequired = false).size
    }.getOrDefault(0)

    private fun waitFor(flow: String, step: String, cond: () -> Boolean) {
        val start = System.currentTimeMillis()
        while (!cond()) {
            if (System.currentTimeMillis() - start > 25_000L) fail("[$flow] step '$step' not reached")
            pump(100)
        }
    }

    /** Scrolls the screen by [dy] with the semantics action: performScrollTo would wait for a clock that only
     *  moves by hand here (see SystemFlowsTest) and hang the run. */
    private fun scrollDown(dy: Float) {
        runCatching {
            composeRule.onAllNodes(hasScrollAction())[0].performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, dy) }
        }
        pump(600)
    }

    private fun shot(name: String) {
        pump(200)
        val f = File("build/screenshots/flows/$name.png")
        f.parentFile?.mkdirs()
        runCatching { composeRule.onRoot().captureRoboImage(f.path) }
    }

    // ------------------------------------------------------------------ 1

    @Test
    fun liftCompareLogic() {
        val flow = "liftCompareLogic"
        assertNull("[$flow] nothing lifted, nothing to compare", LiftCompare.compare(0.0))

        val big = LiftCompare.compare(99_600.0)!!
        assertEquals("[$flow] 99.6 t: buses (a tank fits only 1.5 times)", "bus", big.main.thing.id)
        assertEquals("[$flow] 8.3 buses", "8.3 אוטובוסים עירוניים", big.main.text)
        assertEquals("[$flow] second line: elephants, whole from 10", "17 פילים אפריקאיים", big.second!!.text)

        val small = LiftCompare.compare(100.0)!!
        assertEquals("[$flow] under two fridges: still fridges", "fridge", small.main.thing.id)
        assertNull("[$flow] nothing lighter than a fridge", small.second)

        assertEquals("[$flow] exactly one car is feminine", "מכונית משפחתית אחת", LiftCompare.countText(1.0, LiftCompare.things[3]))
        assertEquals("[$flow] 3 t: two cars", "2 מכוניות משפחתיות", LiftCompare.compare(3_000.0)!!.main.text)

        assertEquals("[$flow] under a ton in kg", "740 ק\"ג", LiftCompare.amountText(740.0))
        assertEquals("[$flow] tons with one decimal", "12.5 טון", LiftCompare.amountText(12_480.0))
        assertEquals("[$flow] from 100 t whole tons", "250 טון", LiftCompare.amountText(250_000.0))

        assertEquals("[$flow] +20% against last month", 20, LiftCompare.changePercent(120.0, 100.0))
        assertNull("[$flow] no last month, no change", LiftCompare.changePercent(120.0, 0.0))
        for (kg in listOf(0.0, 5_000.0, 20_000.0, 80_000.0, 300_000.0)) {
            val line = LiftCompare.lineHe(kg)
            assertTrue("[$flow] the line is Hebrew only: $line", line.none { it in 'a'..'z' || it in 'A'..'Z' })
        }
    }

    // ------------------------------------------------------------------ 2

    /** A month far back, so no other test's workouts land in it. */
    private val month: YearMonth = YearMonth.now().minusMonths(14)

    /** Month: bench 5x10x100 + squat 5x8x120 = 9,800 kg (an unfinished set and a body-weight set do not count).
     *  The month before: 7x10x70 = 4,900 kg. */
    private fun seedLifts() = runBlocking {
        AppGraph.workouts.seedIfNeeded()
        // the database can outlive one test in the same run: seed once
        if (MonthlyStats.lifted(month) > 0.0) return@runBlocking
        AppGraph.prefs.update { p -> p.copy(onboarded = true, startWeightKg = 90f, sex = "M", userGender = "M") }
        val db = AppGraph.db.sessions()
        val day = month.atDay(5).toEpochDay()
        val id = db.insert(SessionEntity(dateEpochDay = day, type = SessionType.GYM, status = SessionStatus.DONE, modeId = null))
        val sets = ArrayList<SetLogEntity>()
        for (i in 0 until 5) sets.add(SetLogEntity(sessionId = id, exerciseId = "bench_press", setIndex = i, targetReps = 10, targetWeight = 100f, reps = 10, weight = 100f, completed = true))
        for (i in 0 until 5) sets.add(SetLogEntity(sessionId = id, exerciseId = "squat", setIndex = i, targetReps = 8, targetWeight = 120f, reps = 8, weight = 120f, completed = true))
        sets.add(SetLogEntity(sessionId = id, exerciseId = "bench_press", setIndex = 5, targetReps = 10, targetWeight = 100f, reps = 10, weight = 100f, completed = false))
        sets.add(SetLogEntity(sessionId = id, exerciseId = "pullup", setIndex = 0, targetReps = 10, targetWeight = 0f, reps = 10, weight = 0f, completed = true))
        db.insertSets(sets)

        val prevDay = month.minusMonths(1).atDay(12).toEpochDay()
        val prevId = db.insert(SessionEntity(dateEpochDay = prevDay, type = SessionType.GYM, status = SessionStatus.DONE, modeId = null))
        db.insertSets((0 until 7).map { SetLogEntity(sessionId = prevId, exerciseId = "bench_press", setIndex = it, targetReps = 10, targetWeight = 70f, reps = 10, weight = 70f, completed = true) })
    }

    @Test
    fun liftFromDb() {
        val flow = "liftFromDb"
        seedLifts()
        val s = runBlocking { MonthlyStats.summary(month) }
        assertEquals("[$flow] the month's lifted weight", 9_800.0, s.liftedKg, 0.01)
        assertEquals("[$flow] last month's lifted weight", 4_900.0, s.liftedPrevKg, 0.01)
        assertEquals("[$flow] the month alone", 4_900.0, runBlocking { MonthlyStats.lifted(month.minusMonths(1)) }, 0.01)
    }

    // ------------------------------------------------------------------ 3

    @Test
    fun monthlyScreenLift() {
        val flow = "monthlyScreenLift"
        seedLifts()
        val ym = month.year * 12 + (month.monthValue - 1)
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                HamasaTheme { MonthlySummaryScreen(ym) }
            }
        }
        pump(600)
        waitFor(flow, "the lift card") { count(hasTestTag("month_lift")) > 0 }
        pump(2_500)   // the count-up and the plates
        shot("lift_01_top")
        println("[flow-step] $flow: the lift card")
        scrollDown(650f)
        assertTrue("[$flow] 9.8 tons", count(hasTestTag("month_lift_number") and hasText("9.8")) > 0)
        assertTrue("[$flow] the unit", count(hasText("טון")) > 0)
        assertTrue("[$flow] compared: 9.8 t / 2.3 t rhinos", count(hasTestTag("month_lift_compare") and hasText("כמו 4.3 קרנפים")) > 0)
        assertTrue("[$flow] the second line: cars", count(hasText("או 6.5 מכוניות משפחתיות")) > 0)
        assertTrue("[$flow] double the month before", count(hasTestTag("month_lift_change") and hasText("100%", substring = true)) > 0)
        assertTrue("[$flow] more, not less", count(hasText("יותר מחודש", substring = true)) > 0)
        shot("lift_02_card")

        println("[flow-step] $flow: the colored tiles")
        scrollDown(700f)
        shot("lift_03_tiles")

        println("[flow-step] $flow: the month before")
        composeRule.onAllNodes(hasText("החודש הקודם"))[0].performSemanticsAction(SemanticsActions.OnClick)
        pump(600)
        waitFor(flow, "the month before loaded") { count(hasTestTag("month_lift_number") and hasText("4.9")) > 0 }
        assertTrue("[$flow] 4.9 t: rhinos again", count(hasText("כמו 2.1 קרנפים")) > 0)
        assertEquals("[$flow] no change line without a month before it", 0, count(hasTestTag("month_lift_change")))
    }
}
