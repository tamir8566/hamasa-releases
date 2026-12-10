package com.tamir.hamasa.flows

/*
 * Owner request 2026-12-10: the average hours of sleep in every month, in the monthly summary and on its own page.
 *  1. sleepLogSources   watch nights land in the lasting log; his own slider value wins over the watch that night.
 *  2. sleepScreens      this month 7:00 (6:30 + 7:30), last month 6:00: the sleep page shows the average, the change
 *                       ("שעה יותר") and a line per month; the monthly summary card shows 7:00.
 *                       Images: build/screenshots/flows/sleep_*.png
 */

import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.tamir.hamasa.data.AppGraph
import com.tamir.hamasa.data.health.SleepLog
import com.tamir.hamasa.data.health.WatchStore
import com.tamir.hamasa.ui.progress.MonthlySummaryScreen
import com.tamir.hamasa.ui.sleep.SleepScreen
import com.tamir.hamasa.ui.theme.HamasaTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
class SleepFlowsTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        if (runCatching { AppGraph.workouts }.isFailure) AppGraph.init(context)
        runBlocking { AppGraph.workouts.seedIfNeeded() }
        // the one-time fill from old data counts as done, so only the nights a test adds count
        SleepLog.resetForTests(backfilled = true)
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

    private fun shot(name: String) {
        pump(200)
        val f = File("build/screenshots/flows/$name.png")
        f.parentFile?.mkdirs()
        runCatching { composeRule.onRoot().captureRoboImage(f.path) }
    }

    @Test
    fun sleepLogSources() {
        val flow = "sleepLogSources"
        val day = YearMonth.now().minusMonths(30).atDay(10).toEpochDay()
        WatchStore.putSleep(mapOf(day to 400))
        assertEquals("[$flow] a watch night is kept", 400, SleepLog.current()[day])
        SleepLog.putManual(day, 450)
        WatchStore.putSleep(mapOf(day to 380))
        assertEquals("[$flow] his own value wins over the watch", 450, SleepLog.current()[day])
    }

    @Test
    fun sleepScreens() {
        val flow = "sleepScreens"
        val now = YearMonth.now()
        val prev = now.minusMonths(1)
        SleepLog.putManual(now.atDay(1).toEpochDay(), 390)      // 6:30
        SleepLog.putManual(minOf(now.atDay(2), now.atEndOfMonth()).toEpochDay(), 450)  // 7:30
        SleepLog.putManual(prev.atDay(5).toEpochDay(), 360)     // 6:00

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                HamasaTheme { SleepScreen() }
            }
        }
        pump(600)
        waitFor(flow, "the sleep page") { count(hasTestTag("sleep_top")) > 0 }
        assertTrue("[$flow] the month's average", count(hasText("7:00")) > 0)
        assertTrue("[$flow] in words", count(hasText("ממוצע של 7 שעות בלילה, לפי 2 לילות.")) > 0)
        assertTrue("[$flow] an hour more than last month", count(hasTestTag("sleep_change") and hasText("שעה יותר", substring = true)) > 0)
        assertTrue("[$flow] a line for last month", count(hasTestTag("sleep_month_${prev.year}_${prev.monthValue}")) > 0)
        shot("sleep_01_page")
    }

    @Test
    fun monthlySummarySleep() {
        val flow = "monthlySummarySleep"
        val now = YearMonth.now()
        SleepLog.putManual(now.atDay(1).toEpochDay(), 390)
        SleepLog.putManual(minOf(now.atDay(2), now.atEndOfMonth()).toEpochDay(), 450)
        val s = runBlocking { com.tamir.hamasa.data.repo.MonthlyStats.summary(now) }
        assertEquals("[$flow] the summary's average", 420, s.sleepAvgMin)
        assertEquals("[$flow] two nights", 2, s.sleepNights)

        val ym = now.year * 12 + (now.monthValue - 1)
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                HamasaTheme { MonthlySummaryScreen(ym) }
            }
        }
        pump(600)
        waitFor(flow, "the sleep card") { count(hasTestTag("month_sleep")) > 0 }
        // the card is clickable, so its texts merge into the card's node
        assertTrue("[$flow] 7:00 on the card", count(hasTestTag("month_sleep") and hasText("7:00")) > 0)
        assertTrue("[$flow] the nights", count(hasTestTag("month_sleep") and hasText("לפי 2 לילות", substring = true)) > 0)
        runCatching {
            composeRule.onAllNodes(androidx.compose.ui.test.hasScrollAction())[0]
                .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.ScrollBy) { it(0f, 2600f) }
        }
        pump(800)
        shot("sleep_02_monthly_card")
    }
}
