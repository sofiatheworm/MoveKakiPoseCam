package com.movekaki.posecam.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.movekaki.posecam.AppState
import com.movekaki.posecam.i18n.Q
import com.movekaki.posecam.i18n.T
import com.movekaki.posecam.Screen
import com.movekaki.posecam.data.FoodType
import com.movekaki.posecam.game.PetLogic
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(app: AppState) {
    val pet = app.pet
    var eatingFood by remember { mutableStateOf<FoodType?>(null) }
    var eatKey by remember { mutableIntStateOf(0) }
    var bubble by remember { mutableStateOf<String?>(null) }

    // a temporary message replaces Kaki's normal speech for a few seconds
    LaunchedEffect(bubble) {
        if (bubble != null) { delay(3000); bubble = null }
    }
    LaunchedEffect(Unit) { app.refreshPet() }

    val speech = bubble ?: PetLogic.speech(pet, app.exercisedToday, app.food.isNotEmpty())
    val name = app.settings.name.ifBlank { T.friend }

    // sideways: Kaki on the left, buttons on the right. Upright: Kaki on top, buttons below.
    TwoPane(Modifier.fillMaxSize().background(MK.Cream).padding(16.dp), firstShare = 0.42f, first = { half ->
        // ---------- pet ----------
        // Kept simple: name, a big Kaki, and two bars side by side.
        MKCard(half) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("${pet.name} 🦦", style = MaterialTheme.typography.headlineSmall, color = MK.TealDark)
                    Text(T.level(pet.level), style = MaterialTheme.typography.titleLarge, color = MK.Orange)
                }
                PetView(pet, eatingFood, eatKey, Modifier.weight(1f).fillMaxWidth())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    StatBar(T.full, pet.fullness, MK.Orange, Modifier.weight(1f))
                    StatBar(T.happy, pet.happiness, Color(0xFFC07A8A), Modifier.weight(1f))
                }
            }
        }
    }, second = { half ->
        // ---------- actions ----------
        Column(
            half.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(T.hello(name), style = MaterialTheme.typography.headlineMedium, color = MK.TealDark)
            // what Kaki says
            Text(
                "🦦 $speech",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.fillMaxWidth()
                    .background(MK.Mist, RoundedCornerShape(24.dp))
                    .padding(horizontal = 20.dp, vertical = 14.dp),
            )
            Text(
                if (app.streak > 0) T.streak(app.streak) else T.startStreak,
                style = MaterialTheme.typography.titleLarge, color = MK.Orange,
            )

            if (app.plan.physioNote.isNotBlank()) {
                MKCard(color = Color(0xFFF7EBDD)) {
                    Column {
                        Text(T.physioMessage, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                        Text(app.plan.physioNote, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }

            BigButton(T.startExercise, Modifier.fillMaxWidth().height(120.dp), color = MK.Orange) {
                app.go(Screen.Pick)
            }

            // food bag: tap food to feed Kaki
            MKCard {
                Column {
                    Text(T.tapFood(pet.name), style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FoodType.entries.forEach { f ->
                            val count = app.food[f] ?: 0
                            FoodButton(f, count, Modifier.weight(1f)) {
                                when {
                                    count == 0 -> bubble = T.noFoodYet(T.food(f))
                                    app.feed(f) -> {
                                        eatingFood = f; eatKey++
                                        bubble = T.yumLines.random()
                                        app.sounds.pickup()
                                        app.speaker.say(T.yumSpoken)
                                    }
                                    else -> bubble = T.tooFull
                                }
                            }
                        }
                    }
                }
            }

            BigOutlineButton(Q.homeButton, Modifier.fillMaxWidth()) { app.go(Screen.Eq5d) }
            BigOutlineButton(T.myProgress, Modifier.fillMaxWidth()) { app.go(Screen.Progress) }
            BigOutlineButton(T.settings, Modifier.fillMaxWidth()) { app.go(Screen.Settings) }
        }
    })
}

@Composable
private fun FoodButton(food: FoodType, count: Int, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .border(3.dp, if (count > 0) MK.Orange.copy(alpha = 0.6f) else MK.Line, RoundedCornerShape(20.dp))
            .background(if (count > 0) Color(0xFFF7EEDC) else Color(0xFFEFECE6), RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(food.emoji, fontSize = 52.sp)
        Text(T.food(food), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        Box(
            Modifier.padding(top = 6.dp).size(52.dp)
                .background(if (count > 0) MK.Orange else Color.LightGray, RoundedCornerShape(26.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text("$count", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 26.sp)
        }
    }
}