package com.movekaki.posecam.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/**
 * Saves everything on the phone (SharedPreferences + JSON), so the app works offline.
 * Firebase upload is extra (see CloudSync).
 */
class Repository(context: Context) {
    private val prefs = context.getSharedPreferences("movekaki", Context.MODE_PRIVATE)

    // ---------- settings ----------
    fun loadSettings() = Settings(
        name = prefs.getString("name", "") ?: "",
        patientId = prefs.getString("patientId", "") ?: "",
        voiceOn = prefs.getBoolean("voiceOn", true),
        demoMode = prefs.getBoolean("demoMode", false),
        showTracking = prefs.getBoolean("showTracking", false),
    )

    fun saveSettings(s: Settings) = prefs.edit()
        .putString("name", s.name.trim())
        .putString("patientId", s.patientId.trim())
        .putBoolean("voiceOn", s.voiceOn)
        .putBoolean("demoMode", s.demoMode)
        .putBoolean("showTracking", s.showTracking)
        .apply()

    // ---------- pet ----------
    fun loadPet(): PetState {
        val j = prefs.getString("pet", null)?.let { JSONObject(it) } ?: return PetState()
        return PetState(
            name = j.optString("name", "Kaki"),
            fullness = j.optDouble("fullness", 70.0).toFloat(),
            happiness = j.optDouble("happiness", 70.0).toFloat(),
            xp = j.optInt("xp", 0),
            lastUpdated = j.optLong("lastUpdated", System.currentTimeMillis()),
        )
    }

    fun savePet(p: PetState) = prefs.edit().putString(
        "pet", JSONObject()
            .put("name", p.name).put("fullness", p.fullness.toDouble())
            .put("happiness", p.happiness.toDouble()).put("xp", p.xp)
            .put("lastUpdated", p.lastUpdated).toString()
    ).apply()

    // ---------- food bag ----------
    fun loadFood(): Map<FoodType, Int> {
        val j = prefs.getString("food", null)?.let { JSONObject(it) } ?: return emptyMap()
        return FoodType.entries.associateWith { j.optInt(it.name, 0) }.filterValues { it > 0 }
    }

    fun saveFood(food: Map<FoodType, Int>) {
        val j = JSONObject()
        food.forEach { (k, v) -> j.put(k.name, v) }
        prefs.edit().putString("food", j.toString()).apply()
    }

    // ---------- sessions ----------
    fun loadSessions(): List<SessionResult> {
        val arr = JSONArray(prefs.getString("sessions", "[]"))
        return (0 until arr.length()).mapNotNull { runCatching { sessionFromJson(arr.getJSONObject(it)) }.getOrNull() }
    }

    fun addSession(s: SessionResult): List<SessionResult> {
        val list = (loadSessions() + s).takeLast(200)
        val arr = JSONArray()
        list.forEach { arr.put(sessionToJson(it)) }
        prefs.edit().putString("sessions", arr.toString()).apply()
        return list
    }

    // ---------- physio plan (cached copy from Firebase) ----------
    fun loadPlan(): ExercisePlan {
        val j = prefs.getString("plan", null)?.let { JSONObject(it) } ?: return ExercisePlan()
        val reps = ExerciseType.entries.associateWith { j.optJSONObject("reps")?.optInt(it.name, it.defaultReps) ?: it.defaultReps }
        val enabledArr = j.optJSONArray("enabled")
        val enabled = if (enabledArr == null) ExerciseType.entries.toSet()
        else (0 until enabledArr.length()).mapNotNull { i -> ExerciseType.entries.find { it.name == enabledArr.getString(i) } }.toSet()
        return ExercisePlan(reps, enabled.ifEmpty { ExerciseType.entries.toSet() }, j.optString("note", ""))
    }

    fun savePlan(plan: ExercisePlan) {
        val reps = JSONObject()
        plan.reps.forEach { (k, v) -> reps.put(k.name, v) }
        val enabled = JSONArray()
        plan.enabled.forEach { enabled.put(it.name) }
        prefs.edit().putString(
            "plan", JSONObject().put("reps", reps).put("enabled", enabled).put("note", plan.physioNote).toString()
        ).apply()
    }

    companion object {
        fun sessionToJson(s: SessionResult): JSONObject {
            val food = JSONObject(); s.food.forEach { (k, v) -> food.put(k.name, v) }
            val mistakes = JSONObject(); s.mistakes.forEach { (k, v) -> mistakes.put(k, v) }
            return JSONObject()
                .put("exercise", s.exercise.name).put("exerciseTitle", s.exercise.title)
                .put("exerciseEmoji", s.exercise.emoji).put("timestamp", s.timestamp)
                .put("goodReps", s.goodReps).put("badReps", s.badReps)
                .put("consistency", s.consistency.toDouble()).put("durationSec", s.durationSec)
                .put("distanceM", s.distanceM).put("raceLengthM", s.raceLengthM)
                .put("finished", s.finished).put("beatRival", s.beatRival).put("stars", s.stars)
                .put("players", s.players).put("food", food).put("mistakes", mistakes)
        }

        fun sessionFromJson(j: JSONObject): SessionResult {
            val food = j.optJSONObject("food")
            val mistakes = j.optJSONObject("mistakes")
            return SessionResult(
                exercise = ExerciseType.fromSaved(
                    j.getString("exercise"), j.optString("exerciseTitle", "").ifBlank { null },
                    j.optString("exerciseEmoji", "").ifBlank { null },
                ),
                timestamp = j.getLong("timestamp"),
                goodReps = j.optInt("goodReps"), badReps = j.optInt("badReps"),
                consistency = j.optDouble("consistency", 0.0).toFloat(),
                durationSec = j.optInt("durationSec"), distanceM = j.optInt("distanceM"),
                raceLengthM = j.optInt("raceLengthM"), finished = j.optBoolean("finished"),
                beatRival = j.optBoolean("beatRival"), stars = j.optInt("stars"),
                food = FoodType.entries.associateWith { food?.optInt(it.name, 0) ?: 0 }.filterValues { it > 0 },
                players = j.optInt("players", 1),
                mistakes = mistakes?.keys()?.asSequence()?.associateWith { mistakes.optInt(it) } ?: emptyMap(),
            )
        }

        /** Day number (for streaks). */
        fun dayKey(ms: Long): Int {
            val c = Calendar.getInstance().apply { timeInMillis = ms }
            return c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR)
        }

        /** How many days in a row (ending today or yesterday) the patient exercised. */
        fun streak(sessions: List<SessionResult>, now: Long): Int {
            val days = sessions.map { dayKey(it.timestamp) }.toSet()
            val c = Calendar.getInstance().apply { timeInMillis = now }
            if (dayKey(c.timeInMillis) !in days) c.add(Calendar.DAY_OF_YEAR, -1)
            var count = 0
            while (dayKey(c.timeInMillis) in days) {
                count++
                c.add(Calendar.DAY_OF_YEAR, -1)
            }
            return count
        }
    }
}