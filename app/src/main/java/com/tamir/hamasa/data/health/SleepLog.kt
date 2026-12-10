package com.tamir.hamasa.data.health

import android.content.Context
import android.content.SharedPreferences
import com.tamir.hamasa.data.AppGraph
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

/**
 * Owner request 2026-12-10: his sleep, night by night, kept for good (WatchStore keeps only ~40 days), for the
 * monthly average. Keyed by the day he woke up; value = minutes asleep.
 *  - the watch nights (WatchStore.putSleep) land here too, except on a night he set by hand;
 *  - his own slider value (WatchSleep.setManual) wins for that night;
 *  - on first use, the old nights are filled from the watch store and from the sleep saved with each workout.
 * SharedPreferences "sleep_log" + his cloud profile row.
 */
object SleepLog {
    private const val PREFS = "sleep_log"
    private const val K_NIGHTS = "nights"
    private const val K_MANUAL = "manual"
    private const val K_BACKFILLED = "backfilled"
    private const val CLOUD_KEY = "sleepLog"

    private val _nights = MutableStateFlow<Map<Long, Int>>(emptyMap())
    @Volatile private var manual: Set<Long> = emptySet()
    @Volatile private var loaded = false

    /** wake-up day -> minutes asleep. */
    val nights: StateFlow<Map<Long, Int>>
        get() { ensureLoaded(); return _nights }

    fun current(): Map<Long, Int> { ensureLoaded(); return _nights.value }

    private fun sp(): SharedPreferences? =
        runCatching { AppGraph.appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }.getOrNull()

    private fun decode(raw: String?): Map<Long, Int> = runCatching {
        if (raw.isNullOrBlank()) return@runCatching emptyMap<Long, Int>()
        val o = JSONObject(raw)
        val m = HashMap<Long, Int>()
        for (k in o.keys()) {
            val d = k.toLongOrNull() ?: continue
            val v = o.optInt(k, 0)
            if (v in 1..(16 * 60)) m[d] = v
        }
        m
    }.getOrDefault(emptyMap())

    private fun encode(m: Map<Long, Int>): String {
        val o = JSONObject()
        for ((k, v) in m.toSortedMap()) o.put(k.toString(), v)
        return o.toString()
    }

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val s = sp()
            _nights.value = decode(s?.getString(K_NIGHTS, null))
            manual = s?.getString(K_MANUAL, "").orEmpty().split(",").mapNotNull { it.trim().toLongOrNull() }.toSet()
            loaded = true
        }
    }

    private fun save() {
        runCatching {
            sp()?.edit()?.putString(K_NIGHTS, encode(_nights.value))?.putString(K_MANUAL, manual.joinToString(","))?.apply()
        }
    }

    /** Watch nights: added or replaced, except nights he set by hand. */
    fun putWatch(nightsIn: Map<Long, Int>) {
        if (nightsIn.isEmpty()) return
        synchronized(this) {
            ensureLoaded()
            val next = HashMap(_nights.value)
            var changed = false
            for ((d, m) in nightsIn) {
                if (m <= 0 || d in manual) continue
                if (next[d] != m) { next[d] = m; changed = true }
            }
            if (!changed) return
            _nights.value = next
            save()
        }
    }

    /** His own value for the night that ended on the morning of [day] (the slider). */
    fun putManual(day: Long, minutes: Int) {
        if (minutes <= 0) return
        synchronized(this) {
            ensureLoaded()
            _nights.value = HashMap(_nights.value).apply { put(day, minutes) }
            manual = manual + day
            save()
        }
    }

    /**
     * Once: fills the nights from before this log existed: the watch store (last ~40 days) and the sleep saved
     * with each finished workout ([fromSessions], day -> hours). Never replaces a night already in the log.
     */
    fun backfillOnce(fromSessions: Map<Long, Float>) {
        synchronized(this) {
            ensureLoaded()
            val s = sp() ?: return
            if (s.getBoolean(K_BACKFILLED, false)) return
            val next = HashMap(_nights.value)
            for ((d, h) in fromSessions) if (h > 0f && !next.containsKey(d)) next[d] = Math.round(h * 60f)
            runCatching { for ((d, m) in WatchStore.current().sleep) if (m > 0) next[d] = m }
            _nights.value = next
            runCatching { s.edit().putString(K_NIGHTS, encode(next)).putString(K_MANUAL, manual.joinToString(",")).putBoolean(K_BACKFILLED, true).apply() }
        }
    }

    // ---------------------------------------------------------------- cloud

    fun putCloud(o: JSONObject) {
        ensureLoaded()
        o.put(CLOUD_KEY, encode(_nights.value))
    }

    /** Fresh-install restore: adds the nights missing locally. */
    fun restoreFromCloud(d: JSONObject) {
        val remote = decode(d.optString(CLOUD_KEY, ""))
        if (remote.isEmpty()) return
        synchronized(this) {
            ensureLoaded()
            val next = HashMap(_nights.value)
            var changed = false
            for ((k, v) in remote) if (!next.containsKey(k)) { next[k] = v; changed = true }
            if (changed) { _nights.value = next; save() }
        }
    }

    /** Tests only; [backfilled] true = the one-time fill counts as done (only the nights a test adds count). */
    internal fun resetForTests(backfilled: Boolean = false) {
        synchronized(this) {
            runCatching { sp()?.edit()?.clear()?.putBoolean(K_BACKFILLED, backfilled)?.commit() }
            _nights.value = emptyMap()
            manual = emptySet()
            loaded = false
        }
    }
}
