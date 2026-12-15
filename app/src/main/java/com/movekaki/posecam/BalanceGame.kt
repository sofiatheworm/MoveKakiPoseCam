package com.movekaki.posecam

import kotlin.math.abs
import kotlin.math.max

/** Where the balance game is up to. */
enum class BalancePhase { READY, BALANCING, FELL, WON }

/** What the screen shows for the balance game. */
data class BalanceState(
    val phase: BalancePhase = BalancePhase.READY,
    /** Seconds left on the timer while balancing (15 → 0). */
    val secondsLeft: Float = BalanceGame.GAME_SECONDS,
    /**
     * How far the centre of gravity is from the standing foot, sideways, in body heights.
     * Negative = leaning to the image's left, positive = to the image's right. 0 = perfect.
     */
    val lean: Float = 0f,
    /** Tilt of the book stack in degrees, from the lean. Positive tilts towards the image's right. */
    val tiltDegrees: Float = 0f,
    /** Percentage of balancing time spent steady (small lean), 0..100. */
    val stability: Int = 0,
    /** Longest time balanced so far this session, in seconds. */
    val bestSeconds: Float = 0f,
    /** uptimeMillis when the books fell, to animate the fall. */
    val fellAtMillis: Long? = null,
    val message: String = "Stand side-on or facing the camera, whole body in view",
)

/**
 * One-leg balance game.
 *
 * - Lift one foot: the timer (15 s) starts.
 * - Centre of gravity (CoG) is estimated from the body keypoints: the average of the hip
 *   centre (most of the weight), shoulder centre and head. It should stay above the standing
 *   ankle. The sideways distance between them, divided by body height, is the "lean".
 * - The lean tilts the stack of books on the head. Lean too far for too long, or put the
 *   foot down, and the books fall.
 * - Survive 15 s to win. Put both feet down to start a new try.
 *
 * Call update() from the camera thread only.
 */
class BalanceGame {
    companion object {
        const val GAME_SECONDS = 15f
        /** |lean| below this counts as steady (green). */
        const val STEADY_LEAN = 0.07f
        /** |lean| above this makes the books start to slide. */
        const val FALL_LEAN = 0.16f
        /** How long you may lean past FALL_LEAN before the books fall. */
        const val FALL_GRACE_MS = 600L
        /** How long the foot may touch down (or tracking drop out) before it counts as a fall. */
        const val FOOT_DOWN_GRACE_MS = 500L
        /** Both feet down this long after a fall/win starts a new try. */
        const val RESTART_MS = 1500L
        /** Stack tilt in degrees per unit of lean. */
        private const val TILT_PER_LEAN = 250f
        private const val MAX_TILT = 60f
    }

    private var phase = BalancePhase.READY
    private var startMillis = 0L
    private var lastUpMillis = 0L
    private var overLeanSince: Long? = null
    private var bothDownSince: Long? = null
    private var fellAt: Long? = null
    private var finalSecondsLeft = GAME_SECONDS
    private var smoothLean = 0f
    private var frames = 0
    private var steadyFrames = 0
    private var best = 0f
    private var endMessage = ""

    fun reset() {
        phase = BalancePhase.READY
        overLeanSince = null; bothDownSince = null; fellAt = null
        finalSecondsLeft = GAME_SECONDS
        smoothLean = 0f; frames = 0; steadyFrames = 0
    }

    private fun stabilityPct() = if (frames == 0) 0 else 100 * steadyFrames / frames
    private fun tilt(lean: Float) = (lean * TILT_PER_LEAN).coerceIn(-MAX_TILT, MAX_TILT)

    private fun state(msg: String, secondsLeft: Float = finalSecondsLeft) = BalanceState(
        phase = phase,
        secondsLeft = secondsLeft,
        lean = smoothLean,
        tiltDegrees = if (phase == BalancePhase.BALANCING || phase == BalancePhase.FELL) tilt(smoothLean) else 0f,
        stability = stabilityPct(),
        bestSeconds = best,
        fellAtMillis = fellAt,
        message = msg,
    )

    /** [aspect] = frame width / height. [now] = SystemClock.uptimeMillis(). */
    fun update(person: Person?, aspect: Float, now: Long): BalanceState {
        val pose = person?.let { readPose(it, aspect) }

        when (phase) {
            BalancePhase.READY -> {
                if (pose == null) return state("Step back so your whole body is in view", GAME_SECONDS)
                smoothLean = pose.lean
                if (pose.oneLegUp) {
                    phase = BalancePhase.BALANCING
                    startMillis = now; lastUpMillis = now
                    overLeanSince = null
                    frames = 0; steadyFrames = 0
                    return state("Balance! Keep the books on your head", GAME_SECONDS)
                }
                return state("Lift one foot off the floor to start", GAME_SECONDS)
            }

            BalancePhase.BALANCING -> {
                val elapsed = (now - startMillis) / 1000f
                val left = (GAME_SECONDS - elapsed).coerceAtLeast(0f)

                if (pose != null && pose.oneLegUp) {
                    lastUpMillis = now
                    // Smooth the lean so the books sway instead of jittering.
                    smoothLean += 0.35f * (pose.lean - smoothLean)
                    frames++
                    if (abs(smoothLean) < STEADY_LEAN) steadyFrames++

                    if (abs(smoothLean) > FALL_LEAN) {
                        val since = overLeanSince ?: now.also { overLeanSince = it }
                        if (now - since > FALL_GRACE_MS) return fall(now, left, "You leaned too far, the books fell!")
                    } else {
                        overLeanSince = null
                    }
                } else if (now - lastUpMillis > FOOT_DOWN_GRACE_MS) {
                    return fall(now, left, "Foot touched down, the books fell!")
                }

                if (left <= 0f) {
                    phase = BalancePhase.WON
                    finalSecondsLeft = 0f
                    best = max(best, GAME_SECONDS)
                    endMessage = "You did it! 15 seconds with the books on your head"
                    return state(endMessage)
                }
                best = max(best, elapsed)
                val msg = when {
                    abs(smoothLean) > FALL_LEAN -> "Whoa! Books slipping, straighten up!"
                    abs(smoothLean) > STEADY_LEAN -> "Leaning, bring your body back over your standing foot"
                    else -> "Steady, great balance!"
                }
                return state(msg, left)
            }

            BalancePhase.FELL, BalancePhase.WON -> {
                // Both feet down for a moment starts a new try.
                if (pose != null && !pose.oneLegUp) {
                    val since = bothDownSince ?: now.also { bothDownSince = it }
                    if (now - since > RESTART_MS) {
                        reset()
                        return state("Lift one foot off the floor to start", GAME_SECONDS)
                    }
                } else {
                    bothDownSince = null
                }
                return state("$endMessage\nPut both feet down to try again")
            }
        }
    }

    private fun fall(now: Long, left: Float, msg: String): BalanceState {
        phase = BalancePhase.FELL
        fellAt = now
        finalSecondsLeft = left
        bothDownSince = null
        endMessage = msg
        return state("$msg\nPut both feet down to try again")
    }

    private class Pose(val oneLegUp: Boolean, val lean: Float)

    /** Works out whether one foot is up and how far the centre of gravity is from the standing foot. */
    private fun readPose(p: Person, aspect: Float): Pose? {
        val k = p.keypoints
        fun ok(i: Int) = k[i].score >= 0.4f
        if (!ok(Coco.LEFT_HIP) || !ok(Coco.RIGHT_HIP) || !ok(Coco.LEFT_ANKLE) || !ok(Coco.RIGHT_ANKLE)) return null

        val lAnkle = k[Coco.LEFT_ANKLE]; val rAnkle = k[Coco.RIGHT_ANKLE]
        val hipX = (k[Coco.LEFT_HIP].x + k[Coco.RIGHT_HIP].x) / 2
        val hipY = (k[Coco.LEFT_HIP].y + k[Coco.RIGHT_HIP].y) / 2
        val shouldersOk = ok(Coco.LEFT_SHOULDER) && ok(Coco.RIGHT_SHOULDER)
        val shX = if (shouldersOk) (k[Coco.LEFT_SHOULDER].x + k[Coco.RIGHT_SHOULDER].x) / 2 else hipX
        val shY = if (shouldersOk) (k[Coco.LEFT_SHOULDER].y + k[Coco.RIGHT_SHOULDER].y) / 2 else hipY
        val headX = if (ok(Coco.NOSE)) k[Coco.NOSE].x else shX

        // Standing foot = the lower ankle (bigger y). Leg length = hip to standing ankle.
        val standing = if (lAnkle.y >= rAnkle.y) lAnkle else rAnkle
        val lifted = if (standing === lAnkle) rAnkle else lAnkle
        val legLength = standing.y - hipY
        if (legLength <= 0.05f) return null
        // A foot counts as lifted when it is clearly higher than the other one.
        val oneLegUp = (standing.y - lifted.y) > 0.12f * legLength

        // Centre of gravity, sideways: mostly the hips, then the trunk and the head.
        val cogX = 0.6f * hipX + 0.3f * shX + 0.1f * headX
        val bodyHeight = standing.y - shY
        if (bodyHeight <= 0.05f) return null
        // x is scaled by the aspect ratio so the lean is in real proportions.
        val lean = (cogX - standing.x) * aspect / bodyHeight
        return Pose(oneLegUp, lean)
    }
}