package com.tamir.hamasa.data.repo

import com.tamir.hamasa.data.AppGraph
import com.tamir.hamasa.data.db.BossProgressEntity
import com.tamir.hamasa.data.db.Branch
import com.tamir.hamasa.data.db.SessionEntity
import com.tamir.hamasa.data.db.SetLogEntity
import com.tamir.hamasa.domain.Days
import com.tamir.hamasa.domain.game.Boss
import com.tamir.hamasa.domain.game.BossCatalog
import com.tamir.hamasa.domain.game.BossLimits
import com.tamir.hamasa.domain.game.StreakRules
import com.tamir.hamasa.domain.game.BossPhase
import com.tamir.hamasa.domain.game.BossPhases
import com.tamir.hamasa.domain.game.BossReturn
import com.tamir.hamasa.domain.game.BossWeakness
import com.tamir.hamasa.domain.game.WeakGrade
import com.tamir.hamasa.domain.game.Professions
import com.tamir.hamasa.domain.game.StatEffects
import com.tamir.hamasa.domain.tree.TreeModel

/** What one session did to the boss of its week. */
data class BossResult(
    val bossId: String,
    val nameHe: String,
    val damage: Int,
    val hits: Int,
    val rounds: Int,
    val hpBefore: Int,
    val hpAfter: Int,
    val maxHp: Int,
    /** The boss fell in this session. */
    val defeatedNow: Boolean,
    /** "קרבות בוס בשלבים": phase when the session started / after its hits. */
    val phaseBefore: BossPhase = BossPhase.STRENGTH,
    val phaseAfter: BossPhase = BossPhase.STRENGTH,
    /** "אויב חוזר": how many times this boss was beaten in earlier weeks (0 = first meeting). */
    val returningTimes: Int = 0,
    /** "כל בוס נפגע משילוב אחר": how this session matched the boss's weakness, and the weakness line. */
    val grade: WeakGrade = WeakGrade.FULL,
    val weaknessHe: String = "",
    /** BossLimits: the session stopped at the end of a phase (one session, one phase). */
    val stoppedAtPhase: Boolean = false,
    /** BossLimits: the boss stays at 1 HP until a session with every set done or a record. */
    val needsFinisher: Boolean = false,
    /** Phases of this boss (3; a returning boss has 4). */
    val bands: Int = 3
)

/**
 * Boss fights in rounds (spec: "כל סט שהושלם הוא מכה, הנזק נקבע לפי נתוני שמביולוק, והסיבולת קובעת כמה סיבובים יש לך").
 *  - BossWeakness decides how hard a session hits: every boss has a two-ingredient weakness; both = every hit
 *    double, one = half, none = no damage (domain/game/BossWeakness, facts from BossFacts);
 *  - every completed set is a hit; damage per hit from BossPhases: strength above 2/3 HP, endurance down to 1/3,
 *    stability below ("קרבות בוס בשלבים");
 *  - a boss beaten in an earlier week comes back with more HP and its own line (BossReturn, "אויב חוזר");
 *  - rounds per session = 6 + 2 x endurance; hits beyond that do not count;
 *  - BossLimits (owner 2026-12-03, about three good sessions a boss): one session clears one phase at most (half
 *    a phase with half the weakness), the last HP needs the finishing blow, missed weekdays heal the boss;
 *  - HP = catalog maxHp x StatEffects.BOSS_HP_SCALE. Rows saved before the round model (maxHp equal to the
 *    catalog value) are scaled up proportionally the first time they are read, so the bar keeps its fill.
 */
object BossFights {

    /** The boss of the week that contains [day] and its progress (rescaled when needed, not yet saved). */
    suspend fun forDay(day: Long): Pair<Boss, BossProgressEntity> {
        val week = Days.weekStartOf(day)
        val boss = BossCatalog.forWeek(week / 7)
        val row = AppGraph.db.game().bossForWeekOnce(week)
        val n = normalize(boss, week, row)
        if (row != null) return boss to n
        // "אויב חוזר": a fresh week of a boss beaten before starts stronger (a started week is never raised)
        val times = returningTimes(boss, week)
        if (times <= 0) return boss to n
        val max = BossReturn.maxHpFor(boss, times)
        return boss to n.copy(hp = max, maxHp = max)
    }

