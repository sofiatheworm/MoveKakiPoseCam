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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.movekaki.posecam.AppState
import com.movekaki.posecam.Screen
import com.movekaki.posecam.data.AccountType
import com.movekaki.posecam.data.Accounts
import com.movekaki.posecam.i18n.A
import com.movekaki.posecam.i18n.Lang
import com.movekaki.posecam.i18n.Language

/** First screen when nobody is logged in: Log in or Create account, and the language. */
@Composable
fun WelcomeScreen(app: AppState) {
    TwoPane(Modifier.fillMaxSize().background(MK.Cream).padding(24.dp), spacing = 24.dp, firstShare = 0.45f, first = { half ->
        Column(
            half.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("🦦", fontSize = 120.sp)
            Text(A.welcomeTitle, style = MaterialTheme.typography.headlineMedium, color = MK.TealDark, textAlign = TextAlign.Center)
            Text(A.welcomeSub, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        }
    }, second = { half ->
        Column(
            half.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            BigButton(A.logIn, Modifier.fillMaxWidth().height(110.dp), color = MK.Orange) { app.go(Screen.LogIn) }
            BigButton(A.createAccount, Modifier.fillMaxWidth().height(110.dp)) { app.go(Screen.CreateAccount) }
            SmallLanguagePicker(app)
        }
    })
}

@Composable
fun LogInScreen(app: AppState) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun submit() {
        if (busy) return
        busy = true; error = null
        Accounts.logIn(username, password) { account, err, detail ->
            busy = false
            if (account != null) app.onSignedIn(account) else error = A.error(err!!, detail)
        }
    }

    Column(Modifier.fillMaxSize().background(MK.Cream)) {
        TopBar(A.logIn.substringAfter("  "), onBack = { app.go(Screen.Welcome) })
        Column(
            Modifier.fillMaxSize().padding(horizontal = 24.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            BigField(A.username, username, { username = it }, KeyboardType.Ascii)
            BigField(A.password, password, { password = it }, KeyboardType.Password, hidden = true)
            ErrorText(error)
            BigButton(if (busy) A.pleaseWait else A.logIn, Modifier.fillMaxWidth().height(100.dp), color = MK.Orange, enabled = !busy) { submit() }
            BigOutlineButton(A.createAccount, Modifier.fillMaxWidth()) { app.go(Screen.CreateAccount) }
        }
    }
}

@Composable
fun CreateAccountScreen(app: AppState) {
    var type by remember { mutableStateOf<AccountType?>(null) }
    var name by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var password2 by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun submit() {
        val t = type ?: return
        if (busy) return
        error = when {
            name.isBlank() -> A.nameMissing
            !Accounts.isValidUsername(Accounts.cleanUsername(username)) -> A.errUsername
            password.length < 6 -> A.errPasswordShort
            password != password2 -> A.passwordsDiffer
            else -> null
        }
        if (error != null) return
        busy = true
        Accounts.createAccount(username, password, name, t) { account, err, detail ->
            busy = false
            if (account != null) app.onSignedIn(account) else error = A.error(err!!, detail)
        }
    }

    Column(Modifier.fillMaxSize().background(MK.Cream)) {
        TopBar(A.createAccount.substringAfter("  "), onBack = { if (type != null) type = null else app.go(Screen.Welcome) })
        val t = type
        if (t == null) {
            // step 1: patient or family player, as two big cards
            Column(Modifier.fillMaxSize().padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(A.whoFor, style = MaterialTheme.typography.titleLarge, color = MK.TealDark)
                TwoPane(Modifier.fillMaxSize().padding(bottom = 20.dp), spacing = 20.dp, first = { half ->
                    TypeCard(A.patient, A.patientInfo, half) { type = AccountType.PATIENT }
                }, second = { half ->
                    TypeCard(A.player, A.playerInfo, half) { type = AccountType.PLAYER }
                })
            }
        } else {
            // step 2: name, username, password
            // sideways: two columns. Upright: one long list that scrolls.
            @Composable
            fun NameFields() {
                Text(if (t == AccountType.PATIENT) A.patient else A.player, style = MaterialTheme.typography.titleLarge, color = MK.TealDark)
                BigField(A.yourName, name, { name = it }, KeyboardType.Text)
                BigField(A.username, username, { username = it }, KeyboardType.Ascii, help = A.usernameHelp)
            }

            @Composable
            fun PasswordFields() {
                BigField(A.password, password, { password = it }, KeyboardType.Password, hidden = true, help = A.passwordHelp)
                BigField(A.passwordAgain, password2, { password2 = it }, KeyboardType.Password, hidden = true)
                ErrorText(error)
                BigButton(
                    if (busy) A.pleaseWait else A.createAccount,
                    Modifier.fillMaxWidth().height(100.dp), color = MK.Orange, enabled = !busy,
                ) { submit() }
            }

            if (isPortrait()) {
                Column(
                    Modifier.fillMaxSize().padding(horizontal = 24.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    NameFields()
                    PasswordFields()
                }
            } else {
                Row(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    Column(
                        Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) { NameFields() }
                    Column(
                        Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) { PasswordFields() }
                }
            }
        }
    }
}

@Composable
private fun TypeCard(title: String, info: String, modifier: Modifier, onClick: () -> Unit) {
    MKCard(modifier.clickable(onClick = onClick)) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, color = MK.TealDark)
            Text(info, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun BigField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    keyboard: KeyboardType,
    hidden: Boolean = false,
    help: String? = null,
) {
    Column {
        OutlinedTextField(
            value = value, onValueChange = onChange,
            label = { Text(label, fontSize = 22.sp) }, singleLine = true,
            textStyle = TextStyle(fontSize = 30.sp),
            visualTransformation = if (hidden) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = keyboard, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth(),
        )
        if (help != null) Text(help, fontSize = 20.sp, color = Color.DarkGray)
    }
}

@Composable
private fun ErrorText(error: String?) {
    if (error == null) return
    Text(
        error, style = MaterialTheme.typography.titleMedium, color = MK.Bad, fontWeight = FontWeight.Bold,
        modifier = Modifier.fillMaxWidth().background(Color(0xFFFFEBEE), RoundedCornerShape(16.dp)).padding(12.dp),
    )
}

/** Language buttons for the Welcome screen, so people can read the rest. */
@Composable
private fun SmallLanguagePicker(app: AppState) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Lang.entries.forEach { lang ->
            val selected = lang == Language.current
            Text(
                lang.label,
                fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                color = if (selected) Color.White else MK.TealDark,
                modifier = Modifier.weight(1f)
                    .background(if (selected) MK.Teal else Color.White, RoundedCornerShape(16.dp))
                    .border(3.dp, MK.Teal, RoundedCornerShape(16.dp))
                    .clickable { app.setLanguage(lang) }
                    .padding(vertical = 14.dp),
            )
        }
    }
}