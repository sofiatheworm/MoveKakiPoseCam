package com.movekaki.posecam

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max

/**
 * Seated knee extension rep counter. The phone films the patient from the side.
 *
 * Knee angle = hip -> knee -> ankle (180 = straight leg). The leg with the larger angle counts,
 * so the patient can use either leg. A rep is: knee straightens to [targetAngle] or more,
 * is held there for [holdMillis], then bends back below [restAngle] before the next rep.
 *
 * Form check: the patient should sit upright. If the back leans more than [maxLeanDegrees]
 * away from vertical (shoulder -> hip line), that frame counts as poor form.
 *
 * Live accuracy (every frame) = how far the knee has straightened from [restAngle] towards
 * [targetAngle], times 0.7 if leaning.
 *
 * Accuracy of a rep = percentage of frames during that rep where the patient sat upright.
 * Uses the same RehabState and sessionScore() as the shoulder raise.
 * Call update() from the camera thread only.
 */
class KneeExtensionCounter(
    private val restAngle: Float = 110f,
    val targetAngle: Float = 160f,
    private val holdMillis: Long = 2000L,
    private val maxLeanDegrees: Float = 25f,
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
        if (person == null) return state(0, "Sit side-on to the camera")

        val left = leftKneeAngle(person, aspect)
        val right = rightKneeAngle(person, aspect)
        if (left == null && right == null) {
            return state(0, "Make sure your hip, knee and ankle are visible")
        }
        val angle = max(left ?: -1f, right ?: -1f)
        if (angle > maxAngle) maxAngle = angle

        // Form: is the back upright? Use whichever side's shoulder and hip are visible.
        var formMsg = "Good posture"
        var goodForm = true
        val lean = trunkLean(person, aspect)
        if (lean != null && lean > maxLeanDegrees) {
            formMsg = "Sit up straight!"
            goodForm = false
        }

        // Live accuracy: 0% with the knee bent at rest, 100% at the target angle.
        val rangePart = ((angle - restAngle) / (targetAngle - restAngle)).coerceIn(0f, 1f)
        val live = (100 * rangePart * (if (goodForm) 1f else 0.7f)).toInt()

        // Count form frames while a rep is in progress (knee straightening, rep not yet counted).
        if (stage == "DOWN" && angle >= restAngle) {
            if (startedAtMillis == null) startedAtMillis = System.currentTimeMillis()
            repFrames++
            if (goodForm) repGoodFrames++
        }

        if (angle < restAngle) {
            stage = "DOWN"
            holdStartTime = null
            repFrames = 0; repGoodFrames = 0 // knee bent again: next rep starts fresh
            if (goodForm) formMsg = "Straighten your knee"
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
            holdStartTime = null // bent before the hold finished
            if (goodForm) formMsg = "Straighten a bit more"
        } else if (stage == "HOLD_DONE" && goodForm) {
            formMsg = "Bend your knee to start the next rep"
        }
        return state(angle.toInt(), formMsg, live)
    }

    /** How far the shoulder -> hip line leans from vertical, in degrees, or null if not visible. */
    private fun trunkLean(p: Person, aspect: Float): Float? {
        val k = p.keypoints
        val pairs = listOf(Coco.LEFT_SHOULDER to Coco.LEFT_HIP, Coco.RIGHT_SHOULDER to Coco.RIGHT_HIP)
        val (s, h) = pairs
            .filter { (s, h) -> k[s].score >= KEYPOINT_MIN_SCORE && k[h].score >= KEYPOINT_MIN_SCORE }
            .maxByOrNull { (s, h) -> k[s].score + k[h].score } ?: return null
        val dx = (k[s].x - k[h].x) * aspect
        val dy = k[h].y - k[s].y // positive when the shoulder is above the hip
        return Math.toDegrees(atan2(abs(dx).toDouble(), dy.toDouble())).toFloat()
    }
}