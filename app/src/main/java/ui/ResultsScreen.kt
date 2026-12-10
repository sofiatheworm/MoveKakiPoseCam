package com.movekaki.posecam.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.movekaki.posecam.AppState
import com.movekaki.posecam.Screen
import com.movekaki.posecam.data.SessionResult
import kotlinx.coroutines.delay

@Composable
fun ResultsScreen(app: AppState) {
    val r = app.lastResult
    if (r == null) {
        LaunchedEffect(Unit) { app.go(Screen.Home) }
        return
    }
    val r2 = app.lastResultP2

    LaunchedEffect(r) {
        delay(500)
        val foodCount = r.food.values.sum() + (r2?.food?.values?.sum() ?: 0)
        app.speaker.say(
            "You did ${r.goodReps} good reps and got ${r.stars} stars. " +
                    if (foodCount > 0) "You earned $foodCount food for Kaki!" else "Keep going to earn food for Kaki!",
            interrupt = true, allowRepeat = true,
        )
    }

    Row(Modifier.fillMaxSize().background(MK.Cream).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(
            Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                when {
                    r.beatRival -> "You beat Ah Huat! 🏆"
                    r.finished -> "You finished! 🎉"
                    else -> "Good effort! 💪"
                },
                style = MaterialTheme.typography.headlineLarge, color = MK.TealDark,
            )
            Stars(r.stars)
            // Session score and today's average, both out of 100 (saved to Firestore)
            MKCard(Modifier.fillMaxWidth(), color = Color(0xFFE3F2FD)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val score = app.lastScore
                    if (score != null) {
                        Text(
                            "Session score: $score / 100",
                            style = MaterialTheme.typography.headlineSmall, color = MK.TealDark, fontWeight = FontWeight.Bold,
                        )
                    } else {
                        val status = app.saveStatus ?: "Saving…"
                        Text(
                            status,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (status.startsWith("Not saved")) MK.Bad else MK.TealDark,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    app.todayAverage?.let {
                        Text("Today's average: $it / 100", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
            ResultCard(if (r2 != null) "Player 1" else "${r.exercise.emoji} ${r.exercise.title}", r)
            if (r2 != null) ResultCard("Player 2", r2)
        }

        // scrolls on small phones so nothing gets squashed
        Column(
            Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BigButton("🦦  Feed Kaki", Modifier.fillMaxWidth().height(104.dp), color = MK.Orange) { app.go(Screen.Home) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BigOutlineButton("🔁 Again", Modifier.weight(1f)) { app.go(Screen.Game(r.exercise, r.players)) }
                BigOutlineButton("📋 Other", Modifier.weight(1f)) { app.go(Screen.Pick) }
            }
            MKCard(Modifier.fillMaxWidth(), color = Color(0xFFFFF8E1)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Text("Food earned for Kaki", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(8.dp))
                    val all = r.food.toMutableMap()
                    r2?.food?.forEach { (k, v) -> all[k] = (all[k] ?: 0) + v }
                    if (all.isEmpty()) {
                        Text("No food this time.\nDo 3 good reps in a row to find food on the river!", style = MaterialTheme.typography.bodyLarge)
                    } else {
                        all.forEach { (food, n) ->
                            Text("${food.emoji}  ${food.title}  x$n", fontSize = 34.sp, fontWeight = FontWeight.Bold, lineHeight = 44.sp)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Tip: steady rhythm + combos = better food!",
                        style = MaterialTheme.typography.bodyMedium, color = Color.DarkGray,
                    )
                }
            }
        }
    }
}

@Composable
private fun Stars(n: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (i in 1..3) {
            val pop = remember { Animatable(0f) }
            LaunchedEffect(Unit) {
                delay(300L * i)
                pop.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
            }
            Text(if (i <= n) "⭐" else "☆", fontSize = 72.sp, modifier = Modifier.scale(pop.value), color = Color(0xFFFFC107))
        }
    }
}

@Composable
private fun ResultCard(title: String, r: SessionResult) {
    MKCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = MK.TealDark)
            Text("✅ Good reps: ${r.goodReps}", style = MaterialTheme.typography.titleMedium)
            if (r.badReps > 0) Text("❌ Reps to fix: ${r.badReps}", style = MaterialTheme.typography.titleMedium)
            Text("🎯 Correct form: ${(r.accuracy * 100).toInt()}%", style = MaterialTheme.typography.titleMedium)
            val racePct = if (r.raceLengthM > 0) (100 * r.distanceM / r.raceLengthM).coerceIn(0, 100) else 0
            Text("🚣 Rowed $racePct% of the race", style = MaterialTheme.typography.titleMedium)
            Text("⏱ Time: ${r.durationSec / 60} min ${r.durationSec % 60} s", style = MaterialTheme.typography.titleMedium)
            val top = r.mistakes.maxByOrNull { it.value }
            if (top != null) {
                Text("Next time: ${top.key}", style = MaterialTheme.typography.titleMedium, color = MK.Bad, fontWeight = FontWeight.Bold)
            }
        }
    }
}