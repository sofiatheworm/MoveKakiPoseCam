package com.movekaki.posecam.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.movekaki.posecam.AppState
import com.movekaki.posecam.Screen
import com.movekaki.posecam.data.ExerciseType

@Composable
fun ExercisePickScreen(app: AppState) {
    var players by remember { mutableIntStateOf(1) }

    Column(Modifier.fillMaxSize().background(MK.Cream)) {
        // header: Back, title, and who is playing, all on one line to save space
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BigOutlineButton("← Back") { app.go(Screen.Home) }
            Text("Choose an exercise", style = MaterialTheme.typography.titleLarge, color = MK.TealDark, modifier = Modifier.weight(1f))
            PlayerChip("🙋 1 player", players == 1) { players = 1 }
            PlayerChip("👫 2 players", players == 2) { players = 2 }
        }
        Row(
            Modifier.weight(1f).fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            ExerciseType.entries.forEach { ex ->
                val enabled = ex in app.plan.enabled
                ExerciseCard(ex, app.repsFor(ex), enabled, Modifier.weight(1f).fillMaxHeight()) {
                    app.go(Screen.Game(ex, players))
                }
            }
        }
    }
}

@Composable
private fun PlayerChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        (if (selected) "✓ " else "") + text,
        style = MaterialTheme.typography.titleMedium,
        color = if (selected) Color.White else MK.TealDark,
        modifier = Modifier
            .heightIn(min = 72.dp)
            .background(if (selected) MK.Teal else Color.White, RoundedCornerShape(36.dp))
            .border(4.dp, MK.Teal, RoundedCornerShape(36.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 18.dp),
    )
}

/** The whole card can be tapped. The animated figure shows how to do the exercise. */
@Composable
private fun ExerciseCard(ex: ExerciseType, reps: Int, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    MKCard(modifier.alpha(if (enabled) 1f else 0.4f).clickable(enabled = enabled, onClick = onClick)) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${ex.emoji} ${ex.title}", style = MaterialTheme.typography.headlineSmall, color = MK.TealDark, textAlign = TextAlign.Center)
            Row(
                Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StickFigure(ex, Modifier.weight(1f).fillMaxHeight())
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (enabled) "$reps reps" else "Not in your plan",
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MK.Orange,
                        textAlign = TextAlign.Center,
                    )
                    BigButton("▶ Start", Modifier.fillMaxWidth(), color = MK.Orange, enabled = enabled, onClick = onClick)
                }
            }
        }
    }
}