package com.movekaki.posecam.ui

import android.graphics.Paint
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import com.movekaki.posecam.data.FoodType
import com.movekaki.posecam.data.PetState
import com.movekaki.posecam.game.PetLogic
import com.movekaki.posecam.game.PetMood
import kotlinx.coroutines.delay
import kotlin.math.sin
import kotlin.random.Random

private val Fur = Color(0xFF8D5A3B)
private val FurDark = Color(0xFF6B4029)
private val Belly = Color(0xFFEBCFA8)
private val Blush = Color(0x66FF6F91)

/**
 * Kaki the otter (Singapore has lots of otters!).
 * Changes face with mood, bobs up and down, blinks, and plays an eating animation
 * every time eatKey changes.
 */
@Composable
fun PetView(pet: PetState, eatingFood: FoodType?, eatKey: Int, modifier: Modifier = Modifier) {
    val mood = PetLogic.mood(pet)
    val infinite = rememberInfiniteTransition(label = "pet")
    val bob by infinite.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Reverse),
        label = "bob",
    )
    var blinking by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(Random.nextLong(2000, 4500))
            blinking = true
            delay(160)
            blinking = false
        }
    }
    val eat = remember { Animatable(1f) }
    LaunchedEffect(eatKey) {
        if (eatKey > 0) {
            eat.snapTo(0f)
            eat.animateTo(1f, tween(1600, easing = LinearEasing))
        }
    }

    val textPaint = remember { Paint().apply { textAlign = Paint.Align.CENTER; isAntiAlias = true } }

    Canvas(modifier) {
        val s = minOf(size.width, size.height)
        val cx = size.width / 2f
        val bounce = if (mood == PetMood.VERY_HAPPY) 0.05f else 0.02f
        val cy = size.height / 2f - bob * s * bounce
        val e = eat.value
        val eating = e < 1f

        // shadow
        drawOval(Color(0x22000000), Offset(cx - s * 0.25f, size.height / 2f + s * 0.38f), Size(s * 0.5f, s * 0.07f))

        // tail
        val tail = Path().apply {
            moveTo(cx + s * 0.15f, cy + s * 0.32f)
            quadraticBezierTo(cx + s * 0.45f, cy + s * 0.38f, cx + s * 0.42f, cy + s * 0.12f)
            quadraticBezierTo(cx + s * 0.36f, cy + s * 0.28f, cx + s * 0.12f, cy + s * 0.22f)
            close()
        }
        drawPath(tail, FurDark)

        // body + belly
        drawOval(Fur, Offset(cx - s * 0.24f, cy - s * 0.05f), Size(s * 0.48f, s * 0.45f))
        drawOval(Belly, Offset(cx - s * 0.15f, cy + s * 0.04f), Size(s * 0.30f, s * 0.32f))

        // feet
        drawOval(FurDark, Offset(cx - s * 0.2f, cy + s * 0.33f), Size(s * 0.14f, s * 0.08f))
        drawOval(FurDark, Offset(cx + s * 0.06f, cy + s * 0.33f), Size(s * 0.14f, s * 0.08f))

        // scarf (level 2)
        if (PetLogic.hasScarf(pet)) {
            drawRoundRect(Color(0xFFE53935), Offset(cx - s * 0.17f, cy - s * 0.06f), Size(s * 0.34f, s * 0.07f), CornerRadius(s * 0.03f))
            drawRoundRect(Color(0xFFC62828), Offset(cx + s * 0.06f, cy - s * 0.02f), Size(s * 0.06f, s * 0.14f), CornerRadius(s * 0.02f))
        }

        // paws: wave when very happy, hold tummy when hungry
        val wave = if (mood == PetMood.VERY_HAPPY) sin(bob * Math.PI * 2).toFloat() * s * 0.03f else 0f
        drawOval(Fur, Offset(cx - s * 0.26f, cy + s * 0.04f - wave), Size(s * 0.1f, s * 0.14f))
        drawOval(Fur, Offset(cx + s * 0.16f, cy + s * 0.04f + wave), Size(s * 0.1f, s * 0.14f))

        // head
        val hy = cy - s * 0.17f
        drawCircle(Fur, s * 0.07f, Offset(cx - s * 0.16f, hy - s * 0.13f))   // ears
        drawCircle(Fur, s * 0.07f, Offset(cx + s * 0.16f, hy - s * 0.13f))
        drawCircle(Belly, s * 0.035f, Offset(cx - s * 0.16f, hy - s * 0.13f))
        drawCircle(Belly, s * 0.035f, Offset(cx + s * 0.16f, hy - s * 0.13f))
        drawCircle(Fur, s * 0.21f, Offset(cx, hy))
        drawOval(Belly, Offset(cx - s * 0.12f, hy - s * 0.01f), Size(s * 0.24f, s * 0.16f))   // muzzle

        drawFace(this, cx, hy, s, mood, blinking, eating, e, PetLogic.hasSunglasses(pet))

        // rowing hat (level 3)
        if (PetLogic.hasHat(pet)) {
            drawOval(Color(0xFFF2C94C), Offset(cx - s * 0.27f, hy - s * 0.2f), Size(s * 0.54f, s * 0.09f))
            drawRoundRect(Color(0xFFF2C94C), Offset(cx - s * 0.14f, hy - s * 0.32f), Size(s * 0.28f, s * 0.15f), CornerRadius(s * 0.06f))
            drawRect(Color(0xFF1565C0), Offset(cx - s * 0.14f, hy - s * 0.22f), Size(s * 0.28f, s * 0.03f))
        }

        // hungry thought bubble
        if (mood == PetMood.HUNGRY && !eating) {
            drawCircle(Color.White, s * 0.02f, Offset(cx + s * 0.25f, hy - s * 0.18f))
            drawCircle(Color.White, s * 0.03f, Offset(cx + s * 0.3f, hy - s * 0.25f))
            drawCircle(Color.White, s * 0.08f, Offset(cx + s * 0.38f, hy - s * 0.36f))
            textPaint.textSize = s * 0.09f
            drawContext.canvas.nativeCanvas.drawText("🍽️", cx + s * 0.38f, hy - s * 0.33f, textPaint)
        }

        // eating animation: food flies in, then hearts float up
        if (eating && eatingFood != null) {
            textPaint.textSize = s * 0.13f
            if (e < 0.35f) {
                val t = e / 0.35f
                val fx = cx + s * 0.45f * (1 - t)
                val fy = hy + s * 0.35f * (1 - t) + s * 0.05f
                drawContext.canvas.nativeCanvas.drawText(eatingFood.emoji, fx, fy, textPaint)
            } else {
                val t = (e - 0.35f) / 0.65f
                textPaint.textSize = s * 0.08f
                for (i in 0 until 3) {
                    val hx = cx + (i - 1) * s * 0.15f
                    val hyy = hy - s * 0.25f - t * s * 0.3f - i * s * 0.03f
                    textPaint.alpha = ((1 - t) * 255).toInt()
                    drawContext.canvas.nativeCanvas.drawText("💖", hx, hyy, textPaint)
                }
                textPaint.alpha = 255
            }
        }
    }
}

private fun drawFace(
    d: DrawScope, cx: Float, hy: Float, s: Float, mood: PetMood,
    blinking: Boolean, eating: Boolean, e: Float, sunglasses: Boolean,
) = with(d) {
    val eyeY = hy - s * 0.05f
    val eyeDx = s * 0.08f
    val eyeR = s * 0.028f
    val ink = Color(0xFF2B1A10)
    val line = Stroke(width = s * 0.014f, cap = StrokeCap.Round)

    when {
        sunglasses -> {
            drawRoundRect(Color.Black, Offset(cx - eyeDx - s * 0.06f, eyeY - s * 0.035f), Size(s * 0.11f, s * 0.07f), CornerRadius(s * 0.02f))
            drawRoundRect(Color.Black, Offset(cx + eyeDx - s * 0.05f, eyeY - s * 0.035f), Size(s * 0.11f, s * 0.07f), CornerRadius(s * 0.02f))
            drawLine(Color.Black, Offset(cx - s * 0.03f, eyeY), Offset(cx + s * 0.03f, eyeY), s * 0.012f)
        }
        blinking || (eating && e > 0.35f) -> {
            drawLine(ink, Offset(cx - eyeDx - eyeR, eyeY), Offset(cx - eyeDx + eyeR, eyeY), s * 0.014f, StrokeCap.Round)
            drawLine(ink, Offset(cx + eyeDx - eyeR, eyeY), Offset(cx + eyeDx + eyeR, eyeY), s * 0.014f, StrokeCap.Round)
        }
        mood == PetMood.VERY_HAPPY -> {   // ^ ^ eyes
            for (dx in listOf(-eyeDx, eyeDx)) {
                drawArc(ink, 200f, 140f, false, Offset(cx + dx - eyeR * 1.2f, eyeY - eyeR), Size(eyeR * 2.4f, eyeR * 2.4f), style = line)
            }
        }
        else -> {
            drawCircle(ink, eyeR, Offset(cx - eyeDx, eyeY))
            drawCircle(ink, eyeR, Offset(cx + eyeDx, eyeY))
            drawCircle(Color.White, eyeR * 0.35f, Offset(cx - eyeDx + eyeR * 0.3f, eyeY - eyeR * 0.3f))
            drawCircle(Color.White, eyeR * 0.35f, Offset(cx + eyeDx + eyeR * 0.3f, eyeY - eyeR * 0.3f))
            if (mood == PetMood.SAD || mood == PetMood.HUNGRY) {   // worried eyebrows
                drawLine(ink, Offset(cx - eyeDx - eyeR, eyeY - eyeR * 1.6f), Offset(cx - eyeDx + eyeR, eyeY - eyeR * 2.3f), s * 0.01f, StrokeCap.Round)
                drawLine(ink, Offset(cx + eyeDx + eyeR, eyeY - eyeR * 1.6f), Offset(cx + eyeDx - eyeR, eyeY - eyeR * 2.3f), s * 0.01f, StrokeCap.Round)
            }
        }
    }

    // cheeks
    if (mood == PetMood.VERY_HAPPY || mood == PetMood.HAPPY || eating) {
        drawCircle(Blush, s * 0.03f, Offset(cx - s * 0.13f, hy + s * 0.03f))
        drawCircle(Blush, s * 0.03f, Offset(cx + s * 0.13f, hy + s * 0.03f))
    }

    // nose + whiskers
    drawOval(ink, Offset(cx - s * 0.03f, hy + s * 0.01f), Size(s * 0.06f, s * 0.04f))
    for (side in listOf(-1f, 1f)) {
        drawLine(ink.copy(alpha = 0.5f), Offset(cx + side * s * 0.07f, hy + s * 0.05f), Offset(cx + side * s * 0.19f, hy + s * 0.03f), s * 0.006f)
        drawLine(ink.copy(alpha = 0.5f), Offset(cx + side * s * 0.07f, hy + s * 0.07f), Offset(cx + side * s * 0.19f, hy + s * 0.08f), s * 0.006f)
    }

    // mouth
    val my = hy + s * 0.07f
    val mouthBox = Size(s * 0.08f, s * 0.05f)
    when {
        eating && e > 0.35f -> {   // chomp chomp
            val open = ((sin(e * 40f) + 1f) / 2f) * s * 0.035f + s * 0.008f
            drawOval(Color(0xFF7A2E2E), Offset(cx - s * 0.03f, my), Size(s * 0.06f, open))
        }
        mood == PetMood.SAD || mood == PetMood.HUNGRY ->
            drawArc(ink, 200f, 140f, false, Offset(cx - mouthBox.width / 2, my + s * 0.01f), mouthBox, style = line)
        mood == PetMood.OKAY ->
            drawLine(ink, Offset(cx - s * 0.03f, my + s * 0.02f), Offset(cx + s * 0.03f, my + s * 0.02f), s * 0.012f, StrokeCap.Round)
        else ->
            drawArc(ink, 20f, 140f, false, Offset(cx - mouthBox.width / 2, my - s * 0.02f), mouthBox, style = line)
    }
}