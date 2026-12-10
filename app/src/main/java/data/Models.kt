package com.movekaki.posecam.data

/**
 * The 2 physio exercises in MoveKaki. Reps are counted by ShoulderRaiseCounter and KneeExtensionCounter.
 * Both are safe for elderly users.
 *
 * tempoSec  = roughly how long one rep should take (used for rhythm + the river current)
 * defaultReps = used if the physio has not set a number yet
 */
enum class ExerciseType(
    val title: String,
    val emoji: String,
    val tempoSec: Float,
    val defaultReps: Int,
    val steps: List<String>,
    val safetyTip: String,
    /** The exercise id used in the Firestore database (sessions.exercise, assignments.exerciseId). */
    val dbId: String,
) {
    SHOULDER_RAISE(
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
        dbId = "shoulder_raise",
    ),
    KNEE_EXTENSION(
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
        dbId = "knee_angles",
    );

    fun spokenInstructions(): String = "$title. " + steps.joinToString(" ")
}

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

/** What the physio set on the dashboard. */
data class ExercisePlan(
    val reps: Map<ExerciseType, Int> = ExerciseType.entries.associateWith { it.defaultReps },
    val enabled: Set<ExerciseType> = ExerciseType.entries.toSet(),
    val physioNote: String = "",
) {
    fun repsFor(type: ExerciseType) = reps[type] ?: type.defaultReps
}

data class Settings(
    val name: String = "",
    val patientId: String = "",
    val voiceOn: Boolean = true,
    val demoMode: Boolean = false,
    val showTracking: Boolean = false,
)