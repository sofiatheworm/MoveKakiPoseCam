package com.movekaki.posecam.data

/*
 * These classes match the Firestore documents exactly (see DATABASE.md).
 * Field names must be the same as in the database, and every field needs a default value
 * so Firebase can load it with toObject().
 *
 *   exercises/{exerciseId}                       -> Exercise  (made by the physio on the website)
 *   patients/{patientId}/assignments/{id}        -> Assignment (points to an exercise with exerciseId)
 */

data class Step(val order: Int = 0, val text: String = "", val voice: String = "")

data class AngleRule(
    val name: String = "",
    val keypoints: List<String> = emptyList(),   // e.g. ["right_hip", "right_knee", "right_ankle"]
    val startMin: Double = 0.0,
    val startMax: Double = 0.0,                  // below this = resting, ready for the next rep
    val targetMin: Double = 0.0,                 // at or above this = one rep
    val targetMax: Double = 0.0,
)

/** `when` is one of: angle_below_target, trunk_lean, too_fast, not_held. */
data class Correction(val `when`: String = "", val message: String = "")

data class Detection(
    val side: String = "both",
    val countsReps: Boolean = true,
    val angles: List<AngleRule> = emptyList(),
    val holdSeconds: Double? = null,
    val tempoSeconds: Double? = null,
    val maxTrunkLean: Double? = null,
    val corrections: List<Correction> = emptyList(),
)

data class Media(val videoUrl: String? = null, val thumbnailUrl: String? = null)

data class Exercise(
    val id: String = "",
    val name: String = "",
    val bodyPart: String = "",
    val level: String = "",
    val description: String = "",
    val cameraView: String = "side",
    val steps: List<Step> = emptyList(),
    val safetyNotes: String = "",
    val equipment: List<String> = emptyList(),
    val media: Media = Media(),
    val detection: Detection = Detection(),
    val nextExerciseId: String? = null,
    val multiplayer: Boolean = false,
    val pointsPerRep: Int = 10,
    val active: Boolean = true,
) {
    /**
     * True if the app can check this exercise: it counts reps and its first angle rule names
     * three body points the pose model knows, with a target range away from the resting range.
     */
    val playable: Boolean get() {
        val r = detection.angles.firstOrNull() ?: return false
        return active && detection.countsReps && r.keypoints.size == 3 &&
                r.keypoints.all { it in KEYPOINT_NAMES } && r.targetMax >= r.targetMin && r.startMax >= r.startMin &&
                (r.targetMin > r.startMax || r.targetMax < r.startMin)
    }
}

/** The 17 points YOLO11-Pose finds, in its fixed order (COCO). */
val KEYPOINT_NAMES = listOf(
    "nose", "left_eye", "right_eye", "left_ear", "right_ear",
    "left_shoulder", "right_shoulder", "left_elbow", "right_elbow",
    "left_wrist", "right_wrist", "left_hip", "right_hip",
    "left_knee", "right_knee", "left_ankle", "right_ankle",
)

data class Assignment(
    val id: String = "",
    val exerciseId: String = "",
    val exerciseName: String = "",
    val assignedBy: String = "",
    val active: Boolean = true,
    val daysPerWeek: Int = 0,
    val setsPerDay: Int = 0,
    val targetReps: Int = 0,
    val targetAngleMin: Double? = null,   // optional override for this patient
    val targetAngleMax: Double? = null,
    val reminderTime: String = "",
    val notes: String = "",
    val source: String = "manual",
)

/**
 * The numbers our rep counters need for one exercise.
 * Built-in values are used until the database answers (or if there is no internet).
 */
data class ExerciseSettings(
    val restAngle: Float,
    val targetAngle: Float,
    val holdMillis: Long,
    val tempoSec: Float,
    val maxLeanDegrees: Float,
    /** Upper end of the target range, if the physio set one for this patient. */
    val targetAngleMax: Float? = null,
) {
    companion object {
        fun builtIn(type: ExerciseType) = when (type) {
            ExerciseType.SHOULDER_RAISE -> ExerciseSettings(35f, 85f, 1500L, type.tempoSec, 25f)
            ExerciseType.KNEE_EXTENSION -> ExerciseSettings(110f, 160f, 2000L, type.tempoSec, 25f)
            else -> ExerciseSettings(0f, 0f, 0L, type.tempoSec, 0f)   // GeneralAnalyzer reads the rule itself
        }

        /**
         * Reads the exercise's detection rules, then applies this patient's angle override
         * from the assignment, if the physio set one. Anything missing keeps the built-in value.
         */
        fun from(type: ExerciseType, ex: Exercise?, a: Assignment?): ExerciseSettings {
            val base = builtIn(type)
            val d = ex?.detection
            val rule = d?.angles?.firstOrNull()
            val target = a?.targetAngleMin ?: rule?.targetMin?.takeIf { it > 0 }
            val rest = rule?.startMax?.takeIf { it > 0 }
            var s = base.copy(
                restAngle = rest?.toFloat() ?: base.restAngle,
                targetAngle = target?.toFloat() ?: base.targetAngle,
                holdMillis = d?.holdSeconds?.let { (it * 1000).toLong() } ?: base.holdMillis,
                tempoSec = d?.tempoSeconds?.toFloat()?.takeIf { it > 0 } ?: base.tempoSec,
                maxLeanDegrees = d?.maxTrunkLean?.toFloat() ?: base.maxLeanDegrees,
                targetAngleMax = a?.targetAngleMax?.toFloat(),
            )
            // safety for our tuned counters: the target must be above the rest angle,
            // or reps could never be counted
            if (type.builtIn && s.targetAngle <= s.restAngle + 5f) {
                s = s.copy(restAngle = base.restAngle, targetAngle = base.targetAngle)
            }
            return s
        }
    }
}