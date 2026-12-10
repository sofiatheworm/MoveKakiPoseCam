package com.movekaki.posecam

import kotlin.math.acos
import kotlin.math.sqrt

/** One keypoint for the rep counters. x and y are 0..1, score is 0..1. */
data class Keypoint(val x: Float, val y: Float, val score: Float)

/** One person for the rep counters: 17 COCO keypoints plus the detection confidence. */
data class Person(val score: Float, val keypoints: List<Keypoint>)

/** COCO 17-keypoint order, which YOLO11-Pose uses. */
object Coco {
    const val NOSE = 0
    const val LEFT_EYE = 1
    const val RIGHT_EYE = 2
    const val LEFT_EAR = 3
    const val RIGHT_EAR = 4
    const val LEFT_SHOULDER = 5
    const val RIGHT_SHOULDER = 6
    const val LEFT_ELBOW = 7
    const val RIGHT_ELBOW = 8
    const val LEFT_WRIST = 9
    const val RIGHT_WRIST = 10
    const val LEFT_HIP = 11
    const val RIGHT_HIP = 12
    const val LEFT_KNEE = 13
    const val RIGHT_KNEE = 14
    const val LEFT_ANKLE = 15
    const val RIGHT_ANKLE = 16

    /** Pairs of keypoints joined by a bone when drawing the skeleton. */
    val SKELETON = listOf(
        LEFT_EAR to LEFT_EYE, LEFT_EYE to NOSE, NOSE to RIGHT_EYE, RIGHT_EYE to RIGHT_EAR,
        LEFT_SHOULDER to RIGHT_SHOULDER,
        LEFT_SHOULDER to LEFT_ELBOW, LEFT_ELBOW to LEFT_WRIST,
        RIGHT_SHOULDER to RIGHT_ELBOW, RIGHT_ELBOW to RIGHT_WRIST,
        LEFT_SHOULDER to LEFT_HIP, RIGHT_SHOULDER to RIGHT_HIP,
        LEFT_HIP to RIGHT_HIP,
        LEFT_HIP to LEFT_KNEE, LEFT_KNEE to LEFT_ANKLE,
        RIGHT_HIP to RIGHT_KNEE, RIGHT_KNEE to RIGHT_ANKLE,
    )
}

/** Minimum keypoint score to draw it or use it in an angle. */
const val KEYPOINT_MIN_SCORE = 0.5f

/**
 * Angle in degrees at joint [b], formed by a-b-c (e.g. hip-knee-ankle = knee angle).
 * 180 = straight leg. Returns null if any point is not confident enough.
 *
 * [aspect] = frame width / height, so that the angle is measured in real pixels and not in
 * the stretched 0..1 space.
 */
fun jointAngle(p: Person, a: Int, b: Int, c: Int, aspect: Float): Float? {
    val ka = p.keypoints[a]; val kb = p.keypoints[b]; val kc = p.keypoints[c]
    if (ka.score < KEYPOINT_MIN_SCORE || kb.score < KEYPOINT_MIN_SCORE || kc.score < KEYPOINT_MIN_SCORE) return null
    val v1x = (ka.x - kb.x) * aspect; val v1y = ka.y - kb.y
    val v2x = (kc.x - kb.x) * aspect; val v2y = kc.y - kb.y
    val n = sqrt(v1x * v1x + v1y * v1y) * sqrt(v2x * v2x + v2y * v2y)
    if (n == 0f) return null
    val cos = ((v1x * v2x + v1y * v2y) / n).coerceIn(-1f, 1f)
    return Math.toDegrees(acos(cos).toDouble()).toFloat()
}

fun leftKneeAngle(p: Person, aspect: Float) = jointAngle(p, Coco.LEFT_HIP, Coco.LEFT_KNEE, Coco.LEFT_ANKLE, aspect)
fun rightKneeAngle(p: Person, aspect: Float) = jointAngle(p, Coco.RIGHT_HIP, Coco.RIGHT_KNEE, Coco.RIGHT_ANKLE, aspect)