package com.movekaki.posecam

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.movekaki.posecam.data.Accounts
import com.movekaki.posecam.data.AngleStats
import com.movekaki.posecam.data.CloudSync
import com.movekaki.posecam.data.ExercisePlan
import com.movekaki.posecam.data.ExerciseType
import com.movekaki.posecam.data.FoodType
import com.movekaki.posecam.data.PetState
import com.movekaki.posecam.data.Repository
import com.movekaki.posecam.data.SessionResult
import com.movekaki.posecam.data.Settings
import com.movekaki.posecam.data.UserAccount
import com.movekaki.posecam.game.PetLogic
import com.movekaki.posecam.i18n.Lang
import com.movekaki.posecam.i18n.Language
import com.movekaki.posecam.util.Sounds
import com.movekaki.posecam.util.Speaker

/** Which screen is showing. */
sealed class Screen {
    data object Welcome : Screen()
    data object LogIn : Screen()
    data object CreateAccount : Screen()
    data object Home : Screen()
    data object Pick : Screen()
    /** [room] is the game code when racing a family member on another phone. */
    data class Game(val exercise: ExerciseType, val players: Int, val room: String? = null) : Screen()
    data class HostRoom(val exercise: ExerciseType) : Screen()
    data object JoinRoom : Screen()
    data object Results : Screen()
    data object Progress : Screen()
    data object Settings : Screen()
    data object Eq5d : Screen()
    /** One-leg balance game with books on the head. */
    data object Balance : Screen()
}

/** Holds everything the screens need. Created once in MainActivity. */
class AppState(context: Context) {
    private val appContext = context.applicationContext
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

    /** Who is logged in, or null. */
    var account by mutableStateOf<UserAccount?>(null)
        private set

    /** A family player: plays games only, nothing is saved. */
    val isPlayer: Boolean get() = account?.isPlayer == true

    /** The exercise, reps and angles of the family game room we are in (set by the room screens). */
    var roomPlan: ExercisePlan? = null

    /** Code of the last family game, so Results can offer to play again. */
    var lastRoomCode: String? = null

    /** Name of the family member in the last family game. */
    var lastRoomName: String? = null

    /** Results of the last game (player 2 is only shown, not saved to the patient record). */
    var lastResult by mutableStateOf<SessionResult?>(null)
    var lastResultP2 by mutableStateOf<SessionResult?>(null)

    /** Score of the last race and today's average, both out of 100 (null until saved). */
    var lastScore by mutableStateOf<Int?>(null)
    var todayAverage by mutableStateOf<Int?>(null)

    /**
     * Saving state for the results screen, null once saved:
     * SAVE_SAVING, SAVE_SLOW, SAVE_NO_REPS, or "ERR:" + the error message.
     * ResultsScreen turns these into words in the chosen language.
     */
    var saveStatus by mutableStateOf<String?>(null)

    init {
        Language.load(appContext)
        speaker.setLanguage(Language.current)
        speaker.enabled = settings.voiceOn
        refreshPet()
        // still logged in from last time? Then go straight in, otherwise show Welcome.
        val saved = Accounts.loadFromPhone(appContext)
        if (saved == null) {
            screen = Screen.Welcome
        } else {
            useAccount(saved)
            // pick up changes to the account (e.g. a new name) in the background
            Accounts.loadProfile(saved.uid) { a, _, _ ->
                if (a != null && account?.uid == a.uid) useAccount(a)
            }
        }
    }

    /** After Create account or Log in. */
    fun onSignedIn(a: UserAccount) {
        useAccount(a)
        go(Screen.Home)
    }

    private fun useAccount(a: UserAccount) {
        account = a
        Accounts.saveOnPhone(appContext, a)
        if (settings.name != a.displayName) updateSettings(settings.copy(name = a.displayName))
        if (a.isPlayer) {
            cloud.stopListening()   // family players have no plan from the physio
        } else {
            SessionRepository.PATIENT_ID = a.patientId.ifBlank { a.uid }
            refreshPlan()
        }
    }

    fun logOut() {
        cloud.stopListening()
        Accounts.logOut(appContext)
        account = null
        SessionRepository.PATIENT_ID = SessionRepository.TEST_PATIENT_ID
        updateSettings(settings.copy(name = ""))
        go(Screen.Welcome)
    }

    /** The plan to use in a race: the family room's exercise, or the physio's plan. */
    fun planForGame(room: String?): ExercisePlan = if (room != null) roomPlan ?: plan else plan

    fun go(s: Screen) {
        speaker.stop()
        screen = s
    }

    fun refreshPet() {
        pet = PetLogic.decay(repo.loadPet(), System.currentTimeMillis())
        repo.savePet(pet)
    }

    /**
     * Starts following the physio's plan live. Called once at start-up; the Settings button
     * calls it again to reconnect. Changes on the website reach the app within a second.
     */
    fun refreshPlan() {
        if (isPlayer) return
        cloud.listenToPlan { p ->
            plan = p
            repo.savePlan(p)
        }
    }

    fun updateSettings(s: Settings) {
        settings = s
        repo.saveSettings(s)
        speaker.enabled = s.voiceOn
    }

    /** Changes the app language and the voice. Saved on the phone. */
    fun setLanguage(lang: Lang) {
        Language.set(appContext, lang)
        speaker.setLanguage(lang)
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
    fun onSessionFinished(
        p1: SessionResult, p2: SessionResult?, rehab1: RehabState, targetAngle: Float,
        angles: AngleStats = AngleStats(),
    ) {
        lastResult = p1
        lastResultP2 = p2
        lastScore = null
        todayAverage = null
        if (isPlayer) {
            // family player: nothing is saved, on the phone or in the database
            saveStatus = null
            go(Screen.Results)
            return
        }
        saveStatus = SAVE_SAVING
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
            val points = plan.documents[p1.exercise]?.pointsPerRep ?: 10
            cloud.uploadSession(
                p1, rehab1, targetAngle, repsFor(p1.exercise), plan.assignmentIds[p1.exercise], angles, points,
            ) { score, avg, error ->
                if (lastResult?.timestamp != startedAt) return@uploadSession   // an older race finished saving late
                lastScore = score
                todayAverage = avg
                saveStatus = if (error == null) null else "ERR:$error"
            }
            cloud.updatePatient(settings.name, pet, streak)
            // If the database hasn't answered after 15 s, say so instead of "Saving" forever.
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                if (lastResult?.timestamp == startedAt && lastScore == null && saveStatus == SAVE_SAVING) {
                    saveStatus = SAVE_SLOW
                }
            }, 15_000)
        } else {
            saveStatus = SAVE_NO_REPS
        }
        go(Screen.Results)
    }

    fun repsFor(type: ExerciseType) = plan.repsFor(type)
    val activePlan: ExercisePlan get() = plan

    companion object {
        const val SAVE_SAVING = "SAVING"
        const val SAVE_SLOW = "SLOW"
        const val SAVE_NO_REPS = "NO_REPS"
    }

    fun release() {
        cloud.stopListening()
        speaker.shutdown()
        sounds.release()
    }
}
