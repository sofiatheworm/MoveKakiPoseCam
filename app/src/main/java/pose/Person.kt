package com.movekaki.posecam.pose

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sqrt

/** One body joint. x, y are pixels in the camera frame. score = how sure the model is (0..1). */
data class Keypoint(val x: Float, val y: Float, val score: Float)

/** One person found by YOLO11-Pose: a box + 17 body joints (COCO order). */
data class Person(
    val score: Float,
    val left: Float, val top: Float, val right: Float, val bottom: Float,
    val keypoints: List<Keypoint>,
) {
    val centerX get() = (left + right) / 2f
    operator fun get(i: Int) = keypoints[i]

    fun visible(i: Int, minScore: Float = KP.MIN_SCORE) = keypoints[i].score >= minScore
    fun allVisible(ids: List<Int>) = ids.all { visible(it) }
}

/** Joint numbers from the COCO keypoint format that YOLO11-Pose uses. */
object KP {
    const val NOSE = 0
    const val L_EYE = 1; const val R_EYE = 2
    const val L_EAR = 3; const val R_EAR = 4
    const val L_SHOULDER = 5; const val R_SHOULDER = 6
    const val L_ELBOW = 7; const val R_ELBOW = 8
    const val L_WRIST = 9; const val R_WRIST = 10
    const val L_HIP = 11; const val R_HIP = 12
    const val L_KNEE = 13; const val R_KNEE = 14
    const val L_ANKLE = 15; const val R_ANKLE = 16

    const val MIN_SCORE = 0.45f

    /** Lines to draw for the skeleton. */
    val BONES = listOf(
        L_SHOULDER to R_SHOULDER, L_HIP to R_HIP,
        L_SHOULDER to L_HIP, R_SHOULDER to R_HIP,
        L_SHOULDER to L_ELBOW, L_ELBOW to L_WRIST,
        R_SHOULDER to R_ELBOW, R_ELBOW to R_WRIST,
        L_HIP to L_KNEE, L_KNEE to L_ANKLE,
        R_HIP to R_KNEE, R_KNEE to R_ANKLE,
        NOSE to L_EYE, NOSE to R_EYE,
    )
}

/** Small maths helpers for the exercise checkers. */
object Geo {
    /** Angle at point b (in degrees) made by a-b-c. 180 = straight line. */
    fun angle(a: Keypoint, b: Keypoint, c: Keypoint): Float {
        val abx = a.x - b.x; val aby = a.y - b.y
        val cbx = c.x - b.x; val cby = c.y - b.y
        val dot = abx * cbx + aby * cby
        val mag = sqrt(abx * abx + aby * aby) * sqrt(cbx * cbx + cby * cby)
        if (mag < 1e-6f) return 0f
        val cos = (dot / mag).coerceIn(-1f, 1f)
        return Math.toDegrees(acos(cos).toDouble()).toFloat()
    }

    fun dist(a: Keypoint, b: Keypoint): Float {
        val dx = a.x - b.x; val dy = a.y - b.y
        return sqrt(dx * dx + dy * dy)
    }

    fun mid(a: Keypoint, b: Keypoint) = Keypoint((a.x + b.x) / 2f, (a.y + b.y) / 2f, minOf(a.score, b.score))

    fun absDiff(a: Float, b: Float) = abs(a - b)
}