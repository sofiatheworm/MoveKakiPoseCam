package com.movekaki.posecam

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.firestore
import com.google.firebase.firestore.FieldValue
import java.time.LocalDate
import java.util.Date

/**
 * Saves finished exercise sets to Cloud Firestore.
 *
 * Structure:
 *   patients/{patientId}                      name of the patient
 *   patients/{patientId}/assignments/{id}     exercises the physio assigned (read by the app)
 *   patients/{patientId}/sessions/{sessionId} one document per set (see save() for the fields)
 *   patients/{patientId}/dailySummary/{date}  totals per day, for frequency and trends
 *
 * For now every phone saves under one fixed test patient. When sign-in is added,
 * replace PATIENT_ID with the signed-in patient's ID.
 */
object SessionRepository {
    const val PATIENT_ID = "test_patient"
    private const val TAG = "SessionRepository"

    /**
     * Finds the physio's active assignment for [exercise] and gives back its id and target reps,
     * or nulls if there is none (or no internet).
     */
    fun loadAssignment(exercise: Exercise, onLoaded: (assignmentId: String?, targetReps: Int?) -> Unit) {
        Firebase.firestore.collection("patients").document(PATIENT_ID).collection("assignments")
            .whereEqualTo("exerciseId", exerciseId(exercise))
            .whereEqualTo("active", true)
            .limit(1)
            .get()
            .addOnSuccessListener { result ->
                val doc = result.documents.firstOrNull()
                onLoaded(doc?.id, doc?.getLong("targetReps")?.toInt())
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "Loading assignment failed", e)
                onLoaded(null, null)
            }
    }

    /**
     * Saves one set. [onDone] runs on the main thread with null on success,
     * or an error message if saving failed. On success it also gives today's
     * average score (out of 100) over all sets saved today.
     */
    fun save(
        exercise: Exercise,
        assignmentId: String?,
        state: RehabState,
        targetAngle: Float,
        onDone: (error: String?, todayAverage: Int?) -> Unit,
    ) {
        val db = Firebase.firestore
        val patientRef = db.collection("patients").document(PATIENT_ID)
        val score = sessionScore(state, targetAngle)
        val now = System.currentTimeMillis()

        // Make sure the patient document exists, so the website can list patients.
        patientRef.set(mapOf("name" to "Test Patient"), SetOptions.merge())

        val session = hashMapOf(
            "exercise" to exerciseId(exercise),
            "assignmentId" to assignmentId,
            "startedAt" to Timestamp(Date(state.startedAtMillis ?: now)),
            "endedAt" to Timestamp(Date(now)),
            "reps" to state.reps,
            "targetReps" to state.targetReps,
            "completed" to state.setComplete,
            "averageAccuracy" to (state.averageAccuracy ?: 0),
            "repAccuracies" to state.repAccuracies,
            "maxAngle" to state.maxAngle,
            "targetAngle" to targetAngle.toInt(),
            "score" to score.total,
            "scoreBreakdown" to mapOf(
                "form" to score.form,
                "reps" to score.reps,
                "range" to score.range,
            ),
            "reviewedByPhysio" to false,
        )

        patientRef.collection("sessions").add(session)
            .addOnSuccessListener {
                Log.d(TAG, "Saved session ${it.id} with score ${score.total}")
                updateDailySummary(exercise, state, score.total) { average ->
                    onDone(null, average)
                }
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "Saving session failed", e)
                onDone(e.message ?: "Unknown error", null)
            }
    }

    /**
     * Adds this set to today's totals and updates today's averages (out of 100).
     * Uses a transaction so two sets saved at once can't overwrite each other.
     */
    private fun updateDailySummary(
        exercise: Exercise,
        state: RehabState,
        score: Int,
        onDone: (todayAverage: Int?) -> Unit,
    ) {
        val today = LocalDate.now().toString() // e.g. 2026-12-10
        val db = Firebase.firestore
        val ref = db.collection("patients").document(PATIENT_ID)
            .collection("dailySummary").document(today)
        db.runTransaction { tx ->
            val old = tx.get(ref)
            val sessions = (old.getLong("sessionsCompleted") ?: 0L) + 1
            val totalReps = (old.getLong("totalReps") ?: 0L) + state.reps
            val scoreTotal = (old.getLong("scoreTotal") ?: 0L) + score
            val accuracyTotal = (old.getLong("accuracyTotal") ?: 0L) + (state.averageAccuracy ?: 0)
            val averageScore = Math.round(scoreTotal.toDouble() / sessions).toInt()
            tx.set(
                ref,
                mapOf(
                    "date" to today,
                    "sessionsCompleted" to sessions,
                    "totalReps" to totalReps,
                    // The two totals are only used to work out the averages. Don't display them.
                    "scoreTotal" to scoreTotal,
                    "accuracyTotal" to accuracyTotal,
                    "averageScore" to averageScore,                                                // out of 100
                    "averageAccuracy" to Math.round(accuracyTotal.toDouble() / sessions).toInt(), // out of 100
                    "exercises" to FieldValue.arrayUnion(exerciseId(exercise)),
                ),
                SetOptions.merge(),
            )
            averageScore
        }
            .addOnSuccessListener { average -> onDone(average) }
            .addOnFailureListener { e ->
                Log.e(TAG, "Updating daily summary failed", e)
                onDone(null)
            }
    }

    /** The exercise name stored in the database. The website uses the same names. */
    fun exerciseId(exercise: Exercise): String = when (exercise) {
        Exercise.SHOULDER_RAISE -> "shoulder_raise"
        Exercise.KNEE_ANGLES -> "knee_angles"
        Exercise.BALANCE -> "balance_one_leg"
    }
}