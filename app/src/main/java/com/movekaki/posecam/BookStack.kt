package com.movekaki.posecam

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import kotlin.math.max

/** Cover colours of the books, bottom to top. */
private val BOOK_COLORS = listOf(
    Color(0xFFC62828), Color(0xFF1565C0), Color(0xFF2E7D32), Color(0xFFF9A825), Color(0xFF6A1B9A),
)

/**
 * Draws a stack of books balanced on the person's head.
 *
 * The stack pivots on top of the head and tilts with the lean from [BalanceState]. Each book
 * also slides a little further than the one below it, so a bigger lean looks more wobbly.
 * When the books fall, they drop and spin off for about a second.
 *
 * Uses the same screen mapping as PoseOverlay (FILL_CENTER, mirrored for the front camera).
 */
@Composable
fun BookStackOverlay(result: FrameResult?, mirror: Boolean, modifier: Modifier = Modifier) {
    // Ticks every display frame while the books are falling, so the fall is smooth.
    var clock by remember { mutableLongStateOf(SystemClock.uptimeMillis()) }
    val fellAt = result?.balance?.fellAtMillis
    LaunchedEffect(fellAt) {
        if (fellAt != null) {
            while (SystemClock.uptimeMillis() - fellAt < 1500) {
                withFrameMillis { clock = SystemClock.uptimeMillis() }
            }
        }
    }

    Canvas(modifier) {
        val r = result ?: return@Canvas
        val b = r.balance ?: return@Canvas
        val p = r.person ?: return@Canvas
        val k = p.keypoints

        val scale = max(size.width / r.frameWidth, size.height / r.frameHeight)
        val offX = (size.width - r.frameWidth * scale) / 2f
        val offY = (size.height - r.frameHeight * scale) / 2f
        fun toScreen(kp: Keypoint): Offset {
            val nx = if (mirror) 1f - kp.x else kp.x
            return Offset(offX + nx * r.frameWidth * scale, offY + kp.y * r.frameHeight * scale)
        }

        val ls = k[Coco.LEFT_SHOULDER]; val rs = k[Coco.RIGHT_SHOULDER]; val nose = k[Coco.NOSE]
        if (ls.score < 0.4f || rs.score < 0.4f || nose.score < 0.4f) return@Canvas
        val lsP = toScreen(ls); val rsP = toScreen(rs); val noseP = toScreen(nose)
        val shoulderMid = Offset((lsP.x + rsP.x) / 2, (lsP.y + rsP.y) / 2)
        val shoulderWidth = (lsP - rsP).getDistance().coerceAtLeast(60f)
        // Top of the head: about as far above the nose as the nose is above the shoulders.
        val neck = shoulderMid.y - noseP.y
        val headTop = Offset(noseP.x, noseP.y - 0.75f * neck)

        val bookW = shoulderWidth * 0.75f
        val bookH = bookW * 0.22f
        // Mirror the tilt for the front camera so it matches what the user sees.
        val tilt = if (mirror) -b.tiltDegrees else b.tiltDegrees
        val fallT = b.fellAtMillis?.let { ((clock - it) / 1000f).coerceAtLeast(0f) }

        if (fallT != null && fallT > 1.4f) return@Canvas // books are gone

        BOOK_COLORS.forEachIndexed { i, color ->
            // Books higher in the stack slide further when tilted.
            val slide = tilt / 60f * bookW * 0.12f * i
            var cx = headTop.x + slide
            var cy = headTop.y - bookH * (i + 0.5f)
            var angle = tilt + (if (i % 2 == 0) 1.5f else -1.5f) // slight irregular stack
            if (fallT != null) {
                // Falling: drop with gravity, drift in the tilt direction and spin.
                val dir = if (tilt >= 0) 1f else -1f
                cx += dir * bookW * (0.6f + 0.25f * i) * fallT
                cy += 0.5f * 2500f * fallT * fallT * (0.8f + 0.1f * i)
                angle += dir * (120f + 40f * i) * fallT
            }
            rotate(angle, pivot = if (fallT == null) headTop else Offset(cx, cy)) {
                drawBook(Offset(cx, cy), Size(bookW * (1f - 0.04f * i), bookH), color)
            }
        }
    }
}

private fun DrawScope.drawBook(center: Offset, size: Size, color: Color) {
    translate(center.x - size.width / 2, center.y - size.height / 2) {
        // Cover
        drawRoundRect(color, size = size, cornerRadius = CornerRadius(6f, 6f))
        // Pages along the front edge
        drawRect(
            Color(0xFFFFF8E1),
            topLeft = Offset(size.width * 0.06f, size.height * 0.2f),
            size = Size(size.width * 0.88f, size.height * 0.6f),
        )
        // Outline
        drawRoundRect(
            Color(0x88000000), size = size, cornerRadius = CornerRadius(6f, 6f),
            style = Stroke(width = 3f),
        )
    }
}