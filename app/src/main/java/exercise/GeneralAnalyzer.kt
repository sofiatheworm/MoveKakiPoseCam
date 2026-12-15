package com.movekaki.posecam.exercise

import com.movekaki.posecam.RehabState
import com.movekaki.posecam.data.Exercise
import com.movekaki.posecam.data.ExerciseSettings
import com.movekaki.posecam.data.KEYPOINT_NAMES
import com.movekaki.posecam.pose.KP
import com.movekaki.posecam.pose.Person
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.sqrt
import com.movekaki.posecam.Person as CounterPerson

/**
 * One general checker for any exercise the physio made on the website.
 * The rules come from the database (exercise.detection), so a new exercise needs no new code.
 *
 * Uses the first angle rule: the angle at the middle point of its three keypoints,
 * e.g. ["right_hip", "right_knee", "right_ankle"] = knee angle.
 *
 * One rep:
 *   RESTING   angle inside the start range (startMin..startMax)
 *   MOVING    left the start range, on the way to the target
 *   AT_TARGET inside the target range (targetMin..targetMax), held for holdSeconds
 *   RETURNING left the target, on the way back; the rep counts when it is back in the start range
 *
 * A rep is good (a paddle stroke in the game) unless something went wrong:
 *   angle_below_target  went back without reaching the target
 *   not_held            left the target before holdSeconds
 *   trunk_lean          leaned more than maxTrunkLean degrees
 *   too_fast            the whole rep took less than 60% of tempoSeconds
 * The tip shown for a bad rep is the physio's correction message for that mistake, if there is one.
 *
 * Works for both directions: lifting (target angle bigger than rest, e.g. knee straightening)
 * and bending (target smaller than rest, e.g. elbow curl). With side "both", whichever side
 * is moving more is used, so the patient can use either arm or leg.
 *
 * Leg joints facing the camera (e.g. knee raise): when the thigh comes up towards the phone it
 * looks shorter in the picture, and in 2D the hip, knee and ankle still look like a straight line.
 * So for angles made only of shoulder / hip / knee / ankle points, the depth of each leg bone is
 * estimated from how much shorter it looks than its full length (see legDepth), and the angle is
 * measured in 3D. Side-on to the camera nothing is shortened, so it gives the normal 2D angle.
 */
class GeneralAnalyzer(private val exercise: Exercise, settings: ExerciseSettings) : ExerciseAnalyzer() {

    private enum class Phase { RESTING, MOVING, AT_TARGET, RETURNING }

    private companion object {
        /** TUNE: how slowly the remembered full leg length is forgotten, per frame (1 = never). */
        const val LENGTH_FORGET = 0.9995f
        /** TUNE: a bone that looks at least this share of its full length counts as flat to the camera. */
        const val SHORT_OK = 0.92f
    }

    private val d = exercise.detection
    private val rule = d.angles.first()
    private val startMin = rule.startMin.toFloat()
    private val startMax = rule.startMax.toFloat()
    // this patient's override (if the physio set one) is already in settings.targetAngle
    private val targetMin = settings.targetAngle.takeIf { it > 0f } ?: rule.targetMin.toFloat()
    private val targetMax = settings.targetAngleMax ?: rule.targetMax.toFloat()
    private val holdMs = ((d.holdSeconds ?: 0.0) * 1000).toLong()
    private val tempoMs = d.tempoSeconds?.let { (it * 1000).toLong() }
    private val maxLean = d.maxTrunkLean?.toFloat()

    /** True if the target angle is bigger than the resting angle (lifting / straightening). */
    private val up = targetMin > startMax
    /** Edge of the start range nearest the target, and edge of the target nearest the start. */
    private val startEdge = if (up) startMax else startMin
    private val targetEdge = if (up) targetMin else targetMax

    override val targetAngle: Float get() = targetEdge
    override val badFormTip = "Go a bit further"

    // which keypoint sets to try: the rule's own, and the other side's mirror image
    private val sides: List<List<Int>> = run {
        val own = rule.keypoints.map { KEYPOINT_NAMES.indexOf(it) }
        val mirror = rule.keypoints.map { KEYPOINT_NAMES.indexOf(mirrorName(it)) }
        when (d.side) {
            "left" -> listOf(if (rule.keypoints[1].startsWith("left")) own else mirror)
            "right" -> listOf(if (rule.keypoints[1].startsWith("right")) own else mirror)
            else -> listOf(own, mirror).distinct()
        }
    }

    // ---- state ----
    private var phase = Phase.RESTING
    private var reps = 0
    private val repAccuracies = mutableListOf<Int>()
    private var repStartedAt = 0L
    private var targetReachedAt = 0L
    private var held = false
    private var repLean = false
    private var repBestProgress = 0f
    private var setBestProgress = 0f
    private var bestAngle: Float? = null       // furthest towards the target in the whole set
    private var startedAt: Long? = null
    private var tip = badFormTip
    private var lastMessage = "Position yourself in frame"

    override val rangePercent: Int get() = (setBestProgress * 100).toInt().coerceIn(0, 100)

    override fun lastRepTip(): String = tip

    override fun canSee(p: Person): Boolean = sides.any { ids -> p.allVisible(ids) }

    override fun countFrame(p: CounterPerson, nowMs: Long): RehabState {
        updateLegLengths(p)
        // the side that is furthest towards the target
        val angle = sides.mapNotNull { ids -> angleAt(p, ids) }.maxByOrNull { progress(it) }
            ?: return snapshot(0f, lastMessage)
        val prog = progress(angle)
        val inStart = angle in startMin..startMax
        val inTarget = angle in minOf(targetMin, targetMax)..maxOf(targetMin, targetMax) ||
                (if (up) angle >= targetMin else angle <= targetMax)   // going past the target is fine
        var message = "Good posture"

        // trunk lean, only checked while moving
        val lean = trunkLean(p)
        val leaning = maxLean != null && lean != null && lean > maxLean && phase != Phase.RESTING
        if (leaning) {
            repLean = true
            message = correction("trunk_lean") ?: "Sit up straight"
        }

        when (phase) {
            Phase.RESTING -> if (!inStart && prog > 0f) {
                repStartedAt = nowMs
                if (startedAt == null) startedAt = nowMs
                held = false; repLean = leaning; repBestProgress = 0f
                // a fast movement can jump straight into the target between two camera frames
                if (inTarget) { phase = Phase.AT_TARGET; targetReachedAt = nowMs } else phase = Phase.MOVING
            }
            Phase.MOVING -> when {
                inTarget -> { phase = Phase.AT_TARGET; targetReachedAt = nowMs }
                inStart -> {
                    // came back without reaching the target. Tiny wobbles near the start don't count.
                    if (maxOf(repBestProgress, prog) >= 0.3f) {
                        finishRep(accuracy = (repBestProgress * 60).toInt(), tipFor = "angle_below_target")
                        message = tip
                    }
                    phase = Phase.RESTING
                }
            }
            Phase.AT_TARGET -> {
                if (nowMs - targetReachedAt >= holdMs) held = true
                if (!inTarget && inStart) {
                    // came all the way back between two camera frames
                    if (completeRep(nowMs)) message = tip
                    phase = Phase.RESTING
                } else if (!inTarget) {
                    phase = Phase.RETURNING
                } else if (!held && holdMs > 0) {
                    message = "Hold steady: %.1fs".format((holdMs - (nowMs - targetReachedAt)) / 1000.0)
                }
            }
            Phase.RETURNING -> when {
                inStart -> {
                    if (completeRep(nowMs)) message = tip
                    phase = Phase.RESTING
                }
                inTarget -> phase = Phase.AT_TARGET   // went back up into the target
            }
        }

        repBestProgress = maxOf(repBestProgress, prog)
        if (prog > setBestProgress) {
            setBestProgress = prog
        }
        bestAngle = bestAngle?.let { if (up) maxOf(it, angle) else minOf(it, angle) } ?: angle
        lastMessage = message
        val live = (prog * 100 * (if (leaning) 0.7f else 1f)).toInt().coerceIn(0, 100)
        return snapshot(angle, message, live)
    }

    /** A rep that reached the target is finished. Returns true if something was wrong with it. */
    private fun completeRep(nowMs: Long): Boolean {
        val tooFast = tempoMs != null && nowMs - repStartedAt < tempoMs * 0.6
        var acc = 100
        var why: String? = null
        if (tooFast) { acc -= 35; why = "too_fast" }
        if (!held && holdMs > 0) { acc -= 35; why = "not_held" }
        if (repLean) { acc -= 35; why = "trunk_lean" }
        finishRep(acc.coerceIn(0, 100), why)
        return why != null
    }

    private fun finishRep(accuracy: Int, tipFor: String?) {
        reps++
        repAccuracies += accuracy
        tip = when (tipFor) {
            null -> badFormTip
            "angle_below_target" -> correction(tipFor) ?: "Go a bit further"
            "trunk_lean" -> correction(tipFor) ?: "Sit up straight"
            "not_held" -> correction(tipFor) ?: "Hold a little longer"
            "too_fast" -> correction(tipFor) ?: "Slow down a little"
            else -> correction(tipFor) ?: badFormTip
        }
    }

    private fun snapshot(angle: Float, message: String, live: Int = 0) = RehabState(
        reps = reps,
        targetReps = 1000,
        stage = phase.name,
        angle = angle.toInt(),
        formMessage = message,
        lastRepAccuracy = repAccuracies.lastOrNull(),
        averageAccuracy = if (repAccuracies.isEmpty()) null else repAccuracies.average().toInt(),
        liveAccuracy = live,
        repAccuracies = repAccuracies.toList(),
        // furthest the joint got towards the target (the smallest angle for bending exercises)
        maxAngle = (bestAngle ?: 0f).toInt(),
        startedAtMillis = startedAt,
        rangePercent = (setBestProgress * 100).toInt().coerceIn(0, 100),
    )

    /** The physio's message for this mistake, from the database. */
    private fun correction(type: String): String? =
        d.corrections.firstOrNull { it.`when` == type }?.message?.takeIf { it.isNotBlank() }

    /** 0 at the edge of the resting range, 1 at the target. */
    private fun progress(angle: Float): Float {
        val span = targetEdge - startEdge
        if (span == 0f) return 0f
        return ((angle - startEdge) / span).coerceIn(0f, 1f)
    }

    // ---- leg depth (for knee raises and other leg moves facing the camera) ----

    /** Full length of each leg bone seen so far, as a share of the trunk length. [0] = left, [1] = right. */
    private val thighRatio = FloatArray(2)
    private val shinRatio = FloatArray(2)

    /** Trunk length (shoulder centre to hip centre). It hardly changes in the picture when the leg moves. */
    private fun trunkLength(p: CounterPerson): Float? {
        fun mid(l: Int, r: Int): Pair<Float, Float>? {
            val pts = listOf(l, r).mapNotNull { i -> p.keypoints.getOrNull(i)?.takeIf { it.score >= KP.MIN_SCORE } }
            if (pts.isEmpty()) return null
            return pts.map { it.x }.average().toFloat() to pts.map { it.y }.average().toFloat()
        }
        val (sx, sy) = mid(KP.L_SHOULDER, KP.R_SHOULDER) ?: return null
        val (hx, hy) = mid(KP.L_HIP, KP.R_HIP) ?: return null
        val len = sqrt((sx - hx) * (sx - hx) + (sy - hy) * (sy - hy))
        return len.takeIf { it > 1e-4f }
    }

    private fun dist2d(p: CounterPerson, i: Int, j: Int): Float? {
        val a = p.keypoints.getOrNull(i)?.takeIf { it.score >= KP.MIN_SCORE } ?: return null
        val b = p.keypoints.getOrNull(j)?.takeIf { it.score >= KP.MIN_SCORE } ?: return null
        return sqrt((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y))
    }

    /**
     * Remembers the longest each leg bone has looked (standing straight = full length).
     * It slowly forgets, so one bad frame doesn't spoil it for the whole game.
     */
    private fun updateLegLengths(p: CounterPerson) {
        val trunk = trunkLength(p) ?: return
        for (side in 0..1) {
            val hip = if (side == 0) KP.L_HIP else KP.R_HIP
            val knee = if (side == 0) KP.L_KNEE else KP.R_KNEE
            val ankle = if (side == 0) KP.L_ANKLE else KP.R_ANKLE
            dist2d(p, hip, knee)?.let { thighRatio[side] = max(it / trunk, thighRatio[side] * LENGTH_FORGET) }
            dist2d(p, knee, ankle)?.let { shinRatio[side] = max(it / trunk, shinRatio[side] * LENGTH_FORGET) }
        }
    }

    /**
     * How far a bone points towards (or away from) the camera, from how much shorter it looks
     * than its full length. Small differences (up to SHORT_OK) are treated as no depth, so
     * normal wobble in the tracking doesn't look like a bent leg.
     */
    private fun legDepth(seen: Float, full: Float): Float {
        if (full <= 0f) return 0f
        val f = (seen / (full * SHORT_OK)).coerceAtMost(1f)
        return full * sqrt(1f - f * f)
    }

    /**
     * Angle at the middle point in 3D, for angles made of shoulder / hip / knee / ankle on one side.
     * Depth of each point (towards the camera = +): shoulder and hip 0, knee = thigh depth (the
     * thigh comes forward), ankle = knee depth minus shin depth (the foot tucks back under the knee).
     * Returns null when it can't be used (other joints, or the trunk isn't visible).
     */
    private fun legAngle3d(p: CounterPerson, ids: List<Int>): Float? {
        val left = listOf(KP.L_SHOULDER, KP.L_HIP, KP.L_KNEE, KP.L_ANKLE)
        val right = listOf(KP.R_SHOULDER, KP.R_HIP, KP.R_KNEE, KP.R_ANKLE)
        val side = when {
            left.containsAll(ids) -> 0
            right.containsAll(ids) -> 1
            else -> return null
        }
        val chain = if (side == 0) left else right
        val trunk = trunkLength(p) ?: return null
        val hip = chain[1]; val knee = chain[2]; val ankle = chain[3]
        val thighDepth = dist2d(p, hip, knee)?.let { legDepth(it, thighRatio[side] * trunk) } ?: 0f
        val shinDepth = dist2d(p, knee, ankle)?.let { legDepth(it, shinRatio[side] * trunk) } ?: 0f
        fun z(i: Int) = when (i) {
            knee -> thighDepth
            ankle -> thighDepth - shinDepth
            else -> 0f
        }
        val (a, b, c) = ids.map { p.keypoints[it] }
        val v1x = a.x - b.x; val v1y = a.y - b.y; val v1z = z(ids[0]) - z(ids[1])
        val v2x = c.x - b.x; val v2y = c.y - b.y; val v2z = z(ids[2]) - z(ids[1])
        val m = sqrt(v1x * v1x + v1y * v1y + v1z * v1z) * sqrt(v2x * v2x + v2y * v2y + v2z * v2z)
        if (m < 1e-8f) return null
        val cos = ((v1x * v2x + v1y * v2y + v1z * v2z) / m).coerceIn(-1f, 1f)
        return Math.toDegrees(kotlin.math.acos(cos).toDouble()).toFloat()
    }

    /** Angle in degrees at the middle point, or null if a point isn't visible. */
    private fun angleAt(p: CounterPerson, ids: List<Int>): Float? {
        val pts = ids.map { p.keypoints.getOrNull(it) ?: return null }
        if (pts.any { it.score < KP.MIN_SCORE }) return null
        legAngle3d(p, ids)?.let { return it }
        val (a, b, c) = pts
        val ab = atan2((a.y - b.y).toDouble(), (a.x - b.x).toDouble())
        val cb = atan2((c.y - b.y).toDouble(), (c.x - b.x).toDouble())
        var deg = Math.toDegrees(abs(ab - cb))
        if (deg > 180) deg = 360 - deg
        return deg.toFloat()
    }

    /** How far the trunk leans from upright, in degrees, using whichever shoulders/hips are visible. */
    private fun trunkLean(p: CounterPerson): Float? {
        fun mid(l: Int, r: Int): Pair<Float, Float>? {
            val pts = listOf(l, r).mapNotNull { i -> p.keypoints.getOrNull(i)?.takeIf { it.score >= KP.MIN_SCORE } }
            if (pts.isEmpty()) return null
            return pts.map { it.x }.average().toFloat() to pts.map { it.y }.average().toFloat()
        }
        val (sx, sy) = mid(KP.L_SHOULDER, KP.R_SHOULDER) ?: return null
        val (hx, hy) = mid(KP.L_HIP, KP.R_HIP) ?: return null
        return Math.toDegrees(abs(atan2((sx - hx).toDouble(), (hy - sy).toDouble()))).toFloat()
    }

    private fun mirrorName(n: String) = when {
        n.startsWith("left_") -> "right_" + n.removePrefix("left_")
        n.startsWith("right_") -> "left_" + n.removePrefix("right_")
        else -> n
    }
}
