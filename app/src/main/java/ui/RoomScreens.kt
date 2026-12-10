package com.movekaki.posecam.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.movekaki.posecam.AppState
import com.movekaki.posecam.Screen
import com.movekaki.posecam.data.ExerciseType
import com.movekaki.posecam.data.GameRoom
import com.movekaki.posecam.data.Rooms
import com.movekaki.posecam.i18n.A
import com.movekaki.posecam.i18n.T

/**
 * Patient: makes a game room for [exercise] and shows the 4-digit code.
 * When the family member has joined, Start race opens the race on both phones.
 */
@Composable
fun HostRoomScreen(app: AppState, exercise: ExerciseType) {
    val me = app.account ?: return
    var code by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var room by remember { mutableStateOf<GameRoom?>(null) }
    val reps = app.repsFor(exercise)

    LaunchedEffect(Unit) {
        app.roomPlan = app.plan
        Rooms.create(me, exercise, reps) { c, e ->
            code = c
            if (e != null) error = A.errOther(e)
        }
    }
    DisposableEffect(code) {
        val c = code
        val reg = c?.let { Rooms.listen(it) { r -> room = r } }
        onDispose { reg?.remove() }
    }

    fun cancel() {
        code?.let { Rooms.leave(it, me, isHost = true) }
        app.go(Screen.Pick)
    }
    BackHandler { cancel() }

    val partner = room?.partnerOf(me.uid)

    Column(Modifier.fillMaxSize().background(MK.Cream)) {
        TopBar(A.inviteTitle, onBack = ::cancel)
        TwoPane(Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, bottom = 20.dp), spacing = 20.dp, firstShare = 0.6f, first = { half ->
            MKCard(half) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("${exercise.emoji} ${T.title(exercise)}", style = MaterialTheme.typography.titleLarge, color = MK.TealDark, textAlign = TextAlign.Center)
                    Text(T.reps(reps), style = MaterialTheme.typography.titleMedium, color = MK.Orange)
                    Text(A.gameCode, style = MaterialTheme.typography.titleMedium)
                    val c = code
                    if (c == null) {
                        Text(error ?: A.makingCode, style = MaterialTheme.typography.titleMedium, color = if (error != null) MK.Bad else MK.TealDark)
                    } else {
                        // spaced out so it is easy to read aloud: 4 8 2 7
                        Text(
                            c.toList().joinToString("  "),
                            fontSize = 80.sp, fontWeight = FontWeight.Black, color = MK.TealDark,
                            modifier = Modifier.background(Color(0xFFE0F7FA), RoundedCornerShape(24.dp)).padding(horizontal = 28.dp, vertical = 6.dp),
                        )
                    }
                    Text(A.shareCode, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                }
            }
        }, second = { half ->
            Column(
                half.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                MKCard(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("✅ ${me.displayName}", style = MaterialTheme.typography.titleLarge, color = PlayerColors[0])
                        if (partner != null) {
                            Text(A.hasJoined(partner.name), style = MaterialTheme.typography.titleLarge, color = PlayerColors[1])
                        } else {
                            Text(A.waitingFamily, style = MaterialTheme.typography.titleMedium, color = Color.DarkGray)
                        }
                    }
                }
                BigButton(
                    A.startRace, Modifier.fillMaxWidth().height(110.dp), color = MK.Orange,
                    enabled = code != null && partner != null,
                ) {
                    val c = code ?: return@BigButton
                    app.lastRoomCode = c
                    Rooms.start(c)
                    app.go(Screen.Game(exercise, 2, c))
                }
            }
        })
    }
}

/**
 * Family player (or a patient): types the code, then waits for the host to press Start race.
 */
@Composable
fun JoinRoomScreen(app: AppState) {
    val me = app.account ?: return
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var joined by remember { mutableStateOf<GameRoom?>(null) }

    fun join() {
        if (busy || code.length != 4) return
        busy = true; error = null
        Rooms.join(code, me) { r, e ->
            if (r == null) {
                busy = false
                error = A.roomError(e!!)
                return@join
            }
            Rooms.planFor(r) { plan ->
                busy = false
                if (plan == null) {
                    Rooms.leave(r.code, me, isHost = false)
                    error = A.errOther(r.exerciseTitle)
                } else {
                    app.roomPlan = plan
                    joined = r
                }
            }
        }
    }

    // after joining: follow the room until the host starts (or cancels)
    DisposableEffect(joined?.code) {
        val c = joined?.code
        val reg = c?.let {
            Rooms.listen(it) { r ->
                when {
                    r == null || r.status == Rooms.CLOSED -> { joined = null; error = A.roomClosed }
                    r.status == Rooms.RACING -> {
                        val type = app.roomPlan?.exercises?.firstOrNull() ?: return@listen
                        app.lastRoomCode = r.code
                        app.go(Screen.Game(type, 2, r.code))
                    }
                    else -> joined = r
                }
            }
        }
        onDispose { reg?.remove() }
    }

    fun back() {
        joined?.let { Rooms.leave(it.code, me, isHost = false) }
        app.go(Screen.Home)
    }
    BackHandler { back() }

    Column(Modifier.fillMaxSize().background(MK.Cream)) {
        TopBar(A.joinTitle, onBack = ::back)
        val r = joined
        Column(
            Modifier.fillMaxSize().padding(horizontal = 24.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (r == null) {
                Text(A.typeCode, style = MaterialTheme.typography.titleLarge, color = MK.TealDark)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = code,
                        onValueChange = { v -> code = v.filter { it.isDigit() }.take(4) },
                        singleLine = true,
                        textStyle = TextStyle(fontSize = 56.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.weight(1f),
                    )
                    BigButton(if (busy) A.pleaseWait else A.join, Modifier.weight(1f).height(100.dp), color = MK.Orange, enabled = !busy && code.length == 4) { join() }
                }
                error?.let {
                    Text(
                        it, style = MaterialTheme.typography.titleMedium, color = MK.Bad, fontWeight = FontWeight.Bold,
                        modifier = Modifier.fillMaxWidth().background(Color(0xFFFFEBEE), RoundedCornerShape(16.dp)).padding(12.dp),
                    )
                }
            } else {
                MKCard(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${r.exerciseEmoji} ${app.roomPlan?.exercises?.firstOrNull()?.let { T.title(it) } ?: r.exerciseTitle}", style = MaterialTheme.typography.titleLarge, color = MK.TealDark)
                        Text(T.reps(r.targetReps), style = MaterialTheme.typography.titleMedium, color = MK.Orange)
                        r.players.forEachIndexed { i, p ->
                            Text("✅ ${p.name}", style = MaterialTheme.typography.titleLarge, color = PlayerColors[i % PlayerColors.size])
                        }
                        Text(A.waitingHost(r.hostName), style = MaterialTheme.typography.titleMedium, color = Color.DarkGray)
                    }
                }
                app.roomPlan?.exercises?.firstOrNull()?.let { ex ->
                    T.steps(ex).forEachIndexed { i, s ->
                        Text("${i + 1}.  $s", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

/** Home screen for a family player: join a game, settings. */
@Composable
fun PlayerHomeScreen(app: AppState) {
    val name = app.account?.displayName ?: ""
    TwoPane(Modifier.fillMaxSize().background(MK.Cream).padding(24.dp), spacing = 24.dp, firstShare = 0.55f, first = { half ->
        Column(
            half.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("🚣", fontSize = 120.sp)
            Text(T.hello(name), style = MaterialTheme.typography.headlineMedium, color = MK.TealDark, textAlign = TextAlign.Center)
            Text(A.playerHome, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        }
    }, second = { half ->
        Column(
            half.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            BigButton(A.joinGame, Modifier.fillMaxWidth().height(120.dp), color = MK.Orange) { app.go(Screen.JoinRoom) }
            BigOutlineButton(T.settings, Modifier.fillMaxWidth()) { app.go(Screen.Settings) }
        }
    })
}