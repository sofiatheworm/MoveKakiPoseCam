package com.movekaki.posecam.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.movekaki.posecam.AppState
import com.movekaki.posecam.i18n.T
import com.movekaki.posecam.Screen
import com.movekaki.posecam.data.AngleStats
import com.movekaki.posecam.data.ExerciseType
import com.movekaki.posecam.data.RoomPlayer
import com.movekaki.posecam.data.Rooms
import com.movekaki.posecam.i18n.A
import com.movekaki.posecam.exercise.ExerciseAnalyzer
import com.movekaki.posecam.exercise.FrameResult
import com.movekaki.posecam.game.RowingGame
import com.movekaki.posecam.pose.KP
import com.movekaki.posecam.pose.Person
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private enum class Phase { SETUP, COUNTDOWN, PLAYING, PAUSED, FINISHED }
private enum class ModelState { LOADING, READY, MISSING }

/**
 * The race. [players] = 1 or 2 people in front of this phone's camera.
 * [room] = the game code when racing a family member who is on another phone: then this camera
 * follows one person (boat 1), and boat 2 moves with the rep counts the other phone shares.
 */
@Composable
fun GameScreen(app: AppState, exercise: ExerciseType, players: Int, room: String? = null) {
    val context = LocalContext.current
    val online = room != null
    // the physio's plan, or for a family game the room's exercise
    val plan = remember { app.planForGame(room) }
    val reps = plan.repsFor(exercise)
    // angles, hold time and pace for this patient, from the database (kept for the whole race)
    val settings = remember { plan.settingsFor(exercise) }
    /** People this camera follows. */
    val localCount = if (online) 1 else players
    /** Boats on the river. */
    val boatCount = if (online) 2 else players
    var partner by remember { mutableStateOf<RoomPlayer?>(null) }

    // ---- camera permission ----
    var hasCamera by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var askedCamera by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        hasCamera = it; askedCamera = true
    }
    LaunchedEffect(Unit) {
        if (!hasCamera && !app.settings.demoMode) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    // keep the screen on while exercising
    DisposableEffect(Unit) {
        val window = (context as? ComponentActivity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    var modelState by remember { mutableStateOf(ModelState.LOADING) }
    val demo = app.settings.demoMode || modelState == ModelState.MISSING || (askedCamera && !hasCamera)

    var useFront by remember { mutableStateOf(true) }
    var phase by remember { mutableStateOf(Phase.SETUP) }
    var countdown by remember { mutableIntStateOf(3) }
    var game by remember { mutableStateOf<RowingGame?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var pausedAt by remember { mutableLongStateOf(0L) }

    var frame by remember { mutableStateOf<ImageBitmap?>(null) }
    var people by remember { mutableStateOf<List<Person>>(emptyList()) }
    var assigned by remember { mutableStateOf<List<Person?>>(List(localCount) { null }) }
    var results by remember { mutableStateOf<List<FrameResult?>>(List(localCount) { null }) }
    var visibleSince by remember { mutableLongStateOf(0L) }

    val analyzers = remember { List(localCount) { ExerciseAnalyzer.create(exercise, settings, plan.documents[exercise]) } }
    val names = when {
        online -> listOf(app.settings.name.ifBlank { T.you }, partner?.name ?: A.partner)
        players == 1 -> listOf(app.settings.name.ifBlank { T.you })
        else -> listOf(T.player(1), T.player(2))
    }

    // ---- family game on two phones: follow the other person's rep counts ----
    var appliedGood by remember { mutableIntStateOf(0) }
    var appliedBad by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { app.lastRoomCode = room; app.lastRoomName = null }
    LaunchedEffect(partner) { partner?.let { app.lastRoomName = it.name } }
    DisposableEffect(room) {
        val myUid = app.account?.uid
        val reg = if (room != null && myUid != null) Rooms.listen(room) { r -> partner = r?.partnerOf(myUid) } else null
        onDispose {
            reg?.remove()
            // leaving the race screen = this person has finished
            if (room != null && myUid != null) Rooms.finish(room, myUid)
        }
    }
    LaunchedEffect(partner, game) {
        val g = game ?: return@LaunchedEffect
        val p = partner ?: return@LaunchedEffect
        val t = System.currentTimeMillis()
        while (appliedGood < p.goodReps) { appliedGood++; g.onRep(1, true, T.praise.first(), t) }
        while (appliedBad < p.badReps) { appliedBad++; g.onRep(1, false, "✗", t) }
    }

    /** Shares this person's good and bad reps with the other phone (counts only). */
    fun shareReps() {
        val g = game ?: return
        val myUid = app.account?.uid ?: return
        if (room != null) Rooms.report(room, myUid, g.boats[0].goodReps, g.boats[0].badReps)
    }

    // ---- speak the instructions when the screen opens ----
    LaunchedEffect(Unit) {
        delay(600)
        app.speaker.say(T.spokenInstructions(exercise) + " " + T.introEnd, interrupt = true, allowRepeat = true)
    }

    fun startCountdown() {
        if (phase == Phase.SETUP) phase = Phase.COUNTDOWN
    }

    /** Handles one camera frame: who is who, run the exercise checker, feed the game. */
    fun onFrame(bmp: Bitmap, found: List<Person>) {
        val t = System.currentTimeMillis()
        analyzers.forEach { it.frameHeight = bmp.height.toFloat() }
        frame = bmp.asImageBitmap()
        people = found
        // choose the biggest people (closest to the camera), then left-to-right = player 1, 2
        val chosen = found.sortedByDescending { (it.right - it.left) * (it.bottom - it.top) }
            .take(localCount).sortedBy { it.centerX }
        val slots = List(localCount) { i -> chosen.getOrNull(i) }
        assigned = slots
        val res = slots.mapIndexed { i, p -> analyzers[i].process(p, t) }
        results = res

        when (phase) {
            Phase.SETUP -> {
                if (res.all { it.visible }) {
                    if (visibleSince == 0L) visibleSince = t
                    if (t - visibleSince > 2500) startCountdown()
                } else visibleSince = 0L
            }
            Phase.PLAYING -> {
                val g = game ?: return
                res.forEachIndexed { i, r ->
                    g.setVisible(i, r.visible)
                    val ev = r.event ?: return@forEachIndexed
                    g.onRep(i, ev.good, ev.message, t)
                    if (ev.good) {
                        app.sounds.good()
                        app.speaker.say(ev.message)
                    } else {
                        app.sounds.bad()
                        app.speaker.say(T.cue(ev.message), interrupt = true)   // tip is in English, translate it
                    }
                }
                if (res.any { !it.visible }) app.speaker.say(T.moveIntoView)
                if (online && res.any { it.event != null }) shareReps()
            }
            else -> {}
        }
    }

    /** Demo mode: buttons pretend to be reps (for testing without the camera / model). */
    fun demoRep(player: Int, good: Boolean) {
        val g = game ?: return
        if (phase != Phase.PLAYING) return
        g.onRep(player, good, if (good) T.praise.first() else "Keep your shoulders level", System.currentTimeMillis())
        if (good) app.sounds.good() else app.sounds.bad()
        if (online) shareReps()
    }

    // ---- countdown 3, 2, 1, Row! ----
    LaunchedEffect(phase) {
        if (phase == Phase.COUNTDOWN) {
            for (c in 3 downTo 1) {
                countdown = c
                app.speaker.say("$c", interrupt = true, allowRepeat = true)
                delay(1000)
            }
            countdown = 0
            app.speaker.say(T.rowSpoken, interrupt = true, allowRepeat = true)
            game = RowingGame(exercise, reps, boatCount, System.currentTimeMillis(), settings.tempoSec)
            phase = Phase.PLAYING
        }
    }

    // ---- game loop: runs every screen frame while playing ----
    LaunchedEffect(phase) {
        if (phase != Phase.PLAYING) return@LaunchedEffect
        val g = game ?: return@LaunchedEffect
        var last = withFrameMillis { it }
        while (isActive && phase == Phase.PLAYING) {
            val frameMs = withFrameMillis { it }
            val dt = ((frameMs - last) / 1000f).coerceIn(0f, 0.1f)
            last = frameMs
            val t = System.currentTimeMillis()
            val collectedBefore = g.pickups.count { it.collected }
            val finishedBefore = g.boats.count { it.finished }
            g.update(dt, t)
            if (g.pickups.count { it.collected } > collectedBefore) {
                app.sounds.pickup()
                app.speaker.say(T.gotFoodSpoken, interrupt = true)
            }
            if (g.boats.count { it.finished } > finishedBefore) app.sounds.finish()
            now = t
            // family game: my race ends when my own boat finishes
            if (online && g.boats[0].finished) g.stop(t)
            if (g.isOver) phase = Phase.FINISHED
        }
    }

    // ---- finished: celebrate, then results ----
    LaunchedEffect(phase) {
        if (phase == Phase.FINISHED) {
            val g = game ?: return@LaunchedEffect
            val b = g.boats[0]
            val msg = when {
                boatCount == 2 -> {
                    val winner = g.boats.filter { it.finished }.minByOrNull { it.finishedAtMs!! }
                    if (winner != null) T.winner(names[winner.index]) else T.goodEffortBoth
                }
                g.beatRival(b) -> T.beatRivalSpoken
                b.finished -> T.madeIt
                else -> T.goodEffortSpoken
            }
            app.speaker.say(msg, interrupt = true, allowRepeat = true)
            // keep animating confetti for a bit
            val end = System.currentTimeMillis() + 3500
            while (System.currentTimeMillis() < end) {
                withFrameMillis { }
                now = System.currentTimeMillis()
            }
            // the partner on another phone keeps their own food, so it isn't added to our bag
            val p2 = when {
                online -> g.result(1).copy(food = emptyMap())
                boatCount == 2 -> g.result(1)
                else -> null
            }
            app.onSessionFinished(
                g.result(0), p2,
                analyzers[0].state, analyzers[0].targetAngle,
                AngleStats(analyzers[0].avgAngle, analyzers[0].minAngle),
            )
        }
    }

    fun stopGame() {
        val g = game
        if (g == null) { app.go(if (app.isPlayer) Screen.Home else Screen.Pick); return }
        g.stop(System.currentTimeMillis())
        phase = Phase.FINISHED
    }

    fun togglePause() {
        val g = game ?: return
        if (phase == Phase.PLAYING) {
            pausedAt = System.currentTimeMillis(); phase = Phase.PAUSED
            app.speaker.say(T.pausedSpoken, interrupt = true, allowRepeat = true)
        } else if (phase == Phase.PAUSED) {
            g.shiftTime(System.currentTimeMillis() - pausedAt); phase = Phase.PLAYING
        }
    }

    // ---- camera runs in the background ----
    if (hasCamera && !app.settings.demoMode) {
        CameraBinder(
            useFront = useFront,
            onModelLoaded = { ok -> modelState = if (ok) ModelState.READY else ModelState.MISSING },
            onFrame = ::onFrame,
        )
    }

    // =================== LAYOUT ===================
    // Sideways: river on the left, camera on the right.
    // Upright: river on top, camera and meters underneath.
    val portrait = isPortrait()

    @Composable
    fun GameArea(m: Modifier) {
        Box(m) {
            val g = game
            if (g != null) {
                RiverView(g, now, names, Modifier.fillMaxSize())
                Hud(g, now, names, if (portrait) 165.dp else 220.dp, Modifier.align(Alignment.TopStart).padding(top = 36.dp, start = 12.dp))
                // upright the score cards fill the top, so the clock goes to the bottom corner
                Timer(
                    g, now,
                    if (portrait) Modifier.align(Alignment.BottomEnd).padding(10.dp)
                    else Modifier.align(Alignment.TopEnd).padding(top = 36.dp, end = 12.dp),
                )
            } else {
                SetupPanel(exercise, reps, phase, demo, onStart = ::startCountdown)
            }

            if (phase == Phase.COUNTDOWN) {
                BigCenterText(if (countdown > 0) "$countdown" else T.rowBig)
            }
            if (phase == Phase.PAUSED) BigCenterText(T.pausedBig)

            // control buttons
            Row(
                Modifier.align(Alignment.BottomStart).padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (phase == Phase.PLAYING || phase == Phase.PAUSED) {
                    BigButton(if (phase == Phase.PAUSED) T.go else T.rest, color = MK.Teal) { togglePause() }
                }
                if (phase != Phase.FINISHED) {
                    BigButton(if (game == null) T.backX else T.stop, color = MK.Bad) { stopGame() }
                }
            }
        }
    }

    @Composable
    fun CameraBox(m: Modifier) {
        Box(m.clip(RoundedCornerShape(16.dp)).background(Color.Black)) {
            CameraWithSkeleton(frame, people, assigned, Modifier.fillMaxSize())
            if (modelState == ModelState.LOADING) {
                Text(T.loadingAi, color = Color.White, modifier = Modifier.align(Alignment.Center))
            }
            BigButton("🔄", Modifier.align(Alignment.TopEnd).padding(6.dp), color = Color(0x88000000)) {
                useFront = !useFront
            }
        }
    }

    @Composable
    fun Statuses() {
        results.forEachIndexed { i, r -> PlayerStatus(i, names[i], r, app.settings.showTracking) }
    }

    if (portrait) {
        Column(Modifier.fillMaxSize().background(Color.Black)) {
            GameArea(Modifier.weight(0.58f).fillMaxWidth())
            Row(
                Modifier.weight(0.42f).fillMaxWidth().background(Color(0xFF102027)).padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (demo) {
                    DemoPanel(localCount, modelState == ModelState.MISSING, hasCamera, phase == Phase.PLAYING, ::demoRep)
                } else {
                    CameraBox(Modifier.weight(1f).fillMaxHeight())
                    Column(
                        Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) { Statuses() }
                }
            }
        }
    } else {
        Row(Modifier.fillMaxSize().background(Color.Black)) {
            GameArea(Modifier.weight(0.64f).fillMaxHeight())
            Column(
                Modifier.weight(0.36f).fillMaxHeight().background(Color(0xFF102027)).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (demo) {
                    DemoPanel(localCount, modelState == ModelState.MISSING, hasCamera, phase == Phase.PLAYING, ::demoRep)
                } else {
                    CameraBox(Modifier.fillMaxWidth().weight(1f))
                    Statuses()
                }
            }
        }
    }
}

@Composable
private fun BoxScope.BigCenterText(text: String) {
    Text(
        text,
        fontSize = 96.sp, fontWeight = FontWeight.Black, color = Color.White,
        modifier = Modifier.align(Alignment.Center)
            .background(Color(0x88000000), RoundedCornerShape(32.dp))
            .padding(horizontal = 40.dp, vertical = 10.dp),
    )
}

/** Before the race: show how to do the exercise. */
@Composable
private fun SetupPanel(exercise: ExerciseType, reps: Int, phase: Phase, demo: Boolean, onStart: () -> Unit) {
    Row(Modifier.fillMaxSize().background(MK.Cream).padding(20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        StickFigure(exercise, Modifier.weight(0.8f).fillMaxHeight())
        // scrolls if the text doesn't fit on a small phone
        Column(
            Modifier.weight(1.2f).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("${exercise.emoji} ${T.title(exercise)}", style = MaterialTheme.typography.headlineMedium, color = MK.TealDark)
            Text(T.goalReps(reps), style = MaterialTheme.typography.titleLarge, color = MK.Orange)
            T.steps(exercise).forEachIndexed { i, s ->
                Text("${i + 1}.  $s", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            }
            Text(
                "⚠️ ${T.safety(exercise)} ${T.stopIfPain}",
                style = MaterialTheme.typography.bodyLarge, color = MK.Bad, fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth().background(Color(0xFFFFEBEE), RoundedCornerShape(20.dp)).padding(14.dp),
            )
            if (phase == Phase.SETUP) {
                Text(
                    if (demo) T.demoPressStart else T.stepBack,
                    style = MaterialTheme.typography.titleMedium, color = MK.TealDark,
                )
                BigButton(T.startNow, Modifier.fillMaxWidth(), color = MK.Orange, onClick = onStart)
            }
            Spacer(Modifier.height(110.dp))   // room for the Back button in the corner
        }
    }
}

/** Race clock, top right of the river. */
@Composable
private fun Timer(g: RowingGame, nowMs: Long, modifier: Modifier) {
    val secs = ((nowMs - g.startTimeMs) / 1000).coerceAtLeast(0)
    Text(
        "⏱ ${secs / 60}:${"%02d".format(secs % 60)}",
        style = MaterialTheme.typography.titleLarge,
        modifier = modifier.background(Color(0xE6FFFFFF), RoundedCornerShape(20.dp)).padding(horizontal = 16.dp, vertical = 10.dp),
    )
}

/**
 * Score board on top of the river: one card per player.
 * [nowMs] must stay as a parameter: it changes every frame, which makes Compose redraw this
 * card. Without it, Compose sees the same game object and skips the redraw, so the numbers freeze.
 */
@Composable
private fun Hud(g: RowingGame, nowMs: Long, names: List<String>, cardWidth: Dp, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        g.boats.forEachIndexed { i, b ->
            // flash green for a moment after a good rep, red after a rep to fix
            val bg = when {
                nowMs - b.lastStrokeMs < 600 -> Color(0xF0C8E6C9)
                nowMs - b.lastWobbleMs < 600 -> Color(0xF0FFCDD2)
                else -> Color(0xE6FFFFFF)
            }
            Column(
                Modifier.background(bg, RoundedCornerShape(20.dp)).padding(14.dp).width(cardWidth),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(names[i], style = MaterialTheme.typography.titleMedium, color = PlayerColors[i])
                Text("✅ ${b.goodReps}    ❌ ${b.badReps}", style = MaterialTheme.typography.titleLarge)
                val left = (g.raceLength - b.distance).toInt().coerceAtLeast(0)
                Text(if (b.finished) T.finished else T.metresToGo(left), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                if (b.combo >= 2) Text(T.combo(b.combo), style = MaterialTheme.typography.bodyLarge, color = MK.Orange, fontWeight = FontWeight.Bold)
                Text(T.rhythm, style = MaterialTheme.typography.bodyMedium, color = Color.DarkGray)
                LinearProgressIndicator(
                    progress = { b.rhythm },
                    modifier = Modifier.fillMaxWidth().height(20.dp),
                    color = when {
                        b.rhythm >= 0.8f -> MK.Good
                        b.rhythm >= 0.5f -> MK.Orange
                        else -> MK.Bad
                    },
                    trackColor = Color(0x22000000),
                    strokeCap = StrokeCap.Round,
                )
            }
        }
    }
}

/** Camera picture with the AI skeleton drawn on top. */
@Composable
private fun CameraWithSkeleton(frame: ImageBitmap?, people: List<Person>, assigned: List<Person?>, modifier: Modifier) {
    Canvas(modifier) {
        val img = frame ?: return@Canvas
        val scale = minOf(size.width / img.width, size.height / img.height)
        val dw = img.width * scale
        val dh = img.height * scale
        val ox = (size.width - dw) / 2f
        val oy = (size.height - dh) / 2f
        drawImage(
            image = img,
            dstOffset = IntOffset(ox.toInt(), oy.toInt()),
            dstSize = IntSize(dw.toInt(), dh.toInt()),
        )
        fun map(x: Float, y: Float) = Offset(ox + x * scale, oy + y * scale)

        for (p in people) {
            val idx = assigned.indexOf(p)
            val color = if (idx >= 0) PlayerColors[idx] else Color.LightGray
            for ((a, b) in KP.BONES) {
                if (p.visible(a) && p.visible(b)) {
                    drawLine(color, map(p[a].x, p[a].y), map(p[b].x, p[b].y), 10f, StrokeCap.Round)
                }
            }
            for (k in p.keypoints) {
                if (k.score >= KP.MIN_SCORE) drawCircle(Color.White, 9f, map(k.x, k.y))
            }
        }
    }
}

/** Under the camera: is the player seen, live tip, and a lift meter. */
@Composable
private fun PlayerStatus(i: Int, name: String, r: FrameResult?, showNumbers: Boolean) {
    Column(
        Modifier.fillMaxWidth().background(Color(0xFF263238), RoundedCornerShape(16.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, color = PlayerColors[i], fontWeight = FontWeight.Bold, fontSize = 24.sp)
            Spacer(Modifier.width(8.dp))
            Text(
                when {
                    r == null -> T.lookingForYou
                    r.visible -> T.canSeeYou
                    else -> T.cantSeeYou
                },
                color = if (r?.visible == true) Color(0xFF81C784) else Color(0xFFFFB74D), fontSize = 24.sp, fontWeight = FontWeight.Bold,
            )
        }
        Text(T.howFar, color = Color.LightGray, fontSize = 20.sp)
        LinearProgressIndicator(
            progress = { r?.progress ?: 0f },
            modifier = Modifier.fillMaxWidth().height(24.dp),
            color = if ((r?.progress ?: 0f) >= 0.95f) Color(0xFF81C784) else PlayerColors[i],
            trackColor = Color(0x33FFFFFF),
            strokeCap = StrokeCap.Round,
        )
        r?.cue?.let { Text(it, color = Color(0xFFFFEB3B), fontSize = 28.sp, fontWeight = FontWeight.Bold, lineHeight = 34.sp) }
        if (showNumbers && r != null) Text(r.debug, color = Color.Gray, fontSize = 18.sp)
    }
}

/** Demo mode: tap buttons instead of moving. */
@Composable
private fun DemoPanel(players: Int, modelMissing: Boolean, hasCamera: Boolean, playing: Boolean, onRep: (Int, Boolean) -> Unit) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            when {
                !hasCamera -> T.noCamera
                modelMissing -> T.modelMissing
                else -> T.demoMode
            },
            color = Color.White, fontSize = 22.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
        )
        for (i in 0 until players) {
            Text(T.player(i + 1), color = PlayerColors[i], fontWeight = FontWeight.Bold, fontSize = 24.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BigButton(T.good, Modifier.weight(1f), color = MK.Good, enabled = playing) { onRep(i, true) }
                BigButton(T.bad, Modifier.weight(1f), color = MK.Bad, enabled = playing) { onRep(i, false) }
            }
        }
        Box(Modifier.fillMaxWidth().aspectRatio(1.4f))
    }
}