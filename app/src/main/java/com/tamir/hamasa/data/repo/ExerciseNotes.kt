package com.tamir.hamasa.data.repo

import android.content.Context
import android.content.SharedPreferences
import com.tamir.hamasa.data.AppGraph
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

/**
 * Owner request 2026-12-06: his own note on an exercise, written during a workout ("המושב בחור 4",
 * "לא לנעול מרפקים") and shown on that exercise in every workout after it, until he changes or clears it.
 * One note per exercise id. SharedPreferences (no database column) + his cloud profile row.
 */
object ExerciseNotes {
    private const val PREFS = "exercise_notes"
    private const val K_ALL = "all"
    private const val CLOUD_KEY = "exerciseNotes"
    const val MAX_LEN = 300

    private val _notes = MutableStateFlow<Map<String, String>>(emptyMap())
    @Volatile private var loaded = false

    /** exerciseId -> note. */
    val notes: StateFlow<Map<String, String>>
        get() { ensureLoaded(); return _notes }

    private fun sp(): SharedPreferences? =
        runCatching { AppGraph.appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }.getOrNull()

    private fun decode(raw: String): Map<String, String> = runCatching {
        if (raw.isBlank()) return@runCatching emptyMap<String, String>()
        val o = JSONObject(raw)
        val m = LinkedHashMap<String, String>()
        for (k in o.keys()) {
            val v = o.optString(k, "").trim()
            if (v.isNotEmpty()) m[k] = v.take(MAX_LEN)
        }
        m
    }.getOrDefault(emptyMap())

    private fun encode(m: Map<String, String>): String {
        val o = JSONObject()
        for ((k, v) in m) o.put(k, v)
        return o.toString()
    }

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            _notes.value = decode(sp()?.getString(K_ALL, "") ?: "")
            loaded = true
        }
    }

    fun get(exerciseId: String): String? {
        ensureLoaded()
        return _notes.value[exerciseId]
    }

    /** Saves the note of [exerciseId]; a blank text clears it. */
    fun set(exerciseId: String, text: String) {
        if (exerciseId.isBlank()) return
        synchronized(this) {
            ensureLoaded()
            val clean = text.trim().take(MAX_LEN)
            val next = LinkedHashMap(_notes.value)
            if (clean.isEmpty()) next.remove(exerciseId) else next[exerciseId] = clean
            _notes.value = next
            runCatching { sp()?.edit()?.putString(K_ALL, encode(next))?.apply() }
        }
        runCatching { com.tamir.hamasa.data.cloud.CloudSync.pushSoon(AppGraph.appContext) }
    }

    // ---------------------------------------------------------------- cloud (his own profile row)

    fun putCloud(o: JSONObject) {
        ensureLoaded()
        o.put(CLOUD_KEY, encode(_notes.value))
    }

    /** Fresh-install restore: adds the notes missing locally, never replaces a local note. */
    fun restoreFromCloud(d: JSONObject) {
        val remote = decode(d.optString(CLOUD_KEY, ""))
        if (remote.isEmpty()) return
        synchronized(this) {
            ensureLoaded()
            val next = LinkedHashMap(_notes.value)
            for ((k, v) in remote) if (!next.containsKey(k)) next[k] = v
            if (next.size != _notes.value.size) {
                _notes.value = next
                runCatching { sp()?.edit()?.putString(K_ALL, encode(next))?.apply() }
            }
        }
    }

    /** Tests only. */
    internal fun resetForTests() {
        synchronized(this) {
            runCatching { sp()?.edit()?.clear()?.commit() }
            _notes.value = emptyMap()
            loaded = false
        }
    }
}
