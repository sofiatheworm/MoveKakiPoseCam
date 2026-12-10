package com.movekaki.posecam.i18n

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.movekaki.posecam.data.ExerciseType
import com.movekaki.posecam.data.FoodType
import java.util.Locale

/**
 * All the words in the app, in 4 languages.
 *
 * How to use: write T.startExercise instead of "Start Exercise".
 * T always gives the language the patient picked in Settings, and the screen
 * updates by itself when the language changes.
 *
 * To fix a translation, change the text in EN (below), or MS / ZH / TA in
 * StringsMalay.kt, StringsMandarin.kt and StringsTamil.kt (same folder).
 * Every language must have every line, otherwise Android Studio shows a red error.
 */
enum class Lang(val code: String, val label: String, val locale: Locale) {
    EN("en", "English", Locale("en", "SG")),
    MS("ms", "Bahasa Melayu", Locale("ms", "MY")),
    ZH("zh", "中文", Locale.SIMPLIFIED_CHINESE),
    TA("ta", "தமிழ்", Locale("ta", "IN")),
}

/** Remembers the chosen language on the phone. */
object Language {
    var current by mutableStateOf(Lang.EN)
        private set

    private const val KEY = "language"

    fun load(context: Context) {
        val code = context.getSharedPreferences("movekaki", Context.MODE_PRIVATE).getString(KEY, "en")
        current = Lang.entries.find { it.code == code } ?: Lang.EN
    }

    fun set(context: Context, lang: Lang) {
        current = lang
        context.getSharedPreferences("movekaki", Context.MODE_PRIVATE).edit().putString(KEY, lang.code).apply()
    }
}

/** The words for the language that is picked right now. */
val T: Strings
    get() = when (Language.current) {
        Lang.EN -> EN
        Lang.MS -> MS
        Lang.ZH -> ZH
        Lang.TA -> TA
    }

class Strings(
    // ---- common ----
    val back: String,
    val settings: String,
    val myProgress: String,
    val startExercise: String,
    val start: String,
    val startNow: String,
    val again: String,
    val other: String,
    val feedKaki: String,
    // ---- home ----
    val hello: (String) -> String,
    val friend: String,
    val level: (Int) -> String,
    val full: String,
    val happy: String,
    val streak: (Int) -> String,
    val startStreak: String,
    val physioMessage: String,
    val tapFood: (String) -> String,
    val noFoodYet: (String) -> String,
    val yumLines: List<String>,
    val yumSpoken: String,
    val tooFull: String,
    // ---- Kaki the otter ----
    val petHungryHasFood: String,
    val petHungry: String,
    val petLetsRow: String,
    val petMissedYou: String,
    val petBestKaki: String,
    val petYumFood: String,
    val petGreatJob: String,
    // ---- pick an exercise ----
    val chooseExercise: String,
    val onePlayer: String,
    val twoPlayers: String,
    val reps: (Int) -> String,
    val notInPlan: String,
    // ---- exercise screen ----
    val you: String,
    val player: (Int) -> String,
    val introEnd: String,
    val moveIntoView: String,
    val rowSpoken: String,
    val rowBig: String,
    val gotFoodSpoken: String,
    val winner: (String) -> String,
    val goodEffortBoth: String,
    val beatRivalSpoken: String,
    val madeIt: String,
    val goodEffortSpoken: String,
    val pausedSpoken: String,
    val pausedBig: String,
    val go: String,
    val rest: String,
    val stop: String,
    val backX: String,
    val loadingAi: String,
    val goalReps: (Int) -> String,
    val stopIfPain: String,
    val demoPressStart: String,
    val stepBack: String,
    val finished: String,
    val metresToGo: (Int) -> String,
    val combo: (Int) -> String,
    val rhythm: String,
    val lookingForYou: String,
    val canSeeYou: String,
    val cantSeeYou: String,
    val howFar: String,
    val noCamera: String,
    val modelMissing: String,
    val demoMode: String,
    val good: String,
    val bad: String,
    val finishLine: String,
    val rivalName: String,
    // ---- river popups ----
    val comboPopup: (Int) -> String,
    val steadyPace: (Int) -> String,
    val perfectRhythm: (Int) -> String,
    val plusMetres: (String, Int) -> String,
    val currentPulling: String,
    val gotFood: (String, String) -> String,
    val finishPopup: String,
    val praise: List<String>,
    // ---- results ----
    val resultsSpoken: (good: Int, stars: Int, food: Int) -> String,
    val beatRivalTitle: String,
    val finishedTitle: String,
    val goodEffortTitle: String,
    val sessionScore: (Int) -> String,
    val saving: String,
    val stillSaving: String,
    val notSaved: (String) -> String,
    val noRepsCounted: String,
    val todayAverage: (Int) -> String,
    val foodEarned: String,
    val noFood: String,
    val foodTip: String,
    val goodRepsN: (Int) -> String,
    val repsToFix: (Int) -> String,
    val correctForm: (Int) -> String,
    val rowedPercent: (Int) -> String,
    val time: (min: Int, sec: Int) -> String,
    val nextTime: (String) -> String,
    // ---- progress ----
    val progressTitle: String,
    val streakDays: (Int) -> String,
    val sessions: (Int) -> String,
    val averageForm: (Int) -> String,
    val chartTitle: String,
    val noSessions: String,
    val sessionLine: (good: Int, total: Int, form: Int) -> String,
    // ---- settings ----
    val settingsTitle: String,
    val yourName: String,
    val savedAs: (String) -> String,
    val getPlan: String,
    val voiceGuidance: String,
    val demoToggle: String,
    val trackingToggle: String,
    val language: String,
    val voiceMissing: String,
    // ---- exercises ----
    val shoulderTitle: String,
    val shoulderSteps: List<String>,
    val shoulderSafety: String,
    val kneeTitle: String,
    val kneeSteps: List<String>,
    val kneeSafety: String,
    // ---- food ----
    val kayaToast: String,
    val chickenRice: String,
    val iceKacang: String,
    // ---- live tips from the rep counters (English text -> this language) ----
    private val cues: Map<String, String>,
    private val holdSteady: (String) -> String,
) {
    // Our two exercises are translated. Exercises the physio made on the website show the
    // name, steps and safety note exactly as the physio typed them.
    fun title(ex: ExerciseType) = when (ex) {
        ExerciseType.SHOULDER_RAISE -> shoulderTitle
        ExerciseType.KNEE_EXTENSION -> kneeTitle
        else -> ex.title
    }

    fun steps(ex: ExerciseType) = when (ex) {
        ExerciseType.SHOULDER_RAISE -> shoulderSteps
        ExerciseType.KNEE_EXTENSION -> kneeSteps
        else -> ex.steps
    }

    fun safety(ex: ExerciseType) = when (ex) {
        ExerciseType.SHOULDER_RAISE -> shoulderSafety
        ExerciseType.KNEE_EXTENSION -> kneeSafety
        else -> ex.safetyTip
    }

    /** What the voice reads out before the exercise. */
    fun spokenInstructions(ex: ExerciseType) = title(ex) + ". " + steps(ex).joinToString(" ")

    fun food(f: FoodType) = when (f) {
        FoodType.KAYA_TOAST -> kayaToast
        FoodType.CHICKEN_RICE -> chickenRice
        FoodType.ICE_KACANG -> iceKacang
    }

    /**
     * Translates a tip from the rep counters, e.g. "Sit up straight!".
     * The counters and the database keep the English text; only the screen and voice change.
     */
    fun cue(english: String): String {
        if (english.startsWith("Hold steady: ")) return holdSteady(english.removePrefix("Hold steady: "))
        return cues[english] ?: english
    }
}

// =====================================================================================
// English
// =====================================================================================
val EN = Strings(
    back = "← Back",
    settings = "⚙️  Settings",
    myProgress = "📈  My Progress",
    startExercise = "🚣  Start Exercise",
    start = "▶ Start",
    startNow = "▶  Start now",
    again = "🔁 Again",
    other = "📋 Other",
    feedKaki = "🦦  Feed Kaki",
    hello = { "Hello, $it! 👋" },
    friend = "there",
    level = { "Level $it" },
    full = "Full 🍚",
    happy = "Happy 😊",
    streak = { "🔥 $it-day exercise streak!" },
    startStreak = "Start your streak today!",
    physioMessage = "Message from your physio",
    tapFood = { "Tap food to feed $it" },
    noFoodYet = { "No $it yet. Exercise to earn some!" },
    yumLines = listOf("Yum yum! 😋", "Sedap! Thank you!", "Wah, my favourite!"),
    yumSpoken = "Yum! Thank you!",
    tooFull = "I'm too full! Maybe later 😅",
    petHungryHasFood = "I'm hungry... can I have some food? 🥺",
    petHungry = "I'm hungry! Let's exercise so we can get food!",
    petLetsRow = "Let's go rowing today! 🚣",
    petMissedYou = "I missed you! Play with me?",
    petBestKaki = "You're the best kaki! 💖",
    petYumFood = "Yum, is that food for me?",
    petGreatJob = "Great job today! See you tomorrow!",
    chooseExercise = "Choose an exercise",
    onePlayer = "🙋 1 player",
    twoPlayers = "👫 2 players",
    reps = { "$it reps" },
    notInPlan = "Not in your plan",
    you = "You",
    player = { "Player $it" },
    introEnd = "When I can see you, we will start.",
    moveIntoView = "Move so the camera can see your whole body",
    rowSpoken = "Row!",
    rowBig = "Row! 🚣",
    gotFoodSpoken = "Yay, you got food for Kaki!",
    winner = { "$it wins! Well done both of you!" },
    goodEffortBoth = "Good effort, both of you!",
    beatRivalSpoken = "You beat Ah Huat! Amazing!",
    madeIt = "You made it to the finish! Well done!",
    goodEffortSpoken = "Good effort! Every rep counts.",
    pausedSpoken = "Paused. Take a rest.",
    pausedBig = "Paused ⏸",
    go = "▶ Go",
    rest = "⏸ Rest",
    stop = "■ Stop",
    backX = "✖ Back",
    loadingAi = "Loading AI…",
    goalReps = { "Goal: $it good reps" },
    stopIfPain = "Stop if you feel pain or dizzy.",
    demoPressStart = "Demo mode: press Start.",
    stepBack = "Step back so the camera can see you. I'll start by myself!",
    finished = "🏁 Finished!",
    metresToGo = { "$it m to go" },
    combo = { "🔥 Combo x$it" },
    rhythm = "Rhythm",
    lookingForYou = "Looking for you…",
    canSeeYou = "I can see you ✓",
    cantSeeYou = "Can't see you",
    howFar = "How far you moved",
    noCamera = "No camera permission. Demo mode.",
    modelMissing = "AI model file missing (assets/pose.tflite). Demo mode.",
    demoMode = "Demo mode (turn off in Settings)",
    good = "✓ Good",
    bad = "✗ Bad",
    finishLine = "FINISH",
    rivalName = "Ah Huat",
    comboPopup = { "Combo x$it! 🔥" },
    steadyPace = { "Keep a steady pace! +${it}m" },
    perfectRhythm = { "Perfect rhythm! +${it}m" },
    plusMetres = { msg, m -> "$msg +${m}m" },
    currentPulling = "The current is pulling you back!",
    gotFood = { emoji, name -> "Got $emoji $name!" },
    finishPopup = "Finish! 🏁",
    praise = listOf("Great!", "Well done!", "Shiok!", "Steady!", "Nice one!", "Power lah!", "Very good!"),
    resultsSpoken = { good, stars, food ->
        "You did $good good reps and got $stars stars. " +
                if (food > 0) "You earned $food food for Kaki!" else "Keep going to earn food for Kaki!"
    },
    beatRivalTitle = "You beat Ah Huat! 🏆",
    finishedTitle = "You finished! 🎉",
    goodEffortTitle = "Good effort! 💪",
    sessionScore = { "Session score: $it / 100" },
    saving = "Saving…",
    stillSaving = "Still saving… check the phone's internet connection",
    notSaved = { "Not saved: $it" },
    noRepsCounted = "Not saved: no reps were counted this time",
    todayAverage = { "Today's average: $it / 100" },
    foodEarned = "Food earned for Kaki",
    noFood = "No food this time.\nDo 3 good reps in a row to find food on the river!",
    foodTip = "Tip: steady rhythm + combos = better food!",
    goodRepsN = { "✅ Good reps: $it" },
    repsToFix = { "❌ Reps to fix: $it" },
    correctForm = { "🎯 Correct form: $it%" },
    rowedPercent = { "🚣 Rowed $it% of the race" },
    time = { m, s -> "⏱ Time: $m min $s s" },
    nextTime = { "Next time: $it" },
    progressTitle = "My Progress",
    streakDays = { "🔥 Streak: $it days" },
    sessions = { "🏋️ Sessions: $it" },
    averageForm = { "🎯 Average form: $it%" },
    chartTitle = "Good reps (last 10 times)",
    noSessions = "No sessions yet. Let's start rowing! 🚣",
    sessionLine = { g, t, f -> "✅ $g of $t good   🎯 $f% form" },
    settingsTitle = "Settings",
    yourName = "Your name",
    savedAs = { "☁️ Results are saved to Firebase as patient \"$it\". Your physio can see them." },
    getPlan = "🔄 Get my exercise plan",
    voiceGuidance = "🔊 Voice guidance",
    demoToggle = "🧪 Demo mode (tap buttons, no camera)",
    trackingToggle = "🔢 Show tracking numbers (for tuning)",
    language = "🌐 Language",
    voiceMissing = "The voice for this language is not installed on this phone. Install it in the phone's Settings > Text-to-speech.",
    shoulderTitle = "Shoulder Raise",
    shoulderSteps = listOf(
        "Sit or stand tall, facing the phone.",
        "Raise both arms out to the side, up to shoulder height.",
        "Hold for a moment, keeping your shoulders level.",
        "Slowly lower your arms back down.",
    ),
    shoulderSafety = "Only go as high as is comfortable for your shoulders.",
    kneeTitle = "Knee Extension",
    kneeSteps = listOf(
        "Sit on a sturdy chair, side-on to the phone.",
        "Sit up straight with your back against the chair.",
        "Straighten one knee until your leg is out in front, and hold.",
        "Slowly bend your knee back down.",
    ),
    kneeSafety = "Hold the sides of the chair if you need balance.",
    kayaToast = "Kaya Toast",
    chickenRice = "Chicken Rice",
    iceKacang = "Ice Kacang",
    cues = emptyMap(),
    holdSteady = { "Hold steady: $it" },
)