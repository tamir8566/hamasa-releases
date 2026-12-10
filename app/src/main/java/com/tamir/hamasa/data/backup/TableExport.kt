package com.tamir.hamasa.data.backup

import com.tamir.hamasa.data.AppGraph
import com.tamir.hamasa.data.db.SessionStatus
import com.tamir.hamasa.data.db.SessionType
import com.tamir.hamasa.data.food.FoodBaseStore
import com.tamir.hamasa.data.repo.ExerciseNotes
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Owner request 2026-12-08: "כל מה שהזנתי" as tables he can open in Excel or Google Sheets.
 * One ZIP with a CSV per subject (UTF-8 with a BOM, so Excel shows the Hebrew) and the full JSON backup
 * (the file the import reads) beside them. Read-only: nothing on the phone changes.
 */
object TableExport {

    private val dateFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.US)
    private val timeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

    /** One CSV table: the header row and the rows. Pure, for tests. */
    class Table(val header: List<String>, val rows: List<List<Any?>>) {
        fun csv(): String {
            val sb = StringBuilder("﻿")
            sb.append(header.joinToString(",") { cell(it) }).append("\r\n")
            for (r in rows) sb.append(r.joinToString(",") { cell(it) }).append("\r\n")
            return sb.toString()
        }
    }

    /** A CSV cell: quoted when it holds a comma, a quote or a line break; numbers without trailing zeros. */
    fun cell(v: Any?): String {
        val s = when (v) {
            null -> ""
            is Float -> num(v.toDouble())
            is Double -> num(v)
            is Boolean -> if (v) "כן" else "לא"
            else -> v.toString()
        }
        return if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
    }

    private fun num(d: Double): String =
        if (d == Math.floor(d) && !d.isInfinite() && kotlin.math.abs(d) < 1e12) d.toLong().toString()
        else String.format(Locale.US, "%.1f", d)

    fun date(epochDay: Long): String = runCatching { LocalDate.ofEpochDay(epochDay).format(dateFmt) }.getOrDefault("")

    private fun time(millis: Long?): String =
        if (millis == null || millis <= 0L) "" else runCatching {
            Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalTime().format(timeFmt)
        }.getOrDefault("")

    fun typeHe(t: SessionType): String = when (t) {
        SessionType.GYM -> "מכון"
        SessionType.YOGA -> "יוגה"
        SessionType.WALK -> "הליכה"
        SessionType.MINI -> "אימון קצר"
        SessionType.RUN -> "ריצה"
    }

    /** All the tables, file name -> table. */
    suspend fun tables(): LinkedHashMap<String, Table> {
        val db = AppGraph.db
        val names = runCatching { db.exercises().allOnce().associate { it.id to it.nameHe } }.getOrDefault(emptyMap())
        val sessions = db.sessions().doneSessionsOnce().filter { it.status == SessionStatus.DONE }.sortedWith(compareBy({ it.dateEpochDay }, { it.id }))
        val allSets = db.sessions().allSetsOnce().groupBy { it.sessionId }
        val out = LinkedHashMap<String, Table>()

        out["אימונים.csv"] = Table(
            listOf("תאריך", "התחלה", "סוג", "דקות", "סטים שהושלמו", "ק\"ג שהורמו", "שיאים", "דירוג", "שעות שינה", "יעד יומי", "נקודות ניסיון", "זהב", "הערות"),
            sessions.map { s ->
                val sets = allSets[s.id].orEmpty().filter { it.completed }
                val kg = sets.filter { it.weight > 0f && it.reps > 0 }.sumOf { it.weight.toDouble() * it.reps }
                listOf(date(s.dateEpochDay), time(s.startedAtMillis), typeHe(s.type), Math.round(s.durationSec / 60.0), sets.size, kg,
                    sets.count { it.isPr }, s.rating.takeIf { it > 0 }, s.sleepHours, s.dailyGoal, s.xpEarned, s.goldEarned, s.notes)
            }
        )

        out["סטים.csv"] = Table(
            listOf("תאריך", "תרגיל", "סט", "חזרות", "משקל", "יעד חזרות", "יעד משקל", "הושלם", "שיא"),
            sessions.flatMap { s ->
                allSets[s.id].orEmpty().sortedWith(compareBy({ it.id })).map { st ->
                    listOf(date(s.dateEpochDay), names[st.exerciseId] ?: st.exerciseId, st.setIndex + 1, st.reps, st.weight,
                        st.targetReps, st.targetWeight, st.completed, st.isPr)
                }
            }
        )

        out["שקילות.csv"] = Table(
            listOf("תאריך", "משקל"),
            db.weights().allOnce().map { listOf(date(it.dateEpochDay), it.kg) }
        )

        val meals = db.meals().allOnce().sortedWith(compareBy({ it.dateEpochDay }, { it.atMillis }))
        out["ארוחות.csv"] = Table(
            listOf("תאריך", "שעה", "תיאור", "קלוריות", "חלבון", "פחמימות", "שומן", "איך נרשמה"),
            meals.map { m ->
                listOf(date(m.dateEpochDay), time(m.atMillis), m.description, m.kcal, m.proteinG, m.carbsG, m.fatG,
                    if (m.source == "photo") "צילום" else "כתיבה")
            }
        )

        out["פריטים בארוחות.csv"] = Table(
            listOf("תאריך", "שעה", "ארוחה", "פריט", "גרם", "קלוריות", "חלבון", "פחמימות", "שומן"),
            meals.flatMap { m ->
                val arr = runCatching { if (m.itemsJson.isBlank()) JSONArray() else JSONArray(m.itemsJson) }.getOrDefault(JSONArray())
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    listOf(date(m.dateEpochDay), time(m.atMillis), m.description, o.optString("name_he"), o.optInt("grams"),
                        o.optInt("kcal"), o.optDouble("protein_g", 0.0), o.optDouble("carbs_g", 0.0), o.optDouble("fat_g", 0.0))
                }
            }
        )

        val nights = runCatching { com.tamir.hamasa.data.repo.MonthlyStats.sleepNights() }.getOrDefault(emptyMap())
        out["שינה.csv"] = Table(
            listOf("בוקר", "שעות שינה"),
            nights.toSortedMap().map { (d, m) -> listOf(date(d), Math.round(m / 6.0) / 10.0) }
        )
        out["שינה לפי חודש.csv"] = Table(
            listOf("חודש", "ממוצע שעות", "לילות"),
            com.tamir.hamasa.domain.sleep.SleepStats.months(nights).reversed().map {
                listOf("${it.month.monthValue}/${it.month.year}", Math.round(it.avgMinutes / 6.0) / 10.0, it.nights)
            }
        )

        out["מדידות.csv"] = Table(
            listOf("תאריך", "מותניים", "חזה", "זרוע", "ירך", "אגן"),
            db.progress().measurementsOnce().sortedBy { it.dateEpochDay }.map {
                listOf(date(it.dateEpochDay), it.waistCm, it.chestCm, it.armCm, it.thighCm, it.hipsCm)
            }
        )

        out["המאכלים שלי.csv"] = Table(
            listOf("מאכל", "קלוריות ל-100 גרם", "חלבון ל-100 גרם", "פחמימות ל-100 גרם", "שומן ל-100 גרם", "מנה רגילה בגרם", "לפי יחידה", "שמות נוספים"),
            FoodBaseStore.user.value.map {
                listOf(it.nameHe, it.kcal100, it.protein100, it.carbs100, it.fat100, it.portionG, it.perUnit, it.aliases.joinToString(" / "))
            }
        )

        out["הערות על תרגילים.csv"] = Table(
            listOf("תרגיל", "הערה"),
            ExerciseNotes.notes.value.map { (id, note) -> listOf(names[id] ?: id, note) }
        )

        out["תרגילים שהוספתי.csv"] = Table(
            listOf("תרגיל", "ציוד", "תיאור"),
            db.exercises().customsOnce().map { listOf(it.nameHe, it.equipment, it.description) }
        )

        val p = AppGraph.prefs.current()
        out["פרופיל.csv"] = Table(
            listOf("שדה", "ערך"),
            listOf(
                listOf("שם", p.playerName),
                listOf("גובה", p.heightCm),
                listOf("משקל התחלתי", p.startWeightKg),
                listOf("משקל יעד", p.goalWeightKg),
                listOf("יעד קלוריות", p.kcalGoal),
                listOf("נקודות ניסיון", p.xp),
                listOf("זהב", p.gold),
                listOf("רצף", p.streak),
                listOf("רצף שיא", p.bestStreak),
                listOf("מגני רצף", p.shields),
                listOf("ק\"ג שהורמו בסך הכול", p.lifetimeKg),
                listOf("תאריך הייצוא", date(java.time.LocalDate.now().toEpochDay()))
            )
        )
        return out
    }

    /** The ZIP: every table plus the full JSON backup ("גיבוי מלא.json", the file the import reads). */
    suspend fun buildZip(): ByteArray {
        val tables = tables()
        val json = DataBackup.buildExportJson()
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            for ((name, t) in tables) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(t.csv().toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            zip.putNextEntry(ZipEntry("גיבוי מלא.json"))
            zip.write(json.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        return bytes.toByteArray()
    }
}
