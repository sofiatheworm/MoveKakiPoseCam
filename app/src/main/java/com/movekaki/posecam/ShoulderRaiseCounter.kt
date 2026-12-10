package com.movekaki.posecam

import kotlin.math.abs
import kotlin.math.max

/** What the screen shows for an exercise. */
data class RehabState(
    val reps: Int = 0,
    val stage: String = "DOWN",
    val angle: Int = 0,
    val formMessage: String = "Position yourself in frame",
)

/**
 * Shoulder raise (abduction) rep counter, ported from the team's Python script.
 *
 * Angle = hip -> shoulder -> elbow (COCO 11-5-7 on the left, 12-6-8 on the right); the larger
 * of the two sides counts. A rep is: arm goes above [targetAngle], is held there for
 * [holdMillis], then comes back below [restAngle] before the next rep can start.
 *
 * It only needs a [Person] from [PoseDetector], so it does not care which model or input size
 * is used. Not thread-safe: call it from the camera analysis thread only.
 */
class ShoulderRaiseCounter(
    private val restAngle: Float = 35f,
    private val targetAngle: Float = 85f,
    private val holdMillis: Long = 1500L,
    private val maxShoulderTilt: Float = 0.12f, // difference in shoulder height, as a fraction of frame height
) {
    private var reps = 0
    private var stage = "DOWN"
    private var holdStartTime: Long? = null

    fun reset() {
        reps = 0; stage = "DOWN"; holdStartTime = null
    }

    /**
     * Updates the counter with one frame. [aspect] = frame width / height.
     * [nowMillis] should be a monotonic clock, e.g. SystemClock.uptimeMillis().
     */
    fun update(person: Person?, aspect: Float, nowMillis: Long): RehabState {
        if (person == null) return RehabState(reps, stage, 0, "Position yourself in frame")
        val k = person.keypoints

        var formMsg = "Good posture"
        val ls = k[Coco.LEFT_SHOULDER]; val rs = k[Coco.RIGHT_SHOULDER]
        if (ls.score > 0.5f && rs.score > 0.5f && abs(ls.y - rs.y) > maxShoulderTilt) {
            formMsg = "Keep shoulders level!"
        }

        // Hip is allowed a slightly lower score (0.4) than shoulder/elbow (0.5), as in the original.
        fun sideAngle(hip: Int, shoulder: Int, elbow: Int): Float? {
            if (k[hip].score <= 0.4f || k[shoulder].score <= 0.5f || k[elbow].score <= 0.5f) return null
            return angleAt(k[hip], k[shoulder], k[elbow], aspect)
        }
        val left = sideAngle(Coco.LEFT_HIP, Coco.LEFT_SHOULDER, Coco.LEFT_ELBOW)
        val right = sideAngle(Coco.RIGHT_HIP, Coco.RIGHT_SHOULDER, Coco.RIGHT_ELBOW)
        if (left == null && right == null) {
            return RehabState(reps, stage, 0, "Step back so hips & arms are visible")
        }
        val angle = max(left ?: -1f, right ?: -1f)

        if (angle < restAngle) {
            stage = "DOWN"
            holdStartTime = null
        } else if (angle >= targetAngle && stage == "DOWN") {
            val start = holdStartTime ?: nowMillis.also { holdStartTime = it }
            val elapsed = nowMillis - start
            if (elapsed >= holdMillis) {
                stage = "HOLD_DONE"
                reps++
                formMsg = "Great rep! Lower slowly"
            } else {
                formMsg = "Hold steady: %.1fs".format((holdMillis - elapsed) / 1000.0)
            }
        } else if (angle < targetAngle && stage == "DOWN") {
            holdStartTime = null // dropped below target before the hold finished
        } else if (stage == "HOLD_DONE" && formMsg == "Good posture") {
            formMsg = "Lower your arms to start the next rep"
        }
        return RehabState(reps, stage, angle.toInt(), formMsg)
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
