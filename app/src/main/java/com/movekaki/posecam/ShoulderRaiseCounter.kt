package com.movekaki.posecam

import kotlin.math.abs
import kotlin.math.max

/** What the screen shows for an exercise. */
data class RehabState(
    val reps: Int = 0,
    val targetReps: Int = 10,
    val stage: String = "DOWN",
    val angle: Int = 0,
    val formMessage: String = "Position yourself in frame",
    /** Form accuracy of the last finished rep, 0..100, or null before the first rep. */
    val lastRepAccuracy: Int? = null,
    /** Average form accuracy over all reps so far, 0..100, or null before the first rep. */
    val averageAccuracy: Int? = null,
    /** True once reps reaches targetReps. */
    val setComplete: Boolean = false,
    /** Live accuracy for this frame, 0..100: how close the arm is to the target angle, minus a penalty for uneven shoulders. */
    val liveAccuracy: Int = 0,
    /** Accuracy of every finished rep in this set, 0..100 each. */
    val repAccuracies: List<Int> = emptyList(),
    /** Highest arm angle reached during this set, in degrees. */
    val maxAngle: Int = 0,
    /** Wall-clock time (System.currentTimeMillis) when the first rep started, or null before that. */
    val startedAtMillis: Long? = null,
    /**
     * Range of motion 0..100 for the score, if the counter works it out itself (GeneralAnalyzer,
     * because some exercises bend a joint so the angle goes down). Null = maxAngle / target angle.
     */
    val rangePercent: Int? = null,
)

/** The three parts of a session score, each 0..100, and the weighted total. */
data class SessionScore(val form: Int, val reps: Int, val range: Int, val total: Int)

/**
 * Session score out of 100 = 50% form + 30% reps + 20% range of motion.
 * - form  = average rep accuracy (0..100)
 * - reps  = reps done / target reps, capped at 100%
 * - range = highest arm angle / target angle, capped at 100%
 *           (or rangePercent, for exercises checked by GeneralAnalyzer)
 * The website should use this same formula if it ever needs to recalculate a score.
 */
fun sessionScore(state: RehabState, targetAngle: Float): SessionScore {
    val form = state.averageAccuracy ?: 0
    val reps = if (state.targetReps <= 0) 0
    else (100 * state.reps / state.targetReps).coerceIn(0, 100)
    val range = state.rangePercent?.coerceIn(0, 100)
        ?: if (targetAngle <= 0f) 0 else (100 * state.maxAngle / targetAngle).toInt().coerceIn(0, 100)
    val total = Math.round(0.5 * form + 0.3 * reps + 0.2 * range).toInt()
    return SessionScore(form, reps, range, total)
}

/**
 * Shoulder raise (abduction) rep counter, ported from the team's Python script.
 *
 * Angle = hip -> shoulder -> elbow (COCO 11-5-7 on the left, 12-6-8 on the right); the larger
 * of the two sides counts. A rep is: arm goes above [targetAngle], is held there for
 * [holdMillis], then comes back below [restAngle] before the next rep can start.
 *
 * Live accuracy (every frame) = arm angle / target angle, capped at 100%, times 0.7 if the
 * shoulders are not level. It climbs from 0% to 100% as the arm is raised.
 *
 * Accuracy of a rep = percentage of frames during that rep (from the arm leaving the rest
 * position until the rep is counted) where the shoulders were level. Session accuracy =
 * average over the reps done.
 *
 * Counting stops once [targetReps] is reached. Call update() from the camera thread only.
 */
class ShoulderRaiseCounter(
    private val restAngle: Float = 35f,
    val targetAngle: Float = 85f,
    private val holdMillis: Long = 1500L,
    private val maxShoulderTilt: Float = 0.12f, // difference in shoulder height, as a fraction of frame height
) {
    /** Set from the UI thread. */
    @Volatile var targetReps: Int = 10

    private var reps = 0
    private var stage = "DOWN"
    private var holdStartTime: Long? = null

    // Accuracy tracking for the rep in progress
    private var repFrames = 0
    private var repGoodFrames = 0
    private val repAccuracies = mutableListOf<Int>()

    // Set-level tracking, saved to the database when the set ends
    private var maxAngle = 0f
    private var startedAtMillis: Long? = null

    fun reset() {
        reps = 0; stage = "DOWN"; holdStartTime = null
        repFrames = 0; repGoodFrames = 0
        repAccuracies.clear()
        maxAngle = 0f; startedAtMillis = null
    }

    private fun state(angle: Int, msg: String, live: Int = 0) = RehabState(
        reps = reps,
        targetReps = targetReps,
        stage = stage,
        angle = angle,
        formMessage = msg,
        lastRepAccuracy = repAccuracies.lastOrNull(),
        averageAccuracy = if (repAccuracies.isEmpty()) null else repAccuracies.average().toInt(),
        setComplete = reps >= targetReps,
        liveAccuracy = live,
        repAccuracies = repAccuracies.toList(),
        maxAngle = maxAngle.toInt(),
        startedAtMillis = startedAtMillis,
    )

    /**
     * Updates the counter with one frame. [aspect] = frame width / height.
     * [nowMillis] should be a monotonic clock, e.g. SystemClock.uptimeMillis().
     */
    fun update(person: Person?, aspect: Float, nowMillis: Long): RehabState {
        if (reps >= targetReps) return state(0, "Set complete! Well done")
        if (person == null) return state(0, "Position yourself in frame")
        val k = person.keypoints

        var formMsg = "Good posture"
        var goodForm = true
        val ls = k[Coco.LEFT_SHOULDER]; val rs = k[Coco.RIGHT_SHOULDER]
        if (ls.score > 0.5f && rs.score > 0.5f && abs(ls.y - rs.y) > maxShoulderTilt) {
            formMsg = "Keep shoulders level!"
            goodForm = false
        }

        // Hip is allowed a slightly lower score (0.4) than shoulder/elbow (0.5), as in the original.
        fun sideAngle(hip: Int, shoulder: Int, elbow: Int): Float? {
            if (k[hip].score <= 0.4f || k[shoulder].score <= 0.5f || k[elbow].score <= 0.5f) return null
            return angleAt(k[hip], k[shoulder], k[elbow], aspect)
        }
        val left = sideAngle(Coco.LEFT_HIP, Coco.LEFT_SHOULDER, Coco.LEFT_ELBOW)
        val right = sideAngle(Coco.RIGHT_HIP, Coco.RIGHT_SHOULDER, Coco.RIGHT_ELBOW)
        if (left == null && right == null) {
            return state(0, "Step back so hips & arms are visible")
        }
        val angle = max(left ?: -1f, right ?: -1f)
        if (angle > maxAngle) maxAngle = angle

        // Live accuracy: rises with the arm, 100% at the target angle; uneven shoulders cost 30%.
        val rangePart = (angle / targetAngle).coerceIn(0f, 1f)
        val live = (100 * rangePart * (if (goodForm) 1f else 0.7f)).toInt()

        // Count form frames while a rep is in progress (arm up from rest, rep not yet counted).
        if (stage == "DOWN" && angle >= restAngle) {
            if (startedAtMillis == null) startedAtMillis = System.currentTimeMillis()
            repFrames++
            if (goodForm) repGoodFrames++
        }

        if (angle < restAngle) {
            stage = "DOWN"
            holdStartTime = null
            repFrames = 0; repGoodFrames = 0 // arm back at rest: next rep starts fresh
        } else if (angle >= targetAngle && stage == "DOWN") {
            val start = holdStartTime ?: nowMillis.also { holdStartTime = it }
            val elapsed = nowMillis - start
            if (elapsed >= holdMillis) {
                stage = "HOLD_DONE"
                reps++
                repAccuracies.add(if (repFrames == 0) 100 else 100 * repGoodFrames / repFrames)
                formMsg = if (reps >= targetReps) "Set complete! Well done" else "Great rep! Lower slowly"
            } else if (goodForm) {
                formMsg = "Hold steady: %.1fs".format((holdMillis - elapsed) / 1000.0)
            }
        } else if (angle < targetAngle && stage == "DOWN") {
            holdStartTime = null // dropped below target before the hold finished
            if (goodForm) formMsg = "Raise your arms higher"
        } else if (stage == "HOLD_DONE" && goodForm) {
            formMsg = "Lower your arms to start the next rep"
        }
        return state(angle.toInt(), formMsg, live)
    }

    /** Angle at b (degrees, 0..180), corrected for the frame's aspect ratio. */
    private fun angleAt(a: Keypoint, b: Keypoint, c: Keypoint, aspect: Float): Float {
        val r1 = Math.atan2((c.y - b.y).toDouble(), ((c.x - b.x) * aspect).toDouble())
        val r2 = Math.atan2((a.y - b.y).toDouble(), ((a.x - b.x) * aspect).toDouble())
        var deg = abs(Math.toDegrees(r1 - r2))
        if (deg > 180.0) deg = 360.0 - deg
        return deg.toFloat()
    }
}