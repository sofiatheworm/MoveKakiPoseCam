package com.movekaki.posecam

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.movekaki.posecam.data.CloudSync
import com.movekaki.posecam.data.ExercisePlan
import com.movekaki.posecam.data.ExerciseType
import com.movekaki.posecam.data.FoodType
import com.movekaki.posecam.data.PetState
import com.movekaki.posecam.data.Repository
import com.movekaki.posecam.data.SessionResult
import com.movekaki.posecam.data.Settings
import com.movekaki.posecam.game.PetLogic
import com.movekaki.posecam.util.Sounds
import com.movekaki.posecam.util.Speaker

/** Which screen is showing. */
sealed class Screen {
    data object Home : Screen()
    data object Pick : Screen()
    data class Game(val exercise: ExerciseType, val players: Int) : Screen()
    data object Results : Screen()
    data object Progress : Screen()
    data object Settings : Screen()
}

/** Holds everything the screens need. Created once in MainActivity. */
class AppState(context: Context) {
    val repo = Repository(context)
    val cloud = CloudSync()
    val speaker = Speaker(context)
    val sounds = Sounds()

    var screen by mutableStateOf<Screen>(Screen.Home)
    var settings by mutableStateOf(repo.loadSettings())
        private set
    var pet by mutableStateOf(PetState())
        private set
    var food by mutableStateOf(repo.loadFood())
        private set
    var sessions by mutableStateOf(repo.loadSessions())
        private set
    var plan by mutableStateOf(repo.loadPlan())
        private set

    /** Results of the last game (player 2 is only shown, not saved to the patient record). */
    var lastResult by mutableStateOf<SessionResult?>(null)
    var lastResultP2 by mutableStateOf<SessionResult?>(null)

    /** Score of the last race and today's average, both out of 100 (null until saved). */
    var lastScore by mutableStateOf<Int?>(null)
    var todayAverage by mutableStateOf<Int?>(null)

    /** What the results screen shows while saving, or why saving failed. Null once saved. */
    var saveStatus by mutableStateOf<String?>(null)

    /** Firestore assignment id of each exercise in the physio's plan. */
    private var assignmentIds: Map<ExerciseType, String> = emptyMap()

    init {
        speaker.enabled = settings.voiceOn
        refreshPet()
        refreshPlan()
    }

    fun go(s: Screen) {
        speaker.stop()
        screen = s
    }

    fun refreshPet() {
        pet = PetLogic.decay(repo.loadPet(), System.currentTimeMillis())
        repo.savePet(pet)
    }

    fun refreshPlan() {
        cloud.fetchPlan { p, ids ->
            plan = p
            assignmentIds = ids
            repo.savePlan(p)
        }
    }

    fun updateSettings(s: Settings) {
        settings = s
        repo.saveSettings(s)
        speaker.enabled = s.voiceOn
    }

    val streak: Int get() = Repository.streak(sessions, System.currentTimeMillis())

    val exercisedToday: Boolean
        get() {
            val today = Repository.dayKey(System.currentTimeMillis())
            return sessions.any { Repository.dayKey(it.timestamp) == today }
        }

    /** Returns false if Kaki is too full to eat. */
    fun feed(type: FoodType): Boolean {
        val have = food[type] ?: 0
        if (have <= 0) return false
        val now = System.currentTimeMillis()
        val current = PetLogic.decay(pet, now)
        if (PetLogic.isFull(current)) return false
        pet = PetLogic.feed(current, type, now)
        food = food.toMutableMap().apply {
            if (have - 1 <= 0) remove(type) else put(type, have - 1)
        }
        repo.savePet(pet)
        repo.saveFood(food)
        return true
    }

    /**
     * [rehab1] is player 1's rep counter state at the end, [targetAngle] the angle for a full rep.
     * Only player 1 is saved to the patient's record.
     */
    fun onSessionFinished(p1: SessionResult, p2: SessionResult?, rehab1: RehabState, targetAngle: Float) {
        lastResult = p1
        lastResultP2 = p2
        lastScore = null
        todayAverage = null
        saveStatus = "Saving…"
        // food from player 1 goes into the patient's bag (in 2-player mode, the kaki's food too: share lah!)
        val bag = food.toMutableMap()
        (p1.food.entries + (p2?.food?.entries ?: emptySet())).forEach { (k, v) -> bag[k] = (bag[k] ?: 0) + v }
        food = bag
        repo.saveFood(bag)

        if (p1.totalReps > 0) {
            sessions = repo.addSession(p1)
            pet = PetLogic.afterExercise(PetLogic.decay(pet, System.currentTimeMillis()), System.currentTimeMillis())
            repo.savePet(pet)
            val startedAt = p1.timestamp
            cloud.uploadSession(p1, rehab1, targetAngle, repsFor(p1.exercise), assignmentIds[p1.exercise]) { score, avg, error ->
                if (lastResult?.timestamp != startedAt) return@uploadSession   // an older race finished saving late
                lastScore = score
                todayAverage = avg
                saveStatus = if (error == null) null else "Not saved: $error"
            }
            cloud.updatePatient(settings.name, pet, streak)
            // If the database hasn't answered after 15 s, say so instead of "Saving…" forever.
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                if (lastResult?.timestamp == startedAt && lastScore == null && saveStatus == "Saving…") {
                    saveStatus = "Still saving… check the phone's internet connection"
                }
            }, 15_000)
        } else {
            saveStatus = "Not saved: no reps were counted this time"
        }
        go(Screen.Results)
    }

    fun repsFor(type: ExerciseType) = plan.repsFor(type)
    val activePlan: ExercisePlan get() = plan

    fun release() {
        speaker.shutdown()
        sounds.release()
    }
}