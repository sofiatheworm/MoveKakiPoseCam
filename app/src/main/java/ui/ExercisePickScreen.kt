package com.movekaki.posecam.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.unit.sp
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
    fun Chips(compact: Boolean = false) {
        PlayerChip(T.onePlayer, players == 1, compact) { players = 1 }
        PlayerChip(T.twoPlayers, players == 2, compact) { players = 2 }
        PlayerChip(A.familyChip, players == 3, compact) { players = 3 }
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
            // sideways: one short line with Back, title and who is playing (slides sideways if needed),
            // so the exercise cards get most of the height
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlayerChip(T.back, false, compact = true) { app.go(Screen.Home) }
                Text(T.chooseExercise, style = MaterialTheme.typography.titleMedium, color = MK.TealDark, maxLines = 1, softWrap = false)
                Chips(compact = true)
            }
            // Two fill the screen; with more, the cards scroll sideways.
            Row(
                Modifier.weight(1f).fillMaxWidth()
                    .then(if (scroll) Modifier.horizontalScroll(rememberScrollState()) else Modifier)
                    .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                list.forEach { ex ->
                    val size = if (scroll) Modifier.width(380.dp).fillMaxHeight() else Modifier.weight(1f).fillMaxHeight()
                    ExerciseCard(ex, app.repsFor(ex), size) { play(ex) }
                }
                BalanceCard(if (scroll) Modifier.width(380.dp).fillMaxHeight() else Modifier.weight(1f).fillMaxHeight()) { app.go(Screen.Balance) }
            }
        }
    }
}

@Composable
private fun PlayerChip(text: String, selected: Boolean, compact: Boolean = false, onClick: () -> Unit) {
    // compact = smaller, for the short sideways screen
    Text(
        (if (selected) "✓ " else "") + text,
        style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
        color = if (selected) Color.White else MK.TealDark,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .heightIn(min = if (compact) 44.dp else 72.dp)
            .background(if (selected) MK.Teal else Color.White, RoundedCornerShape(36.dp))
            .border(if (compact) 3.dp else 4.dp, MK.Teal, RoundedCornerShape(36.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = if (compact) 16.dp else 24.dp, vertical = if (compact) 10.dp else 18.dp),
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

/**
 * Card for the one-leg balance game (books on the head, 15 seconds).
 * Laid out like the exercise cards: title on top, then the description next to the Start button,
 * so it fits on the short sideways screen too. The description shrinks its text to fit.
 */
@Composable
private fun BalanceCard(modifier: Modifier, onClick: () -> Unit) {
    MKCard(modifier.clickable(onClick = onClick)) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "📚 Balance game", style = MaterialTheme.typography.headlineSmall, color = MK.TealDark,
                textAlign = TextAlign.Center, maxLines = 1, softWrap = false,
            )
            Row(
                Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    "Stand on one leg for 15 seconds. Keep the books on your head!",
                    modifier = Modifier.weight(1f).fillMaxHeight().wrapContentHeight(Alignment.CenterVertically),
                    style = MaterialTheme.typography.titleMedium.copy(color = MK.Ink, textAlign = TextAlign.Center),
                    autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 20.sp, stepSize = 1.sp),
                )
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    BigButton(T.start, Modifier.fillMaxWidth(), color = MK.Orange, onClick = onClick)
                }
            }
        }
    }
}