    /**
     * "אויב חוזר": defeats of [boss] in weeks before [week]. First reconciles Prefs.bossDefeatsCsv with the stored
     * row of an earlier week (a defeat made by any path, e.g. meal photos, is still on that row until the new
     * week's row replaces it), so every defeat is counted once.
     */
    suspend fun returningTimes(boss: Boss, week: Long): Int {
        val old = runCatching { AppGraph.db.game().bossesOnce() }.getOrDefault(emptyList())
            .firstOrNull { it.bossId == boss.id && it.defeated && it.weekEpoch < week }
        if (old != null) {
            val rec = BossReturn.parse(AppGraph.prefs.current().bossDefeatsCsv)[boss.id]
            if (rec == null || rec.lastWeek < old.weekEpoch) {
                AppGraph.prefs.update { it.copy(bossDefeatsCsv = BossReturn.recordDefeat(it.bossDefeatsCsv, boss.id, old.weekEpoch)) }
            }
        }
        return BossReturn.timesBeatenBefore(AppGraph.prefs.current().bossDefeatsCsv, boss.id, week)
    }

    /** Fresh row for the week, or the stored one scaled to the round model. Pure; used by the map too. */
    fun normalize(boss: Boss, week: Long, row: BossProgressEntity?): BossProgressEntity {
        val scaledMax = StatEffects.scaledMaxHp(boss)
        return when {
            row == null -> BossProgressEntity(boss.id, week, scaledMax, scaledMax)
            !row.defeated && row.maxHp < scaledMax && row.maxHp > 0 -> {
                // old 1-HP-per-session row: keep the same fraction of life
                val factor = scaledMax / row.maxHp
                row.copy(hp = (row.hp * factor).coerceIn(0, scaledMax), maxHp = scaledMax)
            }
            else -> row
        }
    }

    /** How [s] (with [sets] so far) matches the weakness of [boss]. */
    suspend fun gradeOf(boss: Boss, s: SessionEntity, sets: List<SetLogEntity>): WeakGrade =
        BossWeakness.grade(BossWeakness.forBoss(boss.id), BossFacts.collect(s, sets))

    /** Can a finished [s] hit [boss] at all (at least one ingredient of its weakness)? */
    suspend fun canHit(boss: Boss, s: SessionEntity, sets: List<SetLogEntity>): Boolean = gradeOf(boss, s, sets) != WeakGrade.NONE

    /** Branch of every completed set, in the order the sets were logged. */
    suspend fun branchesOf(sets: List<SetLogEntity>): List<Branch?> {
        val cache = HashMap<String, Branch?>()
        val out = ArrayList<Branch?>()
        for (st in sets.filter { it.completed }.sortedBy { it.id }) {
            val b = if (cache.containsKey(st.exerciseId)) cache[st.exerciseId]
            else AppGraph.db.exercises().byId(st.exerciseId)?.branch.also { cache[st.exerciseId] = it }
            out.add(b)
        }
        return out
    }

    /**
     * Applies a finished session to the boss of its week. Returns null when the boss is already down; a session
     * without any ingredient of the weakness returns a 0-damage result (grade NONE). Grants the defeat reward once.
     */
    suspend fun applySession(s: SessionEntity, sets: List<SetLogEntity>, stats: TreeModel.Stats): BossResult? {
        val (boss, progress) = forDay(s.dateEpochDay)
        if (progress.defeated) return null
        // "כל בוס נפגע משילוב אחר": the session (as saved now: DONE, real duration) against the boss's weakness
        val fresh = AppGraph.db.sessions().byId(s.id) ?: s
        val weakness = BossWeakness.forBoss(boss.id)
        val facts = BossFacts.collect(fresh, sets)
        val grade = BossWeakness.grade(weakness, facts)
        val returning = runCatching { returningTimes(boss, progress.weekEpoch) }.getOrDefault(0)
        val bands = BossLimits.bands(returning)
        if (grade == WeakGrade.NONE) {
            // no ingredient of the weakness: no damage, but the done screen still says what was missing
            if (progress != AppGraph.db.game().bossForWeekOnce(progress.weekEpoch)) AppGraph.db.game().upsertBoss(progress)
            val ph = BossLimits.phaseOf(progress.hp, progress.maxHp, bands)
            return BossResult(boss.id, boss.nameHe, 0, 0, StatEffects.rounds(stats), progress.hp, progress.hp, progress.maxHp, false,
                ph, ph, returning, grade, weakness.labelHe, bands = bands)
        }
        val (num, den) = BossWeakness.weeklyMult(grade)
        // "קרבות בוס בשלבים": the stat that decides the damage follows the boss's HP (BossPhases)
        val rawBattle = BossPhases.battle(branchesOf(sets), stats, progress.hp, progress.maxHp, sessionHasNoSets = sets.isEmpty(),
            multNum = num, multDen = den, bands = bands)
        // "מקצוע לשמביולוק": the warrior adds +1 damage to a gym session that hit
        val profile = AppGraph.prefs.current()
        val professionBonus = Professions.bossBonus(Professions.active(profile.professionId, profile.xp), s.type, rawBattle.damage)
            .coerceAtLeast(0)
        // BossLimits: one session clears one phase at most (half of it with half the weakness); the last HP needs
        // the finishing blow (every set done, or a record)
        val cap = BossLimits.capSession(
            progress.hp, progress.maxHp, bands, rawBattle.damage + professionBonus,
            full = grade == WeakGrade.FULL,
            finisher = BossLimits.finisher(facts.hasSets, facts.allSetsDone, facts.record, facts.minutes)
        )
        val battle = rawBattle.copy(
            damage = cap.damage,
            phaseAfter = BossLimits.phaseOf((progress.hp - cap.damage).coerceAtLeast(0), progress.maxHp, bands)
        )
        if (battle.damage <= 0) {
            if (progress != AppGraph.db.game().bossForWeekOnce(progress.weekEpoch)) AppGraph.db.game().upsertBoss(progress)
            return BossResult(boss.id, boss.nameHe, 0, 0, battle.rounds, progress.hp, progress.hp, progress.maxHp, false,
                battle.phaseBefore, battle.phaseAfter, returning, grade, weakness.labelHe,
                stoppedAtPhase = cap.stoppedAtPhase, needsFinisher = cap.needsFinisher, bands = bands)
        }
        val hp = (progress.hp - battle.damage).coerceAtLeast(0)
        val defeated = hp == 0
        AppGraph.db.game().upsertBoss(progress.copy(hp = hp, defeated = defeated))
        if (defeated) {
            // progress.defeated is false here (checked above), so this is a fresh defeat
            AppGraph.prefs.update {
                it.copy(
                    bossesDefeatedTotal = it.bossesDefeatedTotal + 1,
                    bossDefeatsCsv = BossReturn.recordDefeat(it.bossDefeatsCsv, boss.id, progress.weekEpoch)
                )
            }
            AppGraph.game.grant(200, 50, "boss:${boss.id}")
        }
        return BossResult(boss.id, boss.nameHe, battle.damage, battle.hits, battle.rounds, progress.hp, hp, progress.maxHp, defeated,
            battle.phaseBefore, battle.phaseAfter, returning, grade, weakness.labelHe,
            stoppedAtPhase = cap.stoppedAtPhase, needsFinisher = cap.needsFinisher, bands = bands)
    }

    /**
     * BossLimits: every missed day Sunday..Thursday of this week (no workout, already over) gives the weekly boss
     * back 10% of its HP, never past the top of its current phase. Each day is counted once (Prefs.bossHealDay).
     * Called when the app opens. Returns the HP healed.
     */
    suspend fun healMissedDays(today: Long = Days.today()): Int {
        val p = AppGraph.prefs.current()
        val from = maxOf(p.lastActiveDay + 1, p.bossHealDay + 1, Days.weekStartOf(today))
        if (p.bossHealDay != today - 1) AppGraph.prefs.update { it.copy(bossHealDay = maxOf(it.bossHealDay, today - 1)) }
        if (p.lastActiveDay == 0L || from >= today) return 0
        var missed = 0
        var d = from
        while (d < today) {
            if (!StreakRules.isFreeDay(d)) missed++
            d++
        }
        if (missed == 0) return 0
        val (boss, progress) = forDay(today)
        val stored = AppGraph.db.game().bossForWeekOnce(progress.weekEpoch) ?: return 0
        if (stored.defeated || progress.defeated || progress.hp >= progress.maxHp) return 0
        val bands = BossLimits.bands(runCatching { returningTimes(boss, progress.weekEpoch) }.getOrDefault(0))
        val hp = BossLimits.heal(progress.hp, progress.maxHp, bands, missed)
        if (hp <= progress.hp) return 0
        AppGraph.db.game().upsertBoss(progress.copy(hp = hp))
        return hp - progress.hp
    }
}
