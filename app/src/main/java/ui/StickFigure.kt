package com.movekaki.posecam.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.sp
import com.movekaki.posecam.data.ExerciseType

/**
 * Animated stick figure that shows HOW to do each exercise.
 * Two poses (start + end) and we slide between them.
 * Coordinates are 0..1 inside a square box.
 */
private typealias Pose = Map<String, Offset>

private fun p(x: Float, y: Float) = Offset(x, y)

// Front view, arms down
private val ARM_A: Pose = mapOf(
    "head" to p(0.5f, 0.24f), "neck" to p(0.5f, 0.33f),
    "lSh" to p(0.41f, 0.35f), "rSh" to p(0.59f, 0.35f),
    "lEl" to p(0.38f, 0.48f), "rEl" to p(0.62f, 0.48f),
    "lWr" to p(0.37f, 0.6f), "rWr" to p(0.63f, 0.6f),
    "lHip" to p(0.45f, 0.62f), "rHip" to p(0.55f, 0.62f),
    "lKn" to p(0.45f, 0.78f), "rKn" to p(0.55f, 0.78f),
    "lAn" to p(0.45f, 0.94f), "rAn" to p(0.55f, 0.94f),
)
// Front view, arms out to the side at shoulder height
private val SHOULDER_B: Pose = ARM_A + mapOf(
    "lEl" to p(0.28f, 0.35f), "rEl" to p(0.72f, 0.35f),
    "lWr" to p(0.16f, 0.35f), "rWr" to p(0.84f, 0.35f),
)

// Side view (facing right), sitting
private val SIT: Pose = mapOf(
    "head" to p(0.36f, 0.25f), "neck" to p(0.35f, 0.33f),
    "lSh" to p(0.35f, 0.35f), "rSh" to p(0.36f, 0.35f),
    "lEl" to p(0.39f, 0.47f), "rEl" to p(0.40f, 0.47f),
    "lWr" to p(0.47f, 0.52f), "rWr" to p(0.48f, 0.52f),
    "lHip" to p(0.33f, 0.6f), "rHip" to p(0.34f, 0.6f),
    "lKn" to p(0.53f, 0.6f), "rKn" to p(0.54f, 0.6f),
    "lAn" to p(0.53f, 0.9f), "rAn" to p(0.55f, 0.9f),
)
// Seated, side view: the front leg straightens out
private val KNEE_EXT: Pose = SIT + mapOf("rAn" to p(0.82f, 0.56f))

private val BONES = listOf(
    "neck" to "lHip", "lSh" to "rSh", "lHip" to "rHip",
    "lSh" to "lEl", "lEl" to "lWr", "rSh" to "rEl", "rEl" to "rWr",
    "lHip" to "lKn", "lKn" to "lAn", "rHip" to "rKn", "rKn" to "rAn",
)

@Composable
fun StickFigure(exercise: ExerciseType, modifier: Modifier = Modifier, color: Color = MK.TealDark) {
    // exercises the physio made on the website have no animation yet: show their picture instead
    if (!exercise.builtIn) {
        Box(modifier, contentAlignment = Alignment.Center) { Text(exercise.emoji, fontSize = 120.sp) }
        return
    }
    val (a, b) = when (exercise) {
        ExerciseType.SHOULDER_RAISE -> ARM_A to SHOULDER_B
        else -> SIT to KNEE_EXT
    }
    val seated = exercise == ExerciseType.KNEE_EXTENSION
    val dur = (exercise.tempoSec * 500).toInt()   // half a rep each way
    val t by rememberInfiniteTransition(label = "stick").animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(dur, delayMillis = 300, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "t",
    )

    Canvas(modifier) {
        val s = minOf(size.width, size.height)
        val ox = (size.width - s) / 2f
        val oy = (size.height - s) / 2f
        fun pos(k: String): Offset {
            val pa = a.getValue(k); val pb = b.getValue(k)
            return Offset(ox + (pa.x + (pb.x - pa.x) * t) * s, oy + (pa.y + (pb.y - pa.y) * t) * s)
        }
        val w = s * 0.035f

        // chair (only for the seated exercises)
        if (seated) {
            val chair = Color(0xFF8D6E63)
            drawLine(chair, Offset(ox + 0.22f * s, oy + 0.62f * s), Offset(ox + 0.47f * s, oy + 0.62f * s), w)
            drawLine(chair, Offset(ox + 0.22f * s, oy + 0.3f * s), Offset(ox + 0.22f * s, oy + 0.92f * s), w)
            drawLine(chair, Offset(ox + 0.45f * s, oy + 0.62f * s), Offset(ox + 0.45f * s, oy + 0.92f * s), w)
        }
        // floor
        drawLine(Color.LightGray, Offset(ox + 0.1f * s, oy + 0.93f * s), Offset(ox + 0.9f * s, oy + 0.93f * s), w * 0.6f)

        for ((from, to) in BONES) {
            drawLine(color, pos(from), pos(to), w, StrokeCap.Round)
        }
        drawCircle(color, s * 0.07f, pos("head"))
    }
}