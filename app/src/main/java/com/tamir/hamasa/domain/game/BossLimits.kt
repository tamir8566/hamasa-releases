package com.tamir.hamasa.domain.game

/**
 * Owner request 2026-12-03 ("בוס נופל באימון אחד"): a weekly boss should take about three good sessions.
 *
 *  1. One session, one phase. The HP bar is cut into phases (3; a returning boss has 4). A session can bring the
 *     boss down to the floor of its current phase and no further, whatever its raw damage. The full weakness can
 *     clear a whole phase in one session, half the weakness half a phase. So: three full sessions, or a mix.
 *  2. The boss heals. Every missed day Sunday..Thursday of the boss's week gives it back 10% of its HP, never past
 *     the top of the phase it is in (a cleared phase stays cleared). Friday and Saturday are rest (StreakRules).
 *  3. The finishing blow. The last point of HP falls only to a session with every set completed or a record
 *     (a session without sets: 20 minutes or more). Otherwise the boss stays at 1 HP and waits.
 *
 * Pure logic. Phase index 0 is the first (full HP) phase.
 */
object BossLimits {
    const val HEAL_PERCENT = 10
    const val FINISH_MINUTES = 20

    /** Done screen: the session reached the end of the phase. */
    const val STOPPED_HE = "השלב נגמר כאן. אימון אחד, שלב אחד. הבא בתור מחכה לאימון הבא."

    /** Done screen and bar: the boss hangs on at 1 HP. */
    const val FINISHER_HE = "נשארה לו נקודה אחת. הוא נאחז בה בשתי ידיים. מכת הסיום: אימון שבו כל הסטים הושלמו, או שיא."

    fun bands(returningTimes: Int): Int = if (returningTimes > 0) 4 else 3

    /** Phase index of [hp]: 0 while above the first cut, bands - 1 in the last phase. */
    fun bandIndex(hp: Int, maxHp: Int, bands: Int): Int {
        if (maxHp <= 0 || bands <= 1) return 0
        val h = hp.coerceIn(0, maxHp)
        // the number of cuts at or above hp; hp exactly on a cut belongs to the phase below it
        var idx = 0
        while (idx < bands - 1 && h <= bandFloor(idx, maxHp, bands)) idx++
        return idx
    }

    /** Lowest HP of phase [idx] that still belongs to the phase above it; reaching it enters the next phase. */
    fun bandFloor(idx: Int, maxHp: Int, bands: Int): Int =
        if (idx >= bands - 1) 0 else maxHp * (bands - 1 - idx) / bands

    /** Highest HP inside phase [idx]. */
    fun bandTop(idx: Int, maxHp: Int, bands: Int): Int = if (idx <= 0) maxHp else bandFloor(idx - 1, maxHp, bands)

    /** The damage rule of phase [idx] (a fourth phase keeps the stability rule). */
    fun phaseOf(hp: Int, maxHp: Int, bands: Int): BossPhase = when (bandIndex(hp, maxHp, bands)) {
        0 -> BossPhase.STRENGTH
        1 -> BossPhase.ENDURANCE
        else -> BossPhase.STABILITY
    }

    /** "שלב 2 מתוך 3" */
    fun stepHe(hp: Int, maxHp: Int, bands: Int): String = "שלב ${bandIndex(hp, maxHp, bands) + 1} מתוך $bands"

    data class Capped(
        val damage: Int,
        /** The session had more in it but stopped at the end of the phase. */
        val stoppedAtPhase: Boolean,
        /** The boss is left at 1 HP for want of a finishing blow. */
        val needsFinisher: Boolean
    )

    /**
     * Caps the [raw] damage of one session that started at [startHp]: down to the floor of the current phase at
     * most; half the weakness ([full] false) clears at most half a phase; the last HP needs [finisher].
     */
    fun capSession(startHp: Int, maxHp: Int, bands: Int, raw: Int, full: Boolean, finisher: Boolean): Capped {
        if (raw <= 0 || startHp <= 0) return Capped(0, false, false)
        val idx = bandIndex(startHp, maxHp, bands)
        val floor = bandFloor(idx, maxHp, bands)
        val size = (bandTop(idx, maxHp, bands) - floor).coerceAtLeast(1)
        val gradeCap = if (full) size else (size + 1) / 2
        val toFloor = startHp - floor
        var d = minOf(raw, toFloor, gradeCap)
        var needs = false
        if (startHp - d <= 0 && !finisher) {
            d = startHp - 1
            needs = true
        }
        d = d.coerceAtLeast(0)
        val stopped = !needs && d < raw && d == toFloor && floor > 0
        return Capped(d, stopped, needs)
    }

    /** Any other hit (a photographed meal): never past the phase floor, never the finishing blow. */
    fun capOther(startHp: Int, maxHp: Int, bands: Int, raw: Int): Int {
        if (raw <= 0 || startHp <= 1) return 0
        val floor = bandFloor(bandIndex(startHp, maxHp, bands), maxHp, bands)
        return minOf(raw, startHp - floor, startHp - 1).coerceAtLeast(0)
    }

    /** Whether a session can deal the finishing blow. */
    fun finisher(hasSets: Boolean, allSetsDone: Boolean, record: Boolean, minutes: Int): Boolean =
        record || (hasSets && allSetsDone) || (!hasSets && minutes >= FINISH_MINUTES)

    /** HP after [missedDays] missed days: +10% of max per day, never above the top of the current phase. */
    fun heal(hp: Int, maxHp: Int, bands: Int, missedDays: Int): Int {
        if (missedDays <= 0 || hp <= 0 || hp >= maxHp) return hp
        val per = (maxHp * HEAL_PERCENT + 99) / 100
        val top = bandTop(bandIndex(hp, maxHp, bands), maxHp, bands)
        return minOf(hp + per * missedDays, top).coerceAtLeast(hp)
    }
}
