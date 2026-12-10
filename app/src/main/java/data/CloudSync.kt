package com.movekaki.posecam.data

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.firestore
import com.movekaki.posecam.RehabState
import com.movekaki.posecam.SessionRepository

/**
 * Connects the game to our shared Firestore database (see DATABASE.md).
 *
 *  - uploadSession: saves the race as one document in patients/{id}/sessions, with the
 *    session score out of 100, using SessionRepository (same format as before), plus a
 *    "game" map with the race details. Also updates dailySummary.
 *  - updatePatient: stores Kaki the otter and the streak on patients/{id}.
 *  - fetchPlan: reads the physio's assignments (target reps, active) and physioNote.
 *
 * Firebase is set up by google-services.json in the app folder.
 * For now the patient is always SessionRepository.PATIENT_ID ("test_patient").
 */
class CloudSync {
    companion object {
        private const val TAG = "CloudSync"
    }

    private val patientRef get() =
        Firebase.firestore.collection("patients").document(SessionRepository.PATIENT_ID)

    /**
     * [rehab] is the rep counter's state at the end of the race. [targetAngle] is the angle
     * that counts as a full rep. [targetReps] is the goal for this race.
     * [onDone] gets the session score and today's average (both out of 100) and a null error,
     * or an error message if saving failed.
     */
    fun uploadSession(
        s: SessionResult,
        rehab: RehabState,
        targetAngle: Float,
        targetReps: Int,
        assignmentId: String?,
        onDone: (sessionScore: Int?, todayAverage: Int?, error: String?) -> Unit = { _, _, _ -> },
    ) {
        val state = rehab.copy(
            targetReps = targetReps,
            setComplete = s.finished,
            startedAtMillis = rehab.startedAtMillis ?: s.timestamp,
        )
        val game = mapOf(
            "goodReps" to s.goodReps,
            "badReps" to s.badReps,
            "rhythm" to Math.round(s.consistency * 100),   // 0..100
            "durationSec" to s.durationSec,
            "distanceM" to s.distanceM,
            "raceLengthM" to s.raceLengthM,
            "finished" to s.finished,
            "beatRival" to s.beatRival,
            "stars" to s.stars,                             // 1..3
            "players" to s.players,
            "food" to s.food.mapKeys { it.key.name },
            "mistakes" to s.mistakes,
        )
        val score = com.movekaki.posecam.sessionScore(state, targetAngle).total
        try {
            SessionRepository.save(s.exercise, assignmentId, state, targetAngle, mapOf("game" to game)) { error, todayAverage ->
                if (error != null) onDone(null, null, error) else onDone(score, todayAverage, null)
            }
        } catch (e: Exception) {
            Log.e(TAG, "uploadSession failed", e)
            onDone(null, null, e.message ?: e.javaClass.simpleName)
        }
    }

    fun updatePatient(name: String, pet: PetState, streak: Int) {
        val data = hashMapOf<String, Any>(
            "lastActive" to System.currentTimeMillis(),
            "streak" to streak,
            "pet" to mapOf(
                "name" to pet.name,
                "level" to pet.level,
                "fullness" to pet.fullness.toInt(),     // 0..100
                "happiness" to pet.happiness.toInt(),   // 0..100
            ),
        )
        if (name.isNotBlank()) data["name"] = name
        patientRef.set(data, SetOptions.merge())
            .addOnFailureListener { Log.e(TAG, "updatePatient failed", it) }
    }

    /** Reads the physio's plan. [onResult] gets the plan and the assignment id of each exercise. */
    fun fetchPlan(onResult: (ExercisePlan, Map<ExerciseType, String>) -> Unit) {
        patientRef.collection("assignments").get()
            .addOnSuccessListener { snap ->
                val reps = mutableMapOf<ExerciseType, Int>()
                val ids = mutableMapOf<ExerciseType, String>()
                val inactive = mutableSetOf<ExerciseType>()
                for (doc in snap.documents) {
                    val type = ExerciseType.entries.find { it.dbId == doc.getString("exerciseId") } ?: continue
                    if (doc.getBoolean("active") == false) { inactive += type; continue }
                    doc.getLong("targetReps")?.let { reps[type] = it.toInt() }
                    ids[type] = doc.id
                }
                patientRef.get().addOnCompleteListener { t ->
                    val note = if (t.isSuccessful) t.result?.getString("physioNote") ?: "" else ""
                    val enabled = ExerciseType.entries.filter { it !in inactive || it in ids }.toSet()
                    onResult(
                        ExercisePlan(
                            reps = ExerciseType.entries.associateWith { reps[it] ?: it.defaultReps },
                            enabled = enabled.ifEmpty { ExerciseType.entries.toSet() },
                            physioNote = note,
                        ),
                        ids,
                    )
                }
            }
            .addOnFailureListener { Log.e(TAG, "fetchPlan failed", it) }
    }
}