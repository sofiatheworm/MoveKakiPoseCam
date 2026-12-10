package com.movekaki.posecam.data

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.firestore.ListenerRegistration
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
 *  - listenToPlan: follows the physio's assignments and exercises live (reps, angles,
 *    hold time, this patient's angle override) and physioNote.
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
        angles: AngleStats = AngleStats(),
        pointsPerRep: Int = 10,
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
        // Also saved in the shape the website team asked for (same numbers, their field names).
        val summary = mapOf(
            "totalReps" to s.totalReps,
            "correctReps" to s.goodReps,
            "accuracy" to (if (s.totalReps == 0) 0 else s.goodReps * 100 / s.totalReps),   // 0..100
            "durationSec" to s.durationSec,
            "avgAngle" to Math.round(angles.avg * 10) / 10.0,
            "minAngle" to angles.min,
            "corrections" to s.badReps,
            "multiplayer" to (s.players > 1),
            "partnerCount" to (s.players - 1),
            "points" to s.goodReps * pointsPerRep,
        )
        val score = com.movekaki.posecam.sessionScore(state, targetAngle).total
        try {
            SessionRepository.save(s.exercise, assignmentId, state, targetAngle, summary + mapOf("game" to game)) { error, todayAverage ->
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

    // ---------------------------------------------------------------------------------
    // The physio's plan, updated live
    // ---------------------------------------------------------------------------------

    private val listeners = mutableListOf<ListenerRegistration>()

    /**
     * Listens to this patient's active assignments, the exercise catalogue and the patient
     * document (for physioNote). [onResult] runs every time the physio adds, changes or
     * removes an assignment, or edits an exercise, usually within a second.
     *
     * Firestore keeps a copy on the phone, so this also works offline with the last plan.
     */
    fun listenToPlan(onResult: (ExercisePlan) -> Unit) {
        stopListening()
        val db = Firebase.firestore
        var assignments: List<Assignment>? = null
        var exercises: Map<String, Exercise>? = null
        var note = ""

        fun publish() {
            val list = assignments ?: return
            val catalogue = exercises ?: return
            onResult(buildPlan(list, catalogue, note))
        }

        listeners += patientRef.addSnapshotListener { snap, err ->
            if (err != null) { Log.e(TAG, "patient listener failed", err); return@addSnapshotListener }
            note = snap?.getString("physioNote") ?: ""
            publish()
        }
        listeners += patientRef.collection("assignments").whereEqualTo("active", true)
            .addSnapshotListener { snap, err ->
                if (err != null || snap == null) { Log.e(TAG, "assignments listener failed", err); return@addSnapshotListener }
                assignments = snap.documents.mapNotNull { d ->
                    try { d.toObject(Assignment::class.java)?.copy(id = d.id) } catch (e: Exception) {
                        Log.e(TAG, "assignment ${d.id} has a field of the wrong type", e); null
                    }
                }
                publish()
            }
        listeners += db.collection("exercises").addSnapshotListener { snap, err ->
            if (err != null || snap == null) { Log.e(TAG, "exercises listener failed", err); return@addSnapshotListener }
            exercises = snap.documents.mapNotNull { d ->
                try { d.toObject(Exercise::class.java)?.copy(id = d.id) } catch (e: Exception) {
                    Log.e(TAG, "exercise ${d.id} has a field of the wrong type", e); null
                }
            }.associateBy { it.id }
            publish()
        }
    }

    fun stopListening() {
        listeners.forEach { it.remove() }
        listeners.clear()
    }

    /**
     * Turns the assignments into the plan the app uses.
     *  - Our two built-in exercises are always listed (greyed out if not assigned). If nothing at
     *    all is assigned yet, both stay available so the app can be tested.
     *  - Every other assigned exercise is listed after them if the app can check it
     *    (Exercise.playable: it has a usable angle rule). GeneralAnalyzer checks those.
     */
    private fun buildPlan(list: List<Assignment>, catalogue: Map<String, Exercise>, note: String): ExercisePlan {
        val custom = list.mapNotNull { a ->
            val doc = catalogue[a.exerciseId] ?: return@mapNotNull null
            if (ExerciseType.entries.any { it.dbId == doc.id } || !doc.playable) return@mapNotNull null
            ExerciseType.fromDatabase(doc)
        }.distinct()
        val all = ExerciseType.entries + custom
        val byType = all.associateWith { t -> list.firstOrNull { it.exerciseId == t.dbId } }
        val assigned = byType.filterValues { it != null }.keys
        return ExercisePlan(
            reps = all.associateWith { t ->
                byType[t]?.targetReps?.takeIf { it > 0 } ?: t.defaultReps
            },
            enabled = assigned.ifEmpty { ExerciseType.entries.toSet() },
            physioNote = note,
            exercises = all,
            documents = all.mapNotNull { t -> catalogue[t.dbId]?.let { t to it } }.toMap(),
            settings = all.associateWith { t ->
                ExerciseSettings.from(t, catalogue[t.dbId], byType[t])
            },
            assignmentIds = byType.mapNotNull { (t, a) -> a?.let { t to it.id } }.toMap(),
        )
    }
}