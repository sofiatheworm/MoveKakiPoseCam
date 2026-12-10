package com.movekaki.posecam.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import com.movekaki.posecam.game.RowingGame
import com.movekaki.posecam.i18n.T
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin
import kotlin.random.Random

val PlayerColors = listOf(Color(0xFFC0703F), Color(0xFF7D6A9E))
private val RivalColor = Color(0xFF8A979D)

/**
 * Side view of the river race. The view follows the leading player's boat.
 * Everything is drawn with Canvas so there are no image files to manage.
 */
@Composable
fun RiverView(game: RowingGame, nowMs: Long, playerNames: List<String>, modifier: Modifier = Modifier) {
    val text = remember {
        Paint().apply { textAlign = Paint.Align.CENTER; isAntiAlias = true; typeface = Typeface.DEFAULT_BOLD }
    }
    val outline = remember {
        Paint().apply {
            textAlign = Paint.Align.CENTER; isAntiAlias = true; typeface = Typeface.DEFAULT_BOLD
            style = Paint.Style.STROKE; strokeWidth = 8f; color = android.graphics.Color.WHITE
        }
    }

    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val pxPerM = w / 28f
        val lead = game.boats.maxOf { it.distance }
        val camM = (lead - 8f).coerceAtLeast(-3f)       // metres at the left edge
        fun sx(m: Float) = (m - camM) * pxPerM            // world metres -> screen x
        val waterTop = h * 0.46f
        val t = (nowMs - game.startTimeMs) / 1000f

        fun label(s: String, x: Float, y: Float, sizePx: Float, color: Color, alpha: Float = 1f) {
            text.textSize = sizePx; outline.textSize = sizePx
            text.color = color.toArgb(); text.alpha = (alpha * 255).toInt()
            outline.alpha = (alpha * 255).toInt()
            drawContext.canvas.nativeCanvas.drawText(s, x, y, outline)
            drawContext.canvas.nativeCanvas.drawText(s, x, y, text)
        }

        // ---------- sky ----------
        drawRect(Brush.verticalGradient(listOf(Color(0xFFB4D3DF), Color(0xFFEEF3F2)), 0f, waterTop), size = Size(w, waterTop))
        drawCircle(Color(0xFFF1DDA8), h * 0.07f, Offset(w * 0.85f, h * 0.12f))
        // clouds (slow parallax)
        for (i in 0 until 4) {
            val cx = ((i * 0.33f * w - camM * pxPerM * 0.1f) % (w * 1.3f) + w * 1.3f) % (w * 1.3f) - w * 0.15f
            val cy = h * (0.08f + 0.05f * (i % 2))
            drawCircle(Color.White, h * 0.04f, Offset(cx, cy))
            drawCircle(Color.White, h * 0.055f, Offset(cx + h * 0.05f, cy - h * 0.015f))
            drawCircle(Color.White, h * 0.04f, Offset(cx + h * 0.1f, cy))
        }

        // ---------- HDB blocks far away (parallax 0.3) ----------
        val blockW = w * 0.09f
        val par = camM * pxPerM * 0.3f
        val firstBlock = floor(par / blockW).toInt() - 1
        for (i in firstBlock..firstBlock + 13) {
            val r = Random(i * 7919)
            val bh = h * (0.12f + r.nextFloat() * 0.14f)
            val x = i * blockW - par
            val col = listOf(Color(0xFFBCC4C7), Color(0xFFD6DBDC), Color(0xFFE8CDBF), Color(0xFFCAD8B8))[r.nextInt(4)]
            drawRect(col, Offset(x, waterTop - h * 0.05f - bh), Size(blockW * 0.85f, bh))
            for (row in 0 until (bh / (h * 0.03f)).toInt()) {
                drawRect(Color(0x55FFFFFF), Offset(x + blockW * 0.1f, waterTop - h * 0.05f - bh + row * h * 0.03f + h * 0.008f), Size(blockW * 0.65f, h * 0.012f))
            }
        }

        // ---------- river bank + trees (parallax 0.6) ----------
        drawRect(Color(0xFF93AD78), Offset(0f, waterTop - h * 0.06f), Size(w, h * 0.065f))
        val treeGap = w * 0.12f
        val tPar = camM * pxPerM * 0.6f
        val firstTree = floor(tPar / treeGap).toInt() - 1
        for (i in firstTree..firstTree + 10) {
            val x = i * treeGap - tPar + (Random(i).nextFloat() * treeGap * 0.4f)
            drawRect(Color(0xFF6D4C41), Offset(x - h * 0.006f, waterTop - h * 0.1f), Size(h * 0.012f, h * 0.05f))
            drawCircle(Color(0xFF678F69), h * 0.035f, Offset(x, waterTop - h * 0.11f))
        }

        // ---------- water ----------
        drawRect(Brush.verticalGradient(listOf(MK.Water, MK.WaterDeep), waterTop, h), Offset(0f, waterTop), Size(w, h - waterTop))
        // ripples move with the world + a little on their own
        val rippleGap = pxPerM * 3f
        val rOff = ((camM * pxPerM + t * 20f) % rippleGap + rippleGap) % rippleGap
        var ry = waterTop + h * 0.05f
        var rowIdx = 0
        while (ry < h) {
            var rx = -rOff + (rowIdx % 2) * rippleGap / 2f
            while (rx < w) {
                drawLine(Color(0x55FFFFFF), Offset(rx, ry), Offset(rx + rippleGap * 0.3f, ry), h * 0.006f, StrokeCap.Round)
                rx += rippleGap
            }
            ry += h * 0.07f; rowIdx++
        }

        // ---------- distance buoys every 10 m ----------
        var m = (floor(camM / 10f) * 10f).coerceAtLeast(10f)
        while (sx(m) < w + 50f) {
            if (m < game.raceLength) {
                val x = sx(m)
                val bob = sin(t * 2f + m) * h * 0.006f
                drawCircle(Color(0xFFD27A72), h * 0.018f, Offset(x, waterTop + h * 0.035f + bob))
                label("${m.toInt()}m", x, waterTop + h * 0.015f, h * 0.035f, MK.TealDark)
            }
            m += 10f
        }

        // ---------- finish line ----------
        val fx = sx(game.raceLength)
        if (fx < w + 100f) {
            drawLine(Color.DarkGray, Offset(fx, waterTop - h * 0.2f), Offset(fx, h), h * 0.012f)
            val sq = h * 0.035f
            for (r in 0 until 3) for (c in 0 until 4) {
                drawRect(if ((r + c) % 2 == 0) Color.Black else Color.White, Offset(fx + c * sq, waterTop - h * 0.2f + r * sq), Size(sq, sq))
            }
            label(T.finishLine, fx + sq * 2, waterTop - h * 0.22f, h * 0.045f, MK.Bad)
        }

        // ---------- lanes ----------
        val laneY = listOf(h * 0.64f, h * 0.86f)      // back lane, front lane
        val laneScale = listOf(0.82f, 1f)
        // 1 player: rival at back, player at front. 2 players: P1 back, P2 front.
        val playerLane = if (game.hasRival) listOf(1) else listOf(0, 1)

        // food floating on the river
        for (p in game.pickups) {
            if (p.collected) continue
            val lane = playerLane[p.player]
            val x = sx(p.atMeters)
            if (x < -50f || x > w + 50f) continue
            val bob = sin(t * 3f + p.atMeters) * h * 0.012f
            drawCircle(Color(0x55FFFFFF), h * 0.045f, Offset(x, laneY[lane] - h * 0.02f + bob))
            label(p.food.emoji, x, laneY[lane] + bob, h * 0.08f, Color.Black)
        }

        if (game.hasRival) {
            drawBoat(sx(game.rivalDistance), laneY[0], h * laneScale[0], RivalColor, nowMs, -1L, -100_000L, t, false)
            label(game.rivalName, sx(game.rivalDistance), laneY[0] - h * 0.2f, h * 0.04f, Color.DarkGray)
        }
        game.boats.forEachIndexed { i, b ->
            val lane = playerLane[i]
            val x = sx(b.distance)
            drawBoat(x, laneY[lane], h * laneScale[lane], PlayerColors[i], nowMs, b.lastStrokeMs, b.lastWobbleMs, t, b.drifting)
            label(playerNames.getOrElse(i) { "P${i + 1}" }, x, laneY[lane] - h * 0.22f, h * 0.045f, PlayerColors[i])
            if (b.drifting) {
                // current arrows pushing back
                for (k in 0 until 3) {
                    val ax = x + h * 0.25f + ((t * 120f + k * 50f) % 150f)
                    label("‹‹", ax, laneY[lane] + h * 0.02f, h * 0.06f, Color.White, 0.8f)
                }
            }
        }

        // ---------- popups floating up ----------
        for (p in game.popups) {
            val age = (nowMs - p.timeMs) / 2200f
            if (age !in 0f..1f) continue
            val lane = if (game.hasRival) 1 else p.player
            val x = sx(game.boats[p.player].distance)
            val y = laneY[playerLane.getOrElse(p.player) { lane }] - h * 0.3f - age * h * 0.2f
            val c = when (p.kind) {
                RowingGame.PopupKind.GOOD -> MK.Good
                RowingGame.PopupKind.BAD -> MK.Bad
                RowingGame.PopupKind.FOOD -> MK.Orange
                RowingGame.PopupKind.INFO -> MK.TealDark
            }
            label(p.text, x.coerceIn(w * 0.2f, w * 0.8f), y, h * 0.065f, c, 1f - age * age)
        }

        // ---------- progress bar at the top ----------
        val barL = w * 0.05f; val barR = w * 0.93f; val barY = h * 0.035f
        drawRoundRect(Color(0x88FFFFFF), Offset(barL, barY - h * 0.012f), Size(barR - barL, h * 0.024f), CornerRadius(h * 0.012f))
        fun barX(d: Float) = barL + (barR - barL) * (d / game.raceLength).coerceIn(0f, 1f)
        if (game.hasRival) drawCircle(RivalColor, h * 0.02f, Offset(barX(game.rivalDistance), barY))
        game.boats.forEachIndexed { i, b -> drawCircle(PlayerColors[i], h * 0.024f, Offset(barX(b.distance), barY)) }
        label("🏁", barR + w * 0.025f, barY + h * 0.02f, h * 0.05f, Color.Black)

        // ---------- confetti when someone finishes ----------
        val firstFinish = game.boats.mapNotNull { it.finishedAtMs }.minOrNull()
        if (firstFinish != null) {
            val ft = (nowMs - firstFinish) / 1000f
            val colors = listOf(Color(0xFFD9857A), Color(0xFFEACB7A), Color(0xFF9CC29A), Color(0xFFB79CC9), Color(0xFF8EC3CC), MK.Orange)
            for (i in 0 until 60) {
                val r = Random(i)
                val x = r.nextFloat() * w + sin(ft * 3f + i) * 20f
                val y = (r.nextFloat() * -h) + ft * h * (0.35f + r.nextFloat() * 0.3f)
                if (y in 0f..h) drawRect(colors[i % colors.size], Offset(x, y), Size(h * 0.015f, h * 0.025f))
            }
        }
    }
}

/** A little rowing boat with a rower. Oar swings after each stroke, boat wobbles after a bad rep. */
private fun DrawScope.drawBoat(
    x: Float, y: Float, unit: Float, color: Color, nowMs: Long,
    lastStrokeMs: Long, lastWobbleMs: Long, t: Float, drifting: Boolean,
) {
    val u = unit * 0.12f            // boat height unit
    val len = u * 2.8f
    val wobbleAge = (nowMs - lastWobbleMs) / 1000f
    val wobble = if (wobbleAge in 0f..1.2f) sin(wobbleAge * 18f) * 12f * exp(-wobbleAge * 2.5f) else 0f
    val idleRock = sin(t * 2f) * 2f + if (drifting) -4f else 0f

    // rival rows steadily on its own; players only when they do a rep
    val strokeP = if (lastStrokeMs < 0) (t % 1.6f) / 1.6f else ((nowMs - lastStrokeMs) / 700f)

    rotate(wobble + idleRock, pivot = Offset(x, y)) {
        // water shadow
        drawOval(Color(0x33000000), Offset(x - len * 0.55f, y + u * 0.15f), Size(len * 1.1f, u * 0.35f))

        // rower body
        val seatX = x - len * 0.05f
        val shoulder = Offset(seatX, y - u * 1.0f)
        drawLine(Color(0xFF37474F), Offset(seatX, y - u * 0.3f), shoulder, u * 0.22f, StrokeCap.Round)
        drawCircle(Color(0xFFFFCC80), u * 0.22f, Offset(seatX, y - u * 1.35f))
        drawArc(color, 180f, 180f, true, Offset(seatX - u * 0.24f, y - u * 1.6f), Size(u * 0.48f, u * 0.4f)) // cap

        // oar: swings from back to front during a stroke
        val swing = if (strokeP in 0f..1f) sin(strokeP * PI.toFloat()) else 0f
        val ang = (-30f + 60f * swing) * (PI.toFloat() / 180f)
        val pivot = Offset(x + len * 0.08f, y - u * 0.35f)
        val handle = Offset(pivot.x - cos(ang) * u * 0.9f, pivot.y - sin(ang) * u * 0.3f - u * 0.25f)
        val blade = Offset(pivot.x + cos(ang) * u * 1.9f, pivot.y + u * 0.9f + sin(ang) * u * 0.5f)
        drawLine(Color(0xFF37474F), shoulder, handle, u * 0.14f, StrokeCap.Round)   // arms
        drawLine(Color(0xFF5D4037), handle, blade, u * 0.1f, StrokeCap.Round)
        drawOval(Color(0xFF5D4037), Offset(blade.x - u * 0.25f, blade.y - u * 0.1f), Size(u * 0.5f, u * 0.2f))

        // hull
        val hull = Path().apply {
            moveTo(x - len * 0.5f, y - u * 0.35f)
            lineTo(x + len * 0.55f, y - u * 0.45f)
            quadraticBezierTo(x + len * 0.45f, y + u * 0.3f, x + len * 0.2f, y + u * 0.3f)
            lineTo(x - len * 0.35f, y + u * 0.3f)
            quadraticBezierTo(x - len * 0.5f, y + u * 0.1f, x - len * 0.5f, y - u * 0.35f)
            close()
        }
        drawPath(hull, color)
        drawLine(Color.White.copy(alpha = 0.7f), Offset(x - len * 0.45f, y - u * 0.15f), Offset(x + len * 0.48f, y - u * 0.22f), u * 0.08f)

        // splash drops when the blade hits the water
        if (strokeP in 0f..1f && lastStrokeMs >= 0) {
            for (i in 0 until 6) {
                val a = (PI.toFloat() * (0.15f + i * 0.14f))
                val r = u * (0.4f + strokeP * 1.2f)
                drawCircle(
                    Color.White.copy(alpha = (1f - strokeP).coerceIn(0f, 1f)),
                    u * 0.09f,
                    Offset(blade.x + cos(a) * r, blade.y - sin(a) * r + strokeP * strokeP * u),
                )
            }
        }
    }
}