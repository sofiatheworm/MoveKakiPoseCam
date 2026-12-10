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
    val name = app.settings.name.ifBlank { "there" }

    Row(
        Modifier.fillMaxSize().background(MK.Cream).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // ---------- LEFT: pet ----------
        // Kept simple: name, a big Kaki, and two bars side by side.
        MKCard(Modifier.weight(1f).fillMaxHeight()) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("${pet.name} 🦦", style = MaterialTheme.typography.headlineSmall, color = MK.TealDark)
                    Text("Level ${pet.level}", style = MaterialTheme.typography.titleLarge, color = MK.Orange)
                }
                PetView(pet, eatingFood, eatKey, Modifier.weight(1f).fillMaxWidth())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    StatBar("Full 🍚", pet.fullness, MK.Orange, Modifier.weight(1f))
                    StatBar("Happy 😊", pet.happiness, Color(0xFFE91E63), Modifier.weight(1f))
                }
            }
        }

        // ---------- RIGHT: actions ----------
        Column(
            Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Hello, $name! 👋", style = MaterialTheme.typography.headlineMedium, color = MK.TealDark)
            // what Kaki says
            Text(
                "🦦 $speech",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.fillMaxWidth()
                    .background(Color(0xFFE0F7FA), RoundedCornerShape(24.dp))
                    .padding(horizontal = 20.dp, vertical = 14.dp),
            )
            Text(
                if (app.streak > 0) "🔥 ${app.streak}-day exercise streak!" else "Start your streak today!",
                style = MaterialTheme.typography.titleLarge, color = MK.Orange,
            )

            if (app.plan.physioNote.isNotBlank()) {
                MKCard(color = Color(0xFFFFF3E0)) {
                    Column {
                        Text("Message from your physio", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                        Text(app.plan.physioNote, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }

            BigButton("🚣  Start Exercise", Modifier.fillMaxWidth().height(120.dp), color = MK.Orange) {
                app.go(Screen.Pick)
            }

            // food bag: tap food to feed Kaki
            MKCard {
                Column {
                    Text("Tap food to feed ${pet.name}", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FoodType.entries.forEach { f ->
                            val count = app.food[f] ?: 0
                            FoodButton(f, count, Modifier.weight(1f)) {
                                when {
                                    count == 0 -> bubble = "No ${f.title} yet. Exercise to earn some!"
                                    app.feed(f) -> {
                                        eatingFood = f; eatKey++
                                        bubble = listOf("Yum yum! 😋", "Sedap! Thank you!", "Wah, my favourite!").random()
                                        app.sounds.pickup()
                                        app.speaker.say("Yum! Thank you!")
                                    }
                                    else -> bubble = "I'm too full! Maybe later 😅"
                                }
                            }
                        }
                    }
                }
            }

            BigOutlineButton("📈  My Progress", Modifier.fillMaxWidth()) { app.go(Screen.Progress) }
            BigOutlineButton("⚙️  Settings", Modifier.fillMaxWidth()) { app.go(Screen.Settings) }
        }
    }
}

@Composable
private fun FoodButton(food: FoodType, count: Int, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .border(4.dp, if (count > 0) MK.Orange else Color.LightGray, RoundedCornerShape(20.dp))
            .background(if (count > 0) Color(0xFFFFF8E1) else Color(0xFFF5F5F5), RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(food.emoji, fontSize = 52.sp)
        Text(food.title, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        Box(
            Modifier.padding(top = 6.dp).size(52.dp)
                .background(if (count > 0) MK.Orange else Color.LightGray, RoundedCornerShape(26.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text("$count", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 26.sp)
        }
    }
}