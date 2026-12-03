package com.tamir.hamasa.flows

/*
 * Owner request 2026-12-03: a weekly boss fell in one session. New rules (domain/game/BossLimits):
 *  1. onePhasePerSession  the real BossFights.applySession on a far-past week of "גולם המשקל" (legs + chest),
 *                         with huge stats: every full session stops at the end of a phase; a session with a set
 *                         left undone leaves the boss at 1 HP ("מכת הסיום"); the next complete session finishes it.
 *  2. bossHeals           BossFights.healMissedDays: three missed weekdays heal the boss, never past the top of
 *                         its phase; a second call the same day heals nothing; Friday and Saturday do not count.
 *  3. doneScreenLines     the done screen says why the boss is still standing (phase end / finishing blow).
 */

import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.tamir.hamasa.data.AppGraph
import com.tamir.hamasa.data.db.BossProgressEntity
import com.tamir.hamasa.data.db.SessionEntity
import com.tamir.hamasa.data.db.SessionStatus
import com.tamir.hamasa.data.db.SessionType
import com.tamir.hamasa.data.db.SetLogEntity
import com.tamir.hamasa.data.repo.BossFights
import com.tamir.hamasa.domain.game.BossCatalog
import com.tamir.hamasa.domain.game.BossLimits
import com.tamir.hamasa.domain.tree.TreeModel
import com.tamir.hamasa.ui.theme.HamasaTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "iw-ldrtl-w411dp-h915dp-xxhdpi")
class BossLimitsFlowsTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        if (runCatching { AppGraph.workouts }.isFailure) AppGraph.init(context)
        runBlocking { AppGraph.workouts.seedIfNeeded() }
    }

    /** A far-past week of "גולם המשקל" (BossCatalog.forWeek(week / 7) = index 10). */
    private val week = 19393L                 // Sunday 2023-02-05
    private val healWeek = week - 7 * 15      // the same boss 15 weeks earlier

    private val strong = TreeModel.Stats(upper = 9, lower = 9, stability = 9, endurance = 9)

    /** A finished gym session on [day] with bench + squat; [undone] adds one set that was not completed. */
    private fun session(day: Long, undone: Boolean): Pair<SessionEntity, List<SetLogEntity>> = runBlocking {
        val db = AppGraph.db.sessions()
        val start = day * 86_400_000L + 10 * 3_600_000L
        val s0 = SessionEntity(dateEpochDay = day, type = SessionType.GYM, status = SessionStatus.DONE, modeId = null,
            startedAtMillis = start, endedAtMillis = start + 50 * 60_000L)
        val id = db.insert(s0)
        val sets = ArrayList<SetLogEntity>()
        for (i in 0 until 3) sets.add(SetLogEntity(sessionId = id, exerciseId = "bench_press", setIndex = i, targetReps = 8, targetWeight = 60f, reps = 8, weight = 60f, completed = true))
        for (i in 0 until 3) sets.add(SetLogEntity(sessionId = id, exerciseId = "squat", setIndex = i, targetReps = 8, targetWeight = 80f, reps = 8, weight = 80f, completed = true))
        if (undone) sets.add(SetLogEntity(sessionId = id, exerciseId = "squat", setIndex = 3, targetReps = 8, targetWeight = 80f, reps = 0, weight = 80f, completed = false))
        db.insertSets(sets)
        (db.byId(id) ?: s0.copy(id = id)) to sets
    }

    @Test
    fun onePhasePerSession() {
        val flow = "onePhasePerSession"
        val boss = BossCatalog.forWeek(week / 7)
        assertEquals("[$flow] the boss of the week", "weight_golem", boss.id)
        // a fresh, full row for the week (forDay builds it with the right HP for a returning boss)
        runBlocking {
            val fresh = BossFights.forDay(week).second
            AppGraph.db.game().upsertBoss(fresh.copy(hp = fresh.maxHp, defeated = false))
        }

        var day = week
        var r = runBlocking { val (s, sets) = session(day, undone = false); BossFights.applySession(s, sets, strong) }
        assertNotNull("[$flow] the boss was hit", r)
        val max = r!!.maxHp
        val bands = r.bands
        println("[flow-step] $flow: max $max, bands $bands, first session ${r.hpBefore} -> ${r.hpAfter}")
        assertEquals("[$flow] the first session stops at the end of phase 1", BossLimits.bandFloor(0, max, bands), r.hpAfter)
        assertTrue("[$flow] it says so", r.stoppedAtPhase)
        assertTrue("[$flow] not defeated in one session", !r.defeatedNow)

        // the middle phases, one session each
        for (idx in 1 until bands - 1) {
            day++
            r = runBlocking { val (s, sets) = session(day, undone = false); BossFights.applySession(s, sets, strong) }!!
            assertEquals("[$flow] session ${idx + 1} ends phase ${idx + 1}", BossLimits.bandFloor(idx, max, bands), r.hpAfter)
        }

        // last phase with a set left undone: the boss hangs on at 1
        day++
        r = runBlocking { val (s, sets) = session(day, undone = true); BossFights.applySession(s, sets, strong) }!!
        assertEquals("[$flow] no finishing blow: 1 HP left", 1, r.hpAfter)
        assertTrue("[$flow] the finishing blow is asked for", r.needsFinisher)

        // a complete session finishes it
        day++
        r = runBlocking { val (s, sets) = session(day, undone = false); BossFights.applySession(s, sets, strong) }!!
        assertTrue("[$flow] defeated by the finishing blow", r.defeatedNow)
        assertEquals("[$flow] it took ${bands + 1} sessions here", 0, r.hpAfter)
    }

    @Test
    fun bossHeals() {
        val flow = "bossHeals"
        val boss = BossCatalog.forWeek(healWeek / 7)
        val thursday = healWeek + 4
        runBlocking {
            val fresh = BossFights.forDay(healWeek).second
            val bands = BossLimits.bands(BossFights.returningTimes(boss, healWeek))
            val max = fresh.maxHp
            // deep in phase 2: one above the floor of phase 2
            val start = BossLimits.bandFloor(1, max, bands) + 1
            AppGraph.db.game().upsertBoss(BossProgressEntity(boss.id, healWeek, start, max, false))
            AppGraph.prefs.update { it.copy(lastActiveDay = healWeek, bossHealDay = 0L) }
            val healed = BossFights.healMissedDays(today = thursday)   // Monday, Tuesday, Wednesday missed
            val hp = AppGraph.db.game().bossForWeekOnce(healWeek)!!.hp
            println("[flow-step] $flow: max $max, bands $bands, $start -> $hp")
            assertTrue("[$flow] the boss healed", healed > 0)
            assertEquals("[$flow] never past the top of its phase", minOf(start + 3 * ((max * 10 + 99) / 100), BossLimits.bandTop(1, max, bands)), hp)
            assertEquals("[$flow] the same day heals once", 0, BossFights.healMissedDays(today = thursday))

            // Friday and Saturday are free: from Thursday's workout to Sunday nothing heals
            AppGraph.db.game().upsertBoss(BossProgressEntity(boss.id, healWeek, start, max, false))
            AppGraph.prefs.update { it.copy(lastActiveDay = healWeek + 4, bossHealDay = 0L) }
            assertEquals("[$flow] the weekend heals nothing", 0, BossFights.healMissedDays(today = healWeek + 6))
            AppGraph.prefs.update { it.copy(lastActiveDay = 0L, bossHealDay = 0L) }
        }
    }

    @Test
    fun doneScreenLines() {
        val flow = "doneScreenLines"
        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                HamasaTheme {
                    Column(Modifier.padding(16.dp)) {
                        Text(BossLimits.STOPPED_HE + " " + BossLimits.stepHe(10, 15, 3) + ".", modifier = Modifier.testTag("stop"))
                        Text(BossLimits.FINISHER_HE, modifier = Modifier.testTag("finisher"))
                    }
                }
            }
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        composeRule.waitForIdle()
        assertTrue("[$flow] the phase line", composeRule.onAllNodes(hasTestTag("stop")).fetchSemanticsNodes().isNotEmpty())
        for (line in listOf(BossLimits.STOPPED_HE, BossLimits.FINISHER_HE)) {
            assertTrue("[$flow] Hebrew only: $line", line.none { it in 'a'..'z' || it in 'A'..'Z' })
        }
        val f = File("build/screenshots/flows/boss_limits_lines.png")
        f.parentFile?.mkdirs()
        runCatching { composeRule.onRoot().captureRoboImage(f.path) }
    }
}
