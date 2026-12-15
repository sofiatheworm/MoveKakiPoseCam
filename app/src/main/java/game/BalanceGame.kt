package com.movekaki.posecam.game

import com.movekaki.posecam.pose.KP
import com.movekaki.posecam.pose.Person
import kotlin.math.abs
import kotlin.math.max

/** Where the balance game is up to. */
enum class BalancePhase { READY, BALANCING, FELL, WON }

/** What the balance screen shows. */
data class BalanceState(
    val phase: BalancePhase = BalancePhase.READY,
    /** Seconds left on the timer (15 -> 0). */
    val secondsLeft: Float = BalanceGame.GAME_SECONDS,
    /**
     * How far the centre of gravity is from the standing foot, sideways, in body heights.
     * 0 = perfectly over the foot. Sign = which side (in the picture).
     */
    val lean: Float = 0f,
    /** Tilt of the book stack in degrees (from the lean). */
    val tiltDegrees: Float = 0f,
    /** Share of balancing time spent steady, 0..100. */
    val stability: Int = 0,
    /** Longest time balanced in this visit, in seconds. */
    val bestSeconds: Float = 0f,
    /** When the books fell (System.currentTimeMillis), to animate the fall. */
    val fellAtMillis: Long? = null,
    val message: String = "Stand back so your whole body is in view",
)

/**
 * One-leg balance game with a stack of books on the head.
 *
 * - Lift one foot: the 15 s timer starts.
 * - Centre of gravity (CoG) is estimated from the joints, weighting each body part (head,
 *   upper body, hips and both legs). It should stay above the standing ankle. The sideways gap
 *   between them, divided by body height, is the "lean".
 * - The lean tilts the books. Lean too far for too long, or put the foot down, and they fall.
 * - Last 15 s to win. Put both feet down for a moment to try again.
 *
 * Works with the pose.Person from PoseDetector (pixel coordinates, already mirrored for the
 * front camera). Call update() for every camera frame.
 */
class BalanceGame {
    companion object {
        const val GAME_SECONDS = 15f
        /** |lean| below this counts as steady (green). Make bigger to make the game easier. */
        const val STEADY_LEAN = 0.09f
        /** |lean| above this makes the books slide off. Make bigger to make the game easier. */
        const val FALL_LEAN = 0.18f
        /** How long you may lean past FALL_LEAN before the books fall. */
        const val FALL_GRACE_MS = 600L
        /** How long the foot may touch down (or tracking drop out) before it counts as a fall. */
        const val FOOT_DOWN_GRACE_MS = 500L
        /** Both feet down this long after a fall or a win starts a new try. */
        const val RESTART_MS = 1500L
        private const val TILT_PER_LEAN = 250f
        private const val MAX_TILT = 60f
        private const val MIN_SCORE = 0.4f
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

    /** [person] = the player in this frame (or null). [now] = System.currentTimeMillis(). */
    fun update(person: Person?, now: Long): BalanceState {
        val pose = person?.let { readPose(it) }

        when (phase) {
            BalancePhase.READY -> {
                if (pose == null) return state("Stand back so your whole body is in view", GAME_SECONDS)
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
                    // smooth the lean so the books sway instead of jittering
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
                    endMessage = "You did it! 15 seconds with the books on your head!"
                    return state(endMessage)
                }
                best = max(best, elapsed)
                val msg = when {
                    abs(smoothLean) > FALL_LEAN -> "Whoa! The books are slipping, straighten up!"
                    abs(smoothLean) > STEADY_LEAN -> "Leaning, bring your body back over your standing foot"
                    else -> "Steady, great balance!"
                }
                return state(msg, left)
            }

            BalancePhase.FELL, BalancePhase.WON -> {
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

    /** Is one foot up, and how far is the centre of gravity from the standing foot? */
    private fun readPose(p: Person): Pose? {
        fun ok(i: Int) = p.visible(i, MIN_SCORE)
        if (!ok(KP.L_HIP) || !ok(KP.R_HIP) || !ok(KP.L_ANKLE) || !ok(KP.R_ANKLE)) return null

        val lAnkle = p[KP.L_ANKLE]; val rAnkle = p[KP.R_ANKLE]
        val hipX = (p[KP.L_HIP].x + p[KP.R_HIP].x) / 2
        val hipY = (p[KP.L_HIP].y + p[KP.R_HIP].y) / 2
        val shouldersOk = ok(KP.L_SHOULDER) && ok(KP.R_SHOULDER)
        val shX = if (shouldersOk) (p[KP.L_SHOULDER].x + p[KP.R_SHOULDER].x) / 2 else hipX
        val shY = if (shouldersOk) (p[KP.L_SHOULDER].y + p[KP.R_SHOULDER].y) / 2 else hipY
        val headX = if (ok(KP.NOSE)) p[KP.NOSE].x else shX

        // standing foot = the lower ankle (bigger y, pixels go down)
        val standing = if (lAnkle.y >= rAnkle.y) lAnkle else rAnkle
        val lifted = if (standing === lAnkle) rAnkle else lAnkle
        val legLength = standing.y - hipY
        if (legLength <= 1f) return null
        // a foot counts as lifted when it is clearly higher than the other one
        val oneLegUp = (standing.y - lifted.y) > 0.12f * legLength

        // centre of gravity, sideways, from rough body-part weights:
        // head 8%, upper body 25%, hips 35%, standing leg 16%, lifted leg 16%
        val standingSide = if (standing === lAnkle) 0 else 1
        val standKnee = if (standingSide == 0) KP.L_KNEE else KP.R_KNEE
        val liftKnee = if (standingSide == 0) KP.R_KNEE else KP.L_KNEE
        val standLegX = if (ok(standKnee)) (p[standKnee].x + standing.x) / 2 else standing.x
        val liftLegX = if (ok(liftKnee)) (p[liftKnee].x + lifted.x) / 2 else lifted.x
        val cogX = 0.08f * headX + 0.25f * shX + 0.35f * hipX + 0.16f * standLegX + 0.16f * liftLegX
        val bodyHeight = standing.y - shY
        if (bodyHeight <= 1f) return null
        return Pose(oneLegUp, (cogX - standing.x) / bodyHeight)
    }
}
 