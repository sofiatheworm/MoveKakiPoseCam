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
import com.movekaki.posecam.i18n.T
import com.movekaki.posecam.Screen
import com.movekaki.posecam.data.SessionResult
import com.movekaki.posecam.i18n.A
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
            T.resultsSpoken(r.goodReps, r.stars, foodCount),
            interrupt = true, allowRepeat = true,
        )
    }

    // sideways: results left, buttons right. Upright: results on top, buttons below.
    TwoPane(Modifier.fillMaxSize().background(MK.Cream).padding(16.dp), firstShare = 0.6f, first = { half ->
        Column(
            half.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                when {
                    r.beatRival -> T.beatRivalTitle
                    r.finished -> T.finishedTitle
                    else -> T.goodEffortTitle
                },
                style = MaterialTheme.typography.headlineLarge, color = MK.TealDark,
            )
            Stars(r.stars)
            if (app.isPlayer) {
                MKCard(Modifier.fillMaxWidth(), color = Color(0xFFE3F2FD)) {
                    Text(A.notSavedPlayer, style = MaterialTheme.typography.titleMedium, color = MK.TealDark, fontWeight = FontWeight.Bold)
                }
            }
            // Session score and today's average, both out of 100 (saved to Firestore)
            if (!app.isPlayer) MKCard(Modifier.fillMaxWidth(), color = Color(0xFFE3F2FD)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val score = app.lastScore
                    if (score != null) {
                        Text(
                            T.sessionScore(score),
                            style = MaterialTheme.typography.headlineSmall, color = MK.TealDark, fontWeight = FontWeight.Bold,
                        )
                    } else {
                        val code = app.saveStatus ?: AppState.SAVE_SAVING
                        val failed = code == AppState.SAVE_NO_REPS || code.startsWith("ERR:")
                        Text(
                            when {
                                code == AppState.SAVE_SLOW -> T.stillSaving
                                code == AppState.SAVE_NO_REPS -> T.noRepsCounted
                                code.startsWith("ERR:") -> T.notSaved(code.removePrefix("ERR:"))
                                else -> T.saving
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = if (failed) MK.Bad else MK.TealDark,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    app.todayAverage?.let {
                        Text(T.todayAverage(it), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
            // family game on two phones: show names; same phone: Player 1 and 2
            val online = app.lastRoomCode != null
            val partnerName = app.lastRoomName
            ResultCard(
                when {
                    online -> app.settings.name.ifBlank { T.you }
                    r2 != null -> T.player(1)
                    else -> "${r.exercise.emoji} ${T.title(r.exercise)}"
                },
                r,
            )
            if (r2 != null) ResultCard(if (online) partnerName ?: A.partner else T.player(2), r2)
        }
    }, second = { half ->
        // scrolls on small phones so nothing gets squashed
        Column(
            half.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BigButton(if (app.isPlayer) A.home else T.feedKaki, Modifier.fillMaxWidth().height(104.dp), color = MK.Orange) { app.go(Screen.Home) }
            if (app.isPlayer) {
                BigOutlineButton(A.joinGame, Modifier.fillMaxWidth()) { app.go(Screen.JoinRoom) }
            } else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BigOutlineButton(T.again, Modifier.weight(1f)) {
                    // a family game makes a new code; the family member joins again
                    app.go(if (app.lastRoomCode != null) Screen.HostRoom(r.exercise) else Screen.Game(r.exercise, r.players))
                }
                BigOutlineButton(T.other, Modifier.weight(1f)) { app.go(Screen.Pick) }
            }
            // family players have no Kaki to feed
            if (!app.isPlayer) MKCard(Modifier.fillMaxWidth(), color = Color(0xFFFFF8E1)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Text(T.foodEarned, style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(8.dp))
                    val all = r.food.toMutableMap()
                    r2?.food?.forEach { (k, v) -> all[k] = (all[k] ?: 0) + v }
                    if (all.isEmpty()) {
                        Text(T.noFood, style = MaterialTheme.typography.bodyLarge)
                    } else {
                        all.forEach { (food, n) ->
                            Text("${food.emoji}  ${T.food(food)}  x$n", fontSize = 34.sp, fontWeight = FontWeight.Bold, lineHeight = 44.sp)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        T.foodTip,
                        style = MaterialTheme.typography.bodyMedium, color = Color.DarkGray,
                    )
                }
            }
        }
    })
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
            Text(T.goodRepsN(r.goodReps), style = MaterialTheme.typography.titleMedium)
            if (r.badReps > 0) Text(T.repsToFix(r.badReps), style = MaterialTheme.typography.titleMedium)
            Text(T.correctForm((r.accuracy * 100).toInt()), style = MaterialTheme.typography.titleMedium)
            val racePct = if (r.raceLengthM > 0) (100 * r.distanceM / r.raceLengthM).coerceIn(0, 100) else 0
            Text(T.rowedPercent(racePct), style = MaterialTheme.typography.titleMedium)
            Text(T.time(r.durationSec / 60, r.durationSec % 60), style = MaterialTheme.typography.titleMedium)
            val top = r.mistakes.maxByOrNull { it.value }
            if (top != null) {
                Text(T.nextTime(T.cue(top.key)), style = MaterialTheme.typography.titleMedium, color = MK.Bad, fontWeight = FontWeight.Bold)
            }
        }
    }
}