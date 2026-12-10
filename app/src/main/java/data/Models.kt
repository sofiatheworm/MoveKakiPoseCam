package com.movekaki.posecam.data

/**
 * An exercise the app can play.
 *
 * Two are built in, with tuned rep counters and translated steps: SHOULDER_RAISE and
 * KNEE_EXTENSION. Every other exercise comes from the database (made by the physio on the
 * website) and is checked by GeneralAnalyzer, which follows its detection rules.
 *
 * Two ExerciseTypes are equal when they have the same database id.
 *
 * tempoSec  = roughly how long one rep should take (used for rhythm + the river current)
 * defaultReps = used if the physio has not set a number yet
 */
class ExerciseType private constructor(
    /** The exercise id used in the Firestore database (sessions.exercise, assignments.exerciseId). */
    val dbId: String,
    val title: String,
    val emoji: String,
    val tempoSec: Float,
    val defaultReps: Int,
    val steps: List<String>,
    val safetyTip: String,
    /** True for our two exercises with their own tuned rep counter. */
    val builtIn: Boolean,
) {
    /** Key used when saving on the phone. Built-in ones keep their old names so saved data still loads. */
    val name: String get() = when (this) {
        SHOULDER_RAISE -> "SHOULDER_RAISE"
        KNEE_EXTENSION -> "KNEE_EXTENSION"
        else -> dbId
    }

    fun spokenInstructions(): String = "$title. " + steps.joinToString(" ")

    override fun equals(other: Any?) = other is ExerciseType && other.dbId == dbId
    override fun hashCode() = dbId.hashCode()
    override fun toString() = dbId

    companion object {
        val SHOULDER_RAISE = ExerciseType(
            dbId = "shoulder_raise",
            title = "Shoulder Raise",
            emoji = "🙌",
            tempoSec = 4.0f,
            defaultReps = 10,
            steps = listOf(
                "Sit or stand tall, facing the phone.",
                "Raise both arms out to the side, up to shoulder height.",
                "Hold for a moment, keeping your shoulders level.",
                "Slowly lower your arms back down.",
            ),
            safetyTip = "Only go as high as is comfortable for your shoulders.",
            builtIn = true,
        )
        val KNEE_EXTENSION = ExerciseType(
            dbId = "knee_angles",
            title = "Knee Extension",
            emoji = "🦵",
            tempoSec = 5.0f,
            defaultReps = 10,
            steps = listOf(
                "Sit on a sturdy chair, side-on to the phone.",
                "Sit up straight with your back against the chair.",
                "Straighten one knee until your leg is out in front, and hold.",
                "Slowly bend your knee back down.",
            ),
            safetyTip = "Hold the sides of the chair if you need balance.",
            builtIn = true,
        )

        /** Our two built-in exercises. */
        val entries: List<ExerciseType> = listOf(SHOULDER_RAISE, KNEE_EXTENSION)

        /** A built-in exercise, or a new one made from its database document. */
        fun fromDatabase(ex: Exercise): ExerciseType = entries.find { it.dbId == ex.id } ?: ExerciseType(
            dbId = ex.id,
            title = ex.name.ifBlank { ex.id.replace('_', ' ') },
            emoji = emojiFor(ex),
            tempoSec = ex.detection.tempoSeconds?.toFloat()?.takeIf { it > 0 } ?: 4f,
            defaultReps = 10,
            steps = ex.steps.sortedBy { it.order }.map { it.text }.filter { it.isNotBlank() },
            safetyTip = ex.safetyNotes,
            builtIn = false,
        )

        /** Rebuilds an exercise saved on the phone ([key] is [name]). */
        fun fromSaved(key: String, title: String? = null, emoji: String? = null): ExerciseType =
            entries.find { it.name == key || it.dbId == key } ?: ExerciseType(
                dbId = key, title = title ?: key.replace('_', ' '), emoji = emoji ?: "🏃",
                tempoSec = 4f, defaultReps = 10, steps = emptyList(), safetyTip = "", builtIn = false,
            )

        private fun emojiFor(ex: Exercise): String {
            val text = (ex.bodyPart + " " + (ex.detection.angles.firstOrNull()?.keypoints?.getOrNull(1) ?: "")).lowercase()
            return when {
                "knee" in text || "leg" in text -> "🦵"
                "shoulder" in text || "arm" in text -> "🙌"
                "elbow" in text || "wrist" in text -> "💪"
                "hip" in text -> "🧍"
                else -> "🏃"
            }
        }
    }
}

/** The joint angle during a race: average and smallest, in degrees (saved with the session). */
data class AngleStats(val avg: Double = 0.0, val min: Int = 0)

/** Food the pet can eat. Local favourites! */
enum class FoodType(val emoji: String, val title: String, val fullness: Int, val happiness: Int) {
    KAYA_TOAST("🍞", "Kaya Toast", fullness = 12, happiness = 4),
    CHICKEN_RICE("🍗", "Chicken Rice", fullness = 30, happiness = 8),
    ICE_KACANG("🍧", "Ice Kacang", fullness = 10, happiness = 25),
}

/** Saved after every exercise session. Also uploaded to Firebase for the physio. */
data class SessionResult(
    val exercise: ExerciseType,
    val timestamp: Long,
    val goodReps: Int,
    val badReps: Int,
    val consistency: Float,   // 0..1  how steady the rhythm was
    val durationSec: Int,
    val distanceM: Int,
    val raceLengthM: Int,
    val finished: Boolean,
    val beatRival: Boolean,
    val stars: Int,
    val food: Map<FoodType, Int>,
    val players: Int,
    val mistakes: Map<String, Int>,   // e.g. "Keep your elbows straight" -> 3
) {
    val totalReps get() = goodReps + badReps
    val accuracy: Float get() = if (totalReps == 0) 0f else goodReps.toFloat() / totalReps
}

/** Tamagotchi pet. Values go 0..100 */
data class PetState(
    val name: String = "Kaki",
    val fullness: Float = 70f,
    val happiness: Float = 70f,
    val xp: Int = 0,
    val lastUpdated: Long = System.currentTimeMillis(),
) {
    val level: Int get() = xp / 100 + 1
    val xpIntoLevel: Int get() = xp % 100
}

/** What the physio set on the website: assigned exercises, reps, angles and a note. */
data class ExercisePlan(
    val reps: Map<ExerciseType, Int> = ExerciseType.entries.associateWith { it.defaultReps },
    val enabled: Set<ExerciseType> = ExerciseType.entries.toSet(),
    val physioNote: String = "",
    /**
     * Exercises shown on the pick screen, in order: our two built-in ones (greyed out if not
     * assigned), then every other exercise the physio assigned.
     */
    val exercises: List<ExerciseType> = ExerciseType.entries,
    /** The database document of each exercise, used by GeneralAnalyzer for the non-built-in ones. */
    val documents: Map<ExerciseType, Exercise> = emptyMap(),
    /** Angles, hold time and pace from exercises/{id}, with this patient's override applied. */
    val settings: Map<ExerciseType, ExerciseSettings> = emptyMap(),
    /** Firestore id of each exercise's assignment (saved with every session). */
    val assignmentIds: Map<ExerciseType, String> = emptyMap(),
) {
    fun repsFor(type: ExerciseType) = reps[type] ?: type.defaultReps
    fun settingsFor(type: ExerciseType) = settings[type] ?: ExerciseSettings.builtIn(type)
}

data class Settings(
    val name: String = "",
    val patientId: String = "",
    val voiceOn: Boolean = true,
    val demoMode: Boolean = false,
    val showTracking: Boolean = false,
)