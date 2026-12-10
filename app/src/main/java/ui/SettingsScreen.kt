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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.movekaki.posecam.AppState
import com.movekaki.posecam.Screen
import com.movekaki.posecam.SessionRepository
import com.movekaki.posecam.i18n.A
import com.movekaki.posecam.i18n.Lang
import com.movekaki.posecam.i18n.Language
import com.movekaki.posecam.i18n.T

@Composable
fun SettingsScreen(app: AppState) {
    var s by remember { mutableStateOf(app.settings) }
    fun save(new: com.movekaki.posecam.data.Settings) { s = new; app.updateSettings(new) }

    Column(Modifier.fillMaxSize().background(MK.Cream)) {
        TopBar(T.settingsTitle, onBack = { app.go(Screen.Home) })
        TwoPane(Modifier.fillMaxSize().padding(16.dp), firstShare = 0.65f, first = { half ->
            Column(
                half.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                LanguagePicker(app)
                OutlinedTextField(
                    value = s.name, onValueChange = { save(s.copy(name = it)) },
                    label = { Text(T.yourName, fontSize = 22.sp) }, singleLine = true,
                    textStyle = TextStyle(fontSize = 30.sp), modifier = Modifier.fillMaxWidth(),
                )
                // who is logged in; patients also see where results are saved
                app.account?.let { a ->
                    MKCard(Modifier.fillMaxWidth(), color = Color(0xFFE8F5E9)) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(A.signedInAs(a.displayName, a.username, A.type(a.type)), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                            Text(
                                if (a.isPlayer) A.notSavedPlayer else T.savedAs(SessionRepository.PATIENT_ID),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
                if (!app.isPlayer) BigOutlineButton(T.getPlan, Modifier.fillMaxWidth()) { app.refreshPlan() }
                BigOutlineButton(A.logOut, Modifier.fillMaxWidth()) { app.logOut() }
            }
        }, second = { half ->
            Column(
                half.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ToggleRow(T.voiceGuidance, s.voiceOn) { save(s.copy(voiceOn = it)) }
                ToggleRow(T.demoToggle, s.demoMode) { save(s.copy(demoMode = it)) }
                ToggleRow(T.trackingToggle, s.showTracking) { save(s.copy(showTracking = it)) }
            }
        })
    }
}

/** Four big buttons, each language written in its own script so everyone can find theirs. */
@Composable
private fun LanguagePicker(app: AppState) {
    val current = Language.current
    MKCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(T.language, style = MaterialTheme.typography.titleLarge, color = MK.TealDark)
            Lang.entries.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { lang ->
                        val selected = lang == current
                        Text(
                            (if (selected) "✓ " else "") + lang.label,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            color = if (selected) Color.White else MK.TealDark,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 72.dp)
                                .background(if (selected) MK.Teal else Color.White, RoundedCornerShape(20.dp))
                                .border(4.dp, MK.Teal, RoundedCornerShape(20.dp))
                                .clickable { app.setLanguage(lang) }
                                .padding(horizontal = 12.dp, vertical = 18.dp),
                        )
                    }
                }
            }
            if (app.speaker.voiceMissing) {
                Text(T.voiceMissing, style = MaterialTheme.typography.bodyLarge, color = MK.Bad)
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