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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.movekaki.posecam.AppState
import com.movekaki.posecam.i18n.T
import com.movekaki.posecam.Screen
import com.movekaki.posecam.data.ExerciseType
import com.movekaki.posecam.i18n.A

@Composable
fun ExercisePickScreen(app: AppState) {
    // 1 or 2 = people in front of this phone. 3 = race a family member on their own phone.
    var players by remember { mutableIntStateOf(1) }
    val portrait = isPortrait()

    // only the exercises in the patient's plan (what the physio assigned)
    val list = app.plan.exercises.filter { it in app.plan.enabled || !it.builtIn }
    // the balance game card is always added, so scroll once there are 2 exercises or more
    val scroll = list.size + 1 > 2
    fun play(ex: ExerciseType) = app.go(if (players == 3) Screen.HostRoom(ex) else Screen.Game(ex, players))

    @Composable
    fun Chips() {
        PlayerChip(T.onePlayer, players == 1) { players = 1 }
        PlayerChip(T.twoPlayers, players == 2) { players = 2 }
        PlayerChip(A.familyChip, players == 3) { players = 3 }
    }

    Column(Modifier.fillMaxSize().background(MK.Cream)) {
        if (portrait) {
            // upright: Back and title on one line, who is playing on the next (slides sideways if needed)
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    BigOutlineButton(T.back) { app.go(Screen.Home) }
                    Text(T.chooseExercise, style = MaterialTheme.typography.titleLarge, color = MK.TealDark)
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) { Chips() }
            }
            // cards one above the other; with more than two, they scroll up and down
            Column(
                Modifier.weight(1f).fillMaxWidth()
                    .then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                    .padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                list.forEach { ex ->
                    val size = if (scroll) Modifier.fillMaxWidth().height(300.dp) else Modifier.weight(1f).fillMaxWidth()
                    ExerciseCard(ex, app.repsFor(ex), size) { play(ex) }
                }
                BalanceCard(if (scroll) Modifier.fillMaxWidth().height(260.dp) else Modifier.weight(1f).fillMaxWidth()) { app.go(Screen.Balance) }
            }
        } else {
            // sideways: Back, title, and who is playing, all on one line to save space
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BigOutlineButton(T.back) { app.go(Screen.Home) }
                Text(T.chooseExercise, style = MaterialTheme.typography.titleLarge, color = MK.TealDark, modifier = Modifier.weight(1f))
                Chips()
            }
            // Two fill the screen; with more, the cards scroll sideways.
            Row(
                Modifier.weight(1f).fillMaxWidth()
                    .then(if (scroll) Modifier.horizontalScroll(rememberScrollState()) else Modifier)
                    .padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                list.forEach { ex ->
                    val size = if (scroll) Modifier.width(440.dp).fillMaxHeight() else Modifier.weight(1f).fillMaxHeight()
                    ExerciseCard(ex, app.repsFor(ex), size) { play(ex) }
                }
                BalanceCard(if (scroll) Modifier.width(360.dp).fillMaxHeight() else Modifier.weight(1f).fillMaxHeight()) { app.go(Screen.Balance) }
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
private fun ExerciseCard(ex: ExerciseType, reps: Int, modifier: Modifier, onClick: () -> Unit) {
    MKCard(modifier.clickable(onClick = onClick)) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${ex.emoji} ${T.title(ex)}", style = MaterialTheme.typography.headlineSmall, color = MK.TealDark, textAlign = TextAlign.Center)
            Row(
                Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StickFigure(ex, Modifier.weight(1f).fillMaxHeight())
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        T.reps(reps),
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MK.Orange,
                        textAlign = TextAlign.Center,
                    )
                    BigButton(T.start, Modifier.fillMaxWidth(), color = MK.Orange, onClick = onClick)
                }
            }
        }
    }
}

/** Card for the one-leg balance game (books on the head, 15 seconds). */
@Composable
private fun BalanceCard(modifier: Modifier, onClick: () -> Unit) {
    MKCard(modifier.clickable(onClick = onClick)) {
        Column(
            Modifier.fillMaxSize().padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        ) {
            Text("🧍📚 Balance game", style = MaterialTheme.typography.headlineSmall, color = MK.TealDark, textAlign = TextAlign.Center)
            Text(
                "Stand on one leg for 15 seconds. Keep the books on your head!",
                style = MaterialTheme.typography.titleMedium, color = MK.Ink, textAlign = TextAlign.Center,
            )
            BigButton(T.start, Modifier.fillMaxWidth(), color = MK.Orange, onClick = onClick)
        }
    }
}
