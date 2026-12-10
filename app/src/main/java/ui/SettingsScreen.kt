package com.movekaki.posecam.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.movekaki.posecam.AppState
import com.movekaki.posecam.Screen
import com.movekaki.posecam.SessionRepository

@Composable
fun SettingsScreen(app: AppState) {
    var s by remember { mutableStateOf(app.settings) }
    fun save(new: com.movekaki.posecam.data.Settings) { s = new; app.updateSettings(new) }

    Column(Modifier.fillMaxSize().background(MK.Cream)) {
        TopBar("Settings", onBack = { app.go(Screen.Home) })
        Row(Modifier.fillMaxSize().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = s.name, onValueChange = { save(s.copy(name = it)) },
                    label = { Text("Your name", fontSize = 22.sp) }, singleLine = true,
                    textStyle = TextStyle(fontSize = 30.sp), modifier = Modifier.fillMaxWidth(),
                )
                MKCard(Modifier.fillMaxWidth(), color = Color(0xFFE8F5E9)) {
                    Text(
                        "☁️ Results are saved to Firebase as patient \"${SessionRepository.PATIENT_ID}\". Your physio can see them.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                BigOutlineButton("🔄 Get my exercise plan", Modifier.fillMaxWidth()) { app.refreshPlan() }
            }
            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ToggleRow("🔊 Voice guidance", s.voiceOn) { save(s.copy(voiceOn = it)) }
                ToggleRow("🧪 Demo mode (tap buttons, no camera)", s.demoMode) { save(s.copy(demoMode = it)) }
                ToggleRow("🔢 Show tracking numbers (for tuning)", s.showTracking) { save(s.copy(showTracking = it)) }
            }
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    MKCard(Modifier.fillMaxWidth().clickable { onChange(!checked) }) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            // the normal switch is small, so draw it 1.5x bigger
            Switch(checked = checked, onCheckedChange = onChange, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp).scale(1.5f))
        }
    }
}