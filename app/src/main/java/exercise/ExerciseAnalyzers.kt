package com.movekaki.posecam.exercise

import com.movekaki.posecam.KneeExtensionCounter
import com.movekaki.posecam.RehabState
import com.movekaki.posecam.ShoulderRaiseCounter
import com.movekaki.posecam.data.Exercise
import com.movekaki.posecam.data.ExerciseSettings
import com.movekaki.posecam.data.ExerciseType
import com.movekaki.posecam.i18n.T
import com.movekaki.posecam.pose.KP
import com.movekaki.posecam.pose.Person
import com.movekaki.posecam.Keypoint as CounterKeypoint
import com.movekaki.posecam.Person as CounterPerson

/** A finished rep. good = done correctly. message = praise or what to fix. */
data class RepEvent(val good: Boolean, val message: String)

/** What the checker says about one camera frame. */
data class FrameResult(
    val visible: Boolean,     // can we see the joints we need?
    val event: RepEvent?,     // a rep just finished
    val cue: String?,         // live tip, e.g. "Keep shoulders level!"
    val progress: Float,      // 0..1, how far into the movement (for the lift meter)
    val debug: String,        // numbers for tuning (Settings > Show tracking numbers)
)

/** Praise in the chosen language (see i18n/Strings.kt). */
private fun praise() = T.praise.random()

/**
 * Connects the rowing game to our rep counters (ShoulderRaiseCounter, KneeExtensionCounter).
 *
 * Every frame, the person from the game's pose detector is passed to our counter. When the
 * counter counts a new rep, the game gets a RepEvent:
 *  - good rep (paddle stroke) if that rep's form accuracy is at least GOOD_REP_ACCURACY
 *  - bad rep (boat wobbles) otherwise, with the tip to fix it. The tip stays in English
 *    (it is also saved to the database); the screen translates it with T.cue().
 *
 * The live cue on screen is translated here with T.cue().
 *
 * The counter's state at the end (accuracy of every rep, highest angle) is what gets saved
 * to Firestore with the session score out of 100.
 *
 * The angles and hold time come from the database (exercises/{id}.detection, plus this
 * patient's override in the assignment), see ExerciseSettings.
 *
 * Exercises the physio made on the website (not our two) use GeneralAnalyzer, which follows
 * the exercise's detection rules from the database.
 */
abstract class ExerciseAnalyzer {
    companion object {
        /** TUNE: a rep with at least this form accuracy (0..100) counts as a good stroke. */
        const val GOOD_REP_ACCURACY = 70

        /** [document] is the exercise from the database; needed for exercises that aren't built in. */
        fun create(
            type: ExerciseType,
            settings: ExerciseSettings = ExerciseSettings.builtIn(type),
            document: Exercise? = null,
        ): ExerciseAnalyzer = when {
            type == ExerciseType.SHOULDER_RAISE -> ShoulderRaiseAnalyzer(settings)
            type == ExerciseType.KNEE_EXTENSION -> KneeExtensionAnalyzer(settings)
            document != null && document.playable -> GeneralAnalyzer(document, settings)
            else -> error("No rep counter for ${type.dbId}: the exercise has no usable detection rules")
        }
    }

    /** Height of the camera frame in pixels. GameScreen sets this every frame. */
    var frameHeight = 1f

    /** The angle that counts as a full rep, used for the range part of the score. */
    abstract val targetAngle: Float

    /** Latest state from our counter (reps, accuracy of each rep, highest angle...). */
    var state: RehabState = RehabState()
        private set

    private var lastSeenMs = 0L
    private var lastReps = 0

    /** Can we see the joints this exercise needs? */
    protected abstract fun canSee(p: Person): Boolean

    /** Runs our counter on one frame. */
    protected abstract fun countFrame(p: CounterPerson, nowMs: Long): RehabState

    /** The tip to show when a rep had poor form. */
    protected abstract val badFormTip: String

    /** The tip for the rep that just finished. GeneralAnalyzer picks one per rep. */
    protected open fun lastRepTip(): String = badFormTip

    /**
     * Range shown in the score (0..100), or null to use maxAngle / targetAngle.
     * GeneralAnalyzer sets it, because some exercises bend a joint (the angle goes down).
     */
    open val rangePercent: Int? get() = null

    // joint angle every frame the person was seen, for avgAngle / minAngle in the session
    private var angleSum = 0.0
    private var angleCount = 0
    private var minAngleSeen = Int.MAX_VALUE
    val avgAngle: Double get() = if (angleCount == 0) 0.0 else angleSum / angleCount
    val minAngle: Int get() = if (angleCount == 0) 0 else minAngleSeen

    fun process(person: Person?, nowMs: Long): FrameResult {
        if (person == null || !canSee(person)) {
            // short gaps (model blinks) are ok, only complain after 0.8 s
            val hidden = nowMs - lastSeenMs > 800
            return FrameResult(
                visible = !hidden, event = null,
                cue = T.cue(if (hidden) "Move so the camera can see you" else state.formMessage),
                progress = state.liveAccuracy / 100f, debug = "not visible",
            )
        }
        lastSeenMs = nowMs
        val st = countFrame(toCounterPerson(person), nowMs)
        state = st
        if (st.angle > 0) {
            angleSum += st.angle; angleCount++
            minAngleSeen = minOf(minAngleSeen, st.angle)
        }

        var event: RepEvent? = null
        if (st.reps > lastReps) {
            lastReps = st.reps
            val acc = st.lastRepAccuracy ?: 100
            event = if (acc >= GOOD_REP_ACCURACY) RepEvent(true, praise()) else RepEvent(false, lastRepTip())
        }
        return FrameResult(
            visible = true,
            event = event,
            cue = T.cue(st.formMessage),
            progress = (st.liveAccuracy / 100f).coerceIn(0f, 1f),
            debug = "angle ${st.angle}°  max ${st.maxAngle}°  ${st.stage}  last rep ${st.lastRepAccuracy ?: "-"}%",
        )
    }

    /**
     * The game's Person has pixel coordinates. Our counters want 0..1 coordinates.
     * Dividing x and y by the frame height keeps angles correct (aspect = 1) and makes
     * y a fraction of the frame height, which the shoulder-level check uses.
     */
    private fun toCounterPerson(p: Person): CounterPerson {
        val h = frameHeight.coerceAtLeast(1f)
        return CounterPerson(
            score = p.score,
            keypoints = p.keypoints.map { CounterKeypoint(it.x / h, it.y / h, it.score) },
        )
    }

    /** Both counters stop at targetReps, so give them a big number: the game decides when to stop. */
    protected val counterTargetReps = 1000
}

/** Shoulder raise, facing the phone. Uses ShoulderRaiseCounter (hip-shoulder-elbow angle). */
class ShoulderRaiseAnalyzer(s: ExerciseSettings) : ExerciseAnalyzer() {
    private val counter = ShoulderRaiseCounter(
        restAngle = s.restAngle,
        targetAngle = s.targetAngle,
        holdMillis = s.holdMillis,
    ).also { it.targetReps = counterTargetReps }
    override val targetAngle get() = counter.targetAngle
    override val badFormTip = "Keep your shoulders level"

    override fun canSee(p: Person): Boolean =
        p.allVisible(listOf(KP.L_HIP, KP.L_SHOULDER, KP.L_ELBOW)) ||
                p.allVisible(listOf(KP.R_HIP, KP.R_SHOULDER, KP.R_ELBOW))

    override fun countFrame(p: CounterPerson, nowMs: Long) = counter.update(p, 1f, nowMs)
}

/** Seated knee extension, side-on to the phone. Uses KneeExtensionCounter (hip-knee-ankle angle). */
class KneeExtensionAnalyzer(s: ExerciseSettings) : ExerciseAnalyzer() {
    private val counter = KneeExtensionCounter(
        restAngle = s.restAngle,
        targetAngle = s.targetAngle,
        holdMillis = s.holdMillis,
        maxLeanDegrees = s.maxLeanDegrees,
    ).also { it.targetReps = counterTargetReps }
    override val targetAngle get() = counter.targetAngle
    override val badFormTip = "Sit up straight"

    override fun canSee(p: Person): Boolean =
        p.allVisible(listOf(KP.L_HIP, KP.L_KNEE, KP.L_ANKLE)) ||
                p.allVisible(listOf(KP.R_HIP, KP.R_KNEE, KP.R_ANKLE))

    override fun countFrame(p: CounterPerson, nowMs: Long) = counter.update(p, 1f, nowMs)
}