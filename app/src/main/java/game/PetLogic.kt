package com.movekaki.posecam.game

import com.movekaki.posecam.data.FoodType
import com.movekaki.posecam.data.PetState

enum class PetMood(val label: String) {
    VERY_HAPPY("So happy!"),
    HAPPY("Happy"),
    OKAY("Okay"),
    HUNGRY("Hungry"),
    SAD("Sad"),
}

/**
 * Tamagotchi rules for Kaki the otter.
 * - Gets hungry and a bit bored over time (so the patient comes back every day)
 * - Exercise earns food, food makes Kaki full and happy
 * - Feeding gives XP, XP gives levels, levels unlock accessories
 */
object PetLogic {
    const val FULLNESS_DROP_PER_HOUR = 3f    // empty after ~1 day
    const val HAPPINESS_DROP_PER_HOUR = 1.5f
    const val XP_PER_FEED = 15
    const val EXERCISE_HAPPY_BONUS = 10f

    /** Call when the app opens: works out how hungry the pet got while the app was closed. */
    fun decay(pet: PetState, now: Long): PetState {
        val hours = ((now - pet.lastUpdated).coerceAtLeast(0L)) / 3_600_000f
        return pet.copy(
            fullness = (pet.fullness - hours * FULLNESS_DROP_PER_HOUR).coerceIn(0f, 100f),
            happiness = (pet.happiness - hours * HAPPINESS_DROP_PER_HOUR).coerceIn(0f, 100f),
            lastUpdated = now,
        )
    }

    fun isFull(pet: PetState) = pet.fullness >= 97f

    fun feed(pet: PetState, food: FoodType, now: Long): PetState = pet.copy(
        fullness = (pet.fullness + food.fullness).coerceAtMost(100f),
        happiness = (pet.happiness + food.happiness).coerceAtMost(100f),
        xp = pet.xp + XP_PER_FEED,
        lastUpdated = now,
    )

    /** Kaki is proud when you exercise, even before feeding. */
    fun afterExercise(pet: PetState, now: Long): PetState = pet.copy(
        happiness = (pet.happiness + EXERCISE_HAPPY_BONUS).coerceAtMost(100f),
        lastUpdated = now,
    )

    fun mood(pet: PetState): PetMood = when {
        pet.fullness < 25f -> PetMood.HUNGRY
        pet.happiness < 30f -> PetMood.SAD
        pet.fullness >= 70f && pet.happiness >= 70f -> PetMood.VERY_HAPPY
        pet.fullness >= 45f && pet.happiness >= 45f -> PetMood.HAPPY
        else -> PetMood.OKAY
    }

    /** What Kaki "says" in the speech bubble on the home screen. */
    fun speech(pet: PetState, exercisedToday: Boolean, hasFood: Boolean): String {
        val m = mood(pet)
        return when {
            m == PetMood.HUNGRY && hasFood -> "I'm hungry... can I have some food? 🥺"
            m == PetMood.HUNGRY -> "I'm hungry! Let's exercise so we can get food!"
            !exercisedToday -> "Let's go rowing today! 🚣"
            m == PetMood.SAD -> "I missed you! Play with me?"
            m == PetMood.VERY_HAPPY -> "You're the best kaki! 💖"
            hasFood -> "Yum, is that food for me?"
            else -> "Great job today! See you tomorrow!"
        }
    }

    /** Accessories unlocked at each level (drawn in PetView). */
    fun hasScarf(pet: PetState) = pet.level >= 2
    fun hasHat(pet: PetState) = pet.level >= 3
    fun hasSunglasses(pet: PetState) = pet.level >= 5

    fun nextUnlock(pet: PetState): String? = when {
        pet.level < 2 -> "Level 2: red scarf"
        pet.level < 3 -> "Level 3: rowing hat"
        pet.level < 5 -> "Level 5: cool sunglasses"
        else -> null
    }
}