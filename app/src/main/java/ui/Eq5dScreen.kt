package com.movekaki.posecam.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.movekaki.posecam.AppState
import com.movekaki.posecam.Screen
import com.movekaki.posecam.data.Eq5d
import com.movekaki.posecam.data.Eq5dAnswers
import com.movekaki.posecam.i18n.EQ_DIMENSIONS
import com.movekaki.posecam.i18n.EQ_INTRO
import com.movekaki.posecam.i18n.EQ_VAS_BEST
import com.movekaki.posecam.i18n.EQ_VAS_LINES
import com.movekaki.posecam.i18n.EQ_VAS_WORST
import com.movekaki.posecam.i18n.EQ_YOUR_HEALTH
import com.movekaki.posecam.i18n.Language
import com.movekaki.posecam.i18n.Q
import kotlin.math.roundToInt

/**
 * EQ-5D-5L health form, one question per page so the text can stay big:
 * pages 0..4 are the 5 headings (tick ONE box), page 5 is the 0-100 health scale,
 * page 6 is "Thank you". Saved to patients/{id}/eq5d.
 */
@Composable
fun Eq5dScreen(app: AppState) {
    val total = EQ_DIMENSIONS.size + 1                       // 5 headings + the scale
    var page by remember { mutableIntStateOf(0) }
    val answers = remember { mutableStateListOf(0, 0, 0, 0, 0) }  // 0 = not answered yet, else 1..5
    var vas by remember { mutableStateOf<Int?>(null) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var sent by remember { mutableStateOf(false) }

    fun send() {
        val v = vas ?: return
        if (saving) return
        saving = true; error = null
        val a = Eq5dAnswers(answers[0], answers[1], answers[2], answers[3], answers[4], v)
        Eq5d.save(a, Language.current.code) { err ->
            saving = false
            if (err == null) sent = true else error = Q.saveFailed(err)
        }
    }

    Column(Modifier.fillMaxSize().background(MK.Cream)) {
        TopBar(Q.title, onBack = {
            if (sent || page == 0) app.go(Screen.Home) else page--
        })

        if (sent) {
            ThankYou { app.go(Screen.Home) }
            return@Column
        }

        Text(
            Q.step(page + 1, total),
            style = MaterialTheme.typography.titleMedium, color = MK.Orange,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
        // dots: one per page, filled when answered
        Row(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (i in 0 until total) {
                val filled = if (i < EQ_DIMENSIONS.size) answers[i] != 0 else vas != null
                Box(
                    Modifier.size(if (i == page) 22.dp else 16.dp)
                        .background(if (filled) MK.Teal else MK.Line, RoundedCornerShape(50)),
                )
            }
        }

        if (page < EQ_DIMENSIONS.size) {
            val dim = EQ_DIMENSIONS[page]
            DimensionPage(
                heading = dim.heading,
                options = dim.options,
                chosen = answers[page],
                onChoose = { answers[page] = it },
                onNext = { page++ },
                onPrevious = if (page > 0) ({ page-- }) else null,
                modifier = Modifier.weight(1f),
            )
        } else {
            VasPage(
                value = vas,
                onValue = { vas = it },
                saving = saving,
                error = error,
                onSend = ::send,
                onPrevious = { page-- },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun DimensionPage(
    heading: String,
    options: List<String>,
    chosen: Int,
    onChoose: (Int) -> Unit,
    onNext: () -> Unit,
    onPrevious: (() -> Unit)?,
    modifier: Modifier,
) {
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(EQ_INTRO, style = MaterialTheme.typography.bodyLarge)
            Text(heading, style = MaterialTheme.typography.headlineSmall, color = MK.TealDark)
            options.forEachIndexed { i, text ->
                OptionRow(text, selected = chosen == i + 1) { onChoose(i + 1) }
            }
        }
        NavButtons(
            onPrevious = onPrevious,
            nextLabel = Q.next,
            nextEnabled = chosen != 0,
            hint = if (chosen == 0) Q.pickOne else null,
            onNext = onNext,
        )
    }
}

/** One answer: the sentence and a big tick box on the right, like the paper form. */
@Composable
private fun OptionRow(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) MK.Mist else MK.Card, RoundedCornerShape(20.dp))
            .border(if (selected) 3.dp else 2.dp, if (selected) MK.Teal else MK.Line, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text, style = MaterialTheme.typography.titleMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.weight(1f),
        )
        Box(
            Modifier.size(48.dp)
                .background(if (selected) MK.Teal else Color.White, RoundedCornerShape(8.dp))
                .border(3.dp, if (selected) MK.Teal else MK.Ink, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Text("✓", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Black)
        }
    }
}

@Composable
private fun VasPage(
    value: Int?,
    onValue: (Int) -> Unit,
    saving: Boolean,
    error: String?,
    onSend: () -> Unit,
    onPrevious: () -> Unit,
    modifier: Modifier,
) {
    // sideways: words on the left, scale on the right (like the paper). Upright: words on top.
    TwoPane(modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 16.dp), spacing = 20.dp, firstShare = 0.5f, first = { half ->
        Column(half, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                EQ_VAS_LINES.forEach { line ->
                    Text("•  $line", style = MaterialTheme.typography.bodyLarge)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.padding(top = 6.dp),
                ) {
                    Text(EQ_YOUR_HEALTH, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Box(
                        Modifier.width(110.dp).height(72.dp)
                            .background(Color.White, RoundedCornerShape(10.dp))
                            .border(3.dp, MK.Ink, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(value?.toString() ?: "", fontSize = 40.sp, fontWeight = FontWeight.Black, color = MK.TealDark)
                    }
                }
                // fine tuning for shaky fingers
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BigOutlineButton("−", Modifier.weight(1f)) { onValue(((value ?: 50) - 1).coerceIn(0, 100)) }
                    BigOutlineButton("+", Modifier.weight(1f)) { onValue(((value ?: 50) + 1).coerceIn(0, 100)) }
                }
                error?.let {
                    Text(
                        it, style = MaterialTheme.typography.titleMedium, color = MK.Bad, fontWeight = FontWeight.Bold,
                        modifier = Modifier.fillMaxWidth().background(Color(0xFFF6E3E1), RoundedCornerShape(16.dp)).padding(12.dp),
                    )
                }
            }
            NavButtons(
                onPrevious = onPrevious,
                nextLabel = when {
                    saving -> Q.saving
                    error != null -> Q.tryAgain
                    else -> Q.submit
                },
                nextEnabled = value != null && !saving,
                hint = if (value == null) Q.tapScale else null,
                onNext = onSend,
            )
        }
    }, second = { half ->
        Column(half, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(EQ_VAS_BEST, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            VasScale(value, onValue, Modifier.weight(1f).width(200.dp).padding(vertical = 8.dp))
            Text(EQ_VAS_WORST, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        }
    })
}

/**
 * The 0-100 ruler from the paper form. Tap or drag anywhere on it; the X shows the answer.
 * Small ticks every 1, longer every 5, longest with a number every 10.
 */
@Composable
private fun VasScale(value: Int?, onValue: (Int) -> Unit, modifier: Modifier) {
    val setValue by rememberUpdatedState(onValue)
    val pad = 24f   // px above 100 and below 0, so the end labels are not cut off
    val numbers = remember {
        Paint().apply { isAntiAlias = true; typeface = Typeface.DEFAULT; textAlign = Paint.Align.LEFT }
    }
    val ink = MK.Ink
    val mark = MK.Bad

    fun toValue(y: Float, height: Float): Int {
        val usable = (height - 2 * pad).coerceAtLeast(1f)
        return (100f * (1f - (y - pad) / usable)).roundToInt().coerceIn(0, 100)
    }

    Canvas(
        modifier
            .pointerInput(Unit) { detectTapGestures { setValue(toValue(it.y, size.height.toFloat())) } }
            .pointerInput(Unit) {
                detectVerticalDragGestures { change, _ ->
                    change.consume()
                    setValue(toValue(change.position.y, size.height.toFloat()))
                }
            }
    ) {
        val usable = size.height - 2 * pad
        val cx = size.width * 0.4f
        fun yOf(v: Int) = pad + usable * (1f - v / 100f)
        numbers.textSize = (usable / 22f).coerceIn(22f, 44f)
        numbers.color = ink.toArgb()

        drawLine(ink, Offset(cx, yOf(100)), Offset(cx, yOf(0)), 4f)
        for (v in 0..100) {
            val y = yOf(v)
            val half = when {
                v % 10 == 0 -> size.width * 0.18f
                v % 5 == 0 -> size.width * 0.11f
                else -> size.width * 0.06f
            }
            drawLine(ink, Offset(cx - half, y), Offset(cx + half, y), if (v % 5 == 0) 3.5f else 2f)
            if (v % 10 == 0) {
                drawContext.canvas.nativeCanvas.drawText(
                    v.toString(), cx + size.width * 0.24f, y + numbers.textSize * 0.35f, numbers,
                )
            }
        }
        if (value != null) {
            val y = yOf(value)
            val s = size.width * 0.09f
            drawLine(mark, Offset(cx - s, y - s), Offset(cx + s, y + s), 9f, StrokeCap.Round)
            drawLine(mark, Offset(cx - s, y + s), Offset(cx + s, y - s), 9f, StrokeCap.Round)
        }
    }
}

@Composable
private fun NavButtons(
    onPrevious: (() -> Unit)?,
    nextLabel: String,
    nextEnabled: Boolean,
    hint: String?,
    onNext: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (hint != null) Text(hint, style = MaterialTheme.typography.bodyMedium, color = Color.DarkGray)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (onPrevious != null) BigOutlineButton(Q.previous, Modifier.weight(1f), onClick = onPrevious)
            BigButton(nextLabel, Modifier.weight(1f), color = MK.Orange, enabled = nextEnabled, onClick = onNext)
        }
    }
}

@Composable
private fun ThankYou(onDone: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
    ) {
        Text("🦦", fontSize = 110.sp)
        Text(Q.thanksTitle, style = MaterialTheme.typography.headlineMedium, color = MK.TealDark)
        Text(Q.thanksBody, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        BigButton(Q.done, Modifier.fillMaxWidth().height(110.dp), color = MK.Orange, onClick = onDone)
    }
}