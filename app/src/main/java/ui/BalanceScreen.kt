package com.movekaki.posecam.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.movekaki.posecam.AppState
import com.movekaki.posecam.Screen
import com.movekaki.posecam.game.BalanceGame
import com.movekaki.posecam.game.BalancePhase
import com.movekaki.posecam.game.BalanceState
import com.movekaki.posecam.i18n.T
import com.movekaki.posecam.pose.KP
import com.movekaki.posecam.pose.Person
import com.movekaki.posecam.util.BalanceAudio
import kotlin.math.abs

/** Colours of the books, bottom to top. */
private val BookColors = listOf(
    Color(0xFFBF6F42), Color(0xFF3F7A7C), Color(0xFFD9A441), Color(0xFF7A5C99), Color(0xFF4F7F56),
)

/** How long the falling-books animation lasts. */
private const val FALL_ANIM_MS = 1400L

/**
 * Balance game: stand on one leg for 15 seconds with a stack of books on your head.
 * The books lean with your centre of gravity. Lean too far, or put your foot down, and they fall.
 * 1 or 2 players in the same camera picture: player 1 is on the left of the screen, player 2 on the right.
 */
@Composable
fun BalanceScreen(app: AppState) {
    val context = LocalContext.current

    // ---- camera permission ----
    var hasCamera by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasCamera = it }
    LaunchedEffect(Unit) { if (!hasCamera) permissionLauncher.launch(Manifest.permission.CAMERA) }

    // keep the screen on while playing
    DisposableEffect(Unit) {
        val window = (context as? ComponentActivity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    // ---- music and sound effects (made in code, see util/BalanceAudio.kt) ----
    val audio = remember { BalanceAudio() }
    var muted by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        audio.startMusic()
        onDispose { audio.release() }
    }
    // pause the music when the app goes to the background, carry on when it comes back
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            when (e) {
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> audio.pauseMusic()
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> audio.startMusic()
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }

    var players by remember { mutableIntStateOf(1) }
    var fillCamera by remember { mutableStateOf(true) }

    // full screen while playing sideways (TV mode): hide the status bar and the navigation bar.
    // Swipe from the edge to see them for a moment.
    val portraitNow = isPortrait()
    DisposableEffect(portraitNow) {
        val activity = context as? ComponentActivity
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        if (!portraitNow && window != null && controller != null) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            // also draw into the camera notch area, so there is no empty strip at the side
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
        }
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }
    val games = remember { List(2) { BalanceGame() } }
    var states by remember { mutableStateOf(List(2) { BalanceState() }) }
    var frame by remember { mutableStateOf<ImageBitmap?>(null) }
    var assigned by remember { mutableStateOf<List<Person?>>(listOf(null, null)) }
    var useFront by remember { mutableStateOf(true) }
    var modelOk by remember { mutableStateOf<Boolean?>(null) }   // null = still loading
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val names = if (players == 1) listOf(app.settings.name.ifBlank { T.you }) else listOf(T.player(1), T.player(2))

    fun restart() {
        games.forEach { it.reset() }
        states = List(2) { BalanceState(message = "Lift one foot off the floor to start") }
    }

    // no voice in the balance game (music and sound effects only): stop anything still being said
    LaunchedEffect(Unit) { app.speaker.stop() }

    // sound effects: books hitting the floor, and a jingle for 15 seconds
    val fellTimes = states.map { it.fellAtMillis }
    val playedFalls = remember { mutableSetOf<Long>() }
    LaunchedEffect(fellTimes) {
        fellTimes.filterNotNull().filter { it !in playedFalls }.forEach { playedFalls += it; audio.booksFall() }
    }
    val wins = states.take(players).count { it.phase == BalancePhase.WON }
    var lastWins by remember { mutableIntStateOf(0) }
    LaunchedEffect(wins) {
        if (wins > lastWins) audio.win()
        lastWins = wins
    }

    // redraw every screen frame while books are falling
    LaunchedEffect(fellTimes) {
        val last = fellTimes.filterNotNull().maxOrNull() ?: return@LaunchedEffect
        while (System.currentTimeMillis() - last < FALL_ANIM_MS + 100) {
            withFrameMillis { }
            now = System.currentTimeMillis()
        }
    }

    fun onFrame(bmp: Bitmap, found: List<Person>) {
        frame = bmp.asImageBitmap()
        // the biggest people (closest to the camera), then left to right = player 1, 2
        val chosen = found.sortedByDescending { (it.right - it.left) * (it.bottom - it.top) }
            .take(players).sortedBy { it.centerX }
        val slots = List(2) { i -> if (i < players) chosen.getOrNull(i) else null }
        assigned = slots
        val t = System.currentTimeMillis()
        states = List(2) { i -> if (i < players) games[i].update(slots[i], t) else states[i] }
        now = t
    }

    if (hasCamera) {
        CameraBinder(
            useFront = useFront,
            onModelLoaded = { ok -> modelOk = ok },
            onFrame = ::onFrame,
        )
    }

    fun back() = app.go(if (app.isPlayer) Screen.Home else Screen.Pick)

    @Composable
    fun CameraBox(m: Modifier) {
        Box(m.clip(RoundedCornerShape(16.dp)).background(Color.Black)) {
            BalanceCanvas(frame, assigned.take(players), states.take(players), players, now, Modifier.fillMaxSize())
            val overlay = when {
                !hasCamera -> "Camera permission is needed for this game"
                modelOk == false -> "The pose model (pose.tflite) is missing"
                modelOk == null -> T.loadingAi
                else -> null
            }
            if (overlay != null) {
                Text(overlay, color = Color.White, fontSize = 22.sp, textAlign = TextAlign.Center, modifier = Modifier.align(Alignment.Center).padding(16.dp))
            }
            BigButton("🔄", Modifier.align(Alignment.TopEnd).padding(6.dp), color = Color(0x88000000)) { useFront = !useFront }
            // music and sound on / off
            BigButton(if (muted) "🔇" else "🔊", Modifier.align(Alignment.TopStart).padding(6.dp), color = Color(0x88000000)) {
                muted = !muted
                audio.muted = muted
            }
        }
    }

    @Composable
    fun Panel(m: Modifier) {
        Column(
            m.background(Color(0xFF102027)).padding(12.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 1 or 2 players
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BigButton(T.onePlayer, color = if (players == 1) MK.Teal else Color(0xFF37474F)) {
                    if (players != 1) { players = 1; restart() }
                }
                BigButton(T.twoPlayers, color = if (players == 2) MK.Teal else Color(0xFF37474F)) {
                    if (players != 2) { players = 2; restart() }
                }
            }
            if (players == 1) {
                BalanceInfo(states[0], null, big = true)
            } else {
                val all = states.take(2)
                if (all.all { it.phase == BalancePhase.FELL || it.phase == BalancePhase.WON }) {
                    Text("🏆 " + balanceWinner(all, names), color = MK.Orange, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (i in 0..1) {
                        Column(
                            Modifier.weight(1f).background(Color(0xFF263238), RoundedCornerShape(16.dp)).padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            BalanceInfo(states[i], names[i] to PlayerColors[i], big = false)
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BigOutlineButton(T.back) { back() }
                if (states.take(players).any { it.phase != BalancePhase.READY }) {
                    BigButton("Try again", color = MK.Orange) { restart() }
                }
            }
        }
    }

    if (isPortrait()) {
        Column(Modifier.fillMaxSize().background(Color.Black)) {
            CameraBox(Modifier.weight(0.58f).fillMaxWidth().padding(8.dp))
            Panel(Modifier.weight(0.42f).fillMaxWidth())
        }
    } else {
        // Sideways = TV mode (phone mirrored to a TV): camera on the left, the players' stats on the right.
        // Small controls sit on top of the camera picture so it can be as big as possible.
        Row(Modifier.fillMaxSize().background(Color.Black)) {
            Box(Modifier.weight(0.64f).fillMaxHeight().clipToBounds().background(Color.Black)) {
                BalanceCanvas(frame, assigned.take(players), states.take(players), players, now, Modifier.fillMaxSize(), fill = fillCamera)
                val overlay = when {
                    !hasCamera -> "Camera permission is needed for this game"
                    modelOk == false -> "The pose model (pose.tflite) is missing"
                    modelOk == null -> T.loadingAi
                    else -> null
                }
                if (overlay != null) {
                    Text(overlay, color = Color.White, fontSize = 22.sp, textAlign = TextAlign.Center, modifier = Modifier.align(Alignment.Center).padding(16.dp))
                }
                // top: sound, 1 / 2 players, flip camera
                Row(Modifier.align(Alignment.TopStart).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallButton(if (muted) "🔇" else "🔊") { muted = !muted; audio.muted = muted }
                    SmallButton("1P", selected = players == 1) { if (players != 1) { players = 1; restart() } }
                    SmallButton("2P", selected = players == 2) { if (players != 2) { players = 2; restart() } }
                }
                Row(Modifier.align(Alignment.TopEnd).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // fill the screen (edges cut off) or show the whole picture (black bars at the sides)
                    SmallButton(if (fillCamera) "Fit" else "Fill") { fillCamera = !fillCamera }
                    SmallButton("🔄") { useFront = !useFront }
                }
                // bottom: back and try again
                Row(Modifier.align(Alignment.BottomStart).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallButton(T.back) { back() }
                    if (states.take(players).any { it.phase != BalancePhase.READY }) {
                        SmallButton("↻ Try again", color = MK.Orange) { restart() }
                    }
                }
                // big result in the middle of the picture when the round is over
                val all = states.take(players)
                val banner = when {
                    players == 2 && all.all { it.phase == BalancePhase.FELL || it.phase == BalancePhase.WON } -> "🏆 " + balanceWinner(all, names)
                    players == 1 && all[0].phase == BalancePhase.WON -> "🏆 You win!"
                    players == 1 && all[0].phase == BalancePhase.FELL -> "📚 The books fell!"
                    else -> null
                }
                if (banner != null) {
                    Text(
                        banner, color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Black,
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp)
                            .background(Color(0xCC000000), RoundedCornerShape(16.dp)).padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                }
            }
            // stats on the right, one card per player, stacked
            Column(
                Modifier.weight(0.36f).fillMaxHeight().background(Color(0xFF102027)).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (i in 0 until players) {
                    TvStats(
                        states[i], names[i], if (players == 2) PlayerColors[i] else MK.Teal,
                        Modifier.weight(1f).fillMaxWidth(),
                    )
                }
            }
        }
    }
}

/** Small button for TV mode (the controls don't need to be big there). */
@Composable
private fun SmallButton(
    text: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    color: Color = Color(0x99000000),
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier.height(40.dp),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = if (selected) MK.Teal else color, contentColor = Color.White),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
    ) { Text(text, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
}

/** One player's stats card for TV mode: name and time, two bars, the tip, then lean, steady and best. */
@Composable
private fun TvStats(s: BalanceState, name: String, color: Color, modifier: Modifier) {
    val leanPct = (abs(s.lean) / BalanceGame.FALL_LEAN * 100f).coerceIn(0f, 100f)
    val leanColor = when {
        abs(s.lean) < BalanceGame.STEADY_LEAN -> MK.Good
        abs(s.lean) < BalanceGame.FALL_LEAN -> Color(0xFFD9A441)
        else -> MK.Bad
    }
    val big = when (s.phase) {
        BalancePhase.WON -> "🏆 15.0s"
        BalancePhase.FELL -> "📚 ${"%.1f".format(balancedSeconds(s))}s"
        BalancePhase.BALANCING -> "${"%.1f".format(s.secondsLeft)}s"
        BalancePhase.READY -> "Ready"
    }
    val bigColor = when (s.phase) {
        BalancePhase.WON -> MK.Good
        BalancePhase.FELL -> MK.Bad
        else -> Color.White
    }
    Column(
        modifier.background(Color(0xFF1B262C), RoundedCornerShape(12.dp))
            .border(3.dp, color, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, color = color, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
            Text(big, color = bigColor, fontSize = 28.sp, fontWeight = FontWeight.Black, maxLines = 1, softWrap = false)
        }
        LinearProgressIndicator(
            progress = { 1f - s.secondsLeft / BalanceGame.GAME_SECONDS },
            modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)),
            color = MK.Orange, trackColor = Color(0xFF37474F),
        )
        LinearProgressIndicator(
            progress = { leanPct / 100f },
            modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)),
            color = leanColor, trackColor = Color(0xFF37474F),
        )
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text("Lean ${leanPct.toInt()}%", color = leanColor, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            Text("Steady ${s.stability}%", color = Color.White, fontSize = 14.sp, maxLines = 1, softWrap = false)
            Text("Best ${"%.1f".format(s.bestSeconds)}s", color = Color(0xFFB0BEC5), fontSize = 14.sp, maxLines = 1, softWrap = false)
        }
        // the tip uses the space that is left, and shrinks its text to fit, so it is never cut off
        BasicText(
            s.message.lineSequence().first(),
            modifier = Modifier.weight(1f).fillMaxWidth(),
            style = TextStyle(color = Color(0xFFCFD8DC)),
            autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 15.sp, stepSize = 0.5.sp),
        )
    }
}

/** Seconds a player stayed balanced in their last try. */
private fun balancedSeconds(s: BalanceState) = BalanceGame.GAME_SECONDS - s.secondsLeft

/** Who won a 2-player game (both have finished): whoever balanced longer. */
private fun balanceWinner(all: List<BalanceState>, names: List<String>): String {
    val a = balancedSeconds(all[0]); val b = balancedSeconds(all[1])
    return when {
        abs(a - b) < 0.3f -> if (all.all { it.phase == BalancePhase.WON }) "Both of you did it! It's a tie!" else "It's a tie!"
        a > b -> "${names[0]} wins!"
        else -> "${names[1]} wins!"
    }
}

/** Timer, result, lean meter and tips for one player. [who] = name and colour in a 2-player game. */
@Composable
private fun BalanceInfo(s: BalanceState, who: Pair<String, Color>?, big: Boolean) {
    if (who != null) Text(who.first, color = who.second, fontSize = 24.sp, fontWeight = FontWeight.Bold)
    val title = when (s.phase) {
        BalancePhase.WON -> if (big) "🏆 You win!" else "🏆 15 s!"
        BalancePhase.FELL -> if (big) "📚 The books fell!" else "📚 Fell at ${"%.1f".format(balancedSeconds(s))} s"
        BalancePhase.BALANCING -> "⏱ ${"%.1f".format(s.secondsLeft)} s"
        BalancePhase.READY -> if (big) "🧍 Balance game" else "🧍 Ready"
    }
    val titleColor = when (s.phase) {
        BalancePhase.WON -> MK.Good
        BalancePhase.FELL -> MK.Bad
        else -> Color.White
    }
    Text(title, color = titleColor, fontSize = if (big) 40.sp else 26.sp, fontWeight = FontWeight.Bold)
    LinearProgressIndicator(
        progress = { 1f - s.secondsLeft / BalanceGame.GAME_SECONDS },
        modifier = Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp)),
        color = MK.Orange,
        trackColor = Color(0xFF37474F),
    )

    // lean meter: 100% = about to fall
    val leanPct = (abs(s.lean) / BalanceGame.FALL_LEAN * 100f).coerceIn(0f, 100f)
    val leanColor = when {
        abs(s.lean) < BalanceGame.STEADY_LEAN -> MK.Good
        abs(s.lean) < BalanceGame.FALL_LEAN -> Color(0xFFD9A441)
        else -> MK.Bad
    }
    Text("Lean: ${leanPct.toInt()}%", color = Color.White, fontSize = if (big) 22.sp else 18.sp)
    LinearProgressIndicator(
        progress = { leanPct / 100f },
        modifier = Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp)),
        color = leanColor,
        trackColor = Color(0xFF37474F),
    )
    Text(
        "Steady: ${s.stability}%    Best: ${"%.1f".format(s.bestSeconds)} s",
        color = Color(0xFFB0BEC5), fontSize = if (big) 20.sp else 16.sp,
    )
    Text(s.message, color = Color.White, fontSize = if (big) 22.sp else 17.sp)
}

/** Camera picture, and for each player: skeleton, centre-of-gravity line, and the stack of books on the head. */
@Composable
private fun BalanceCanvas(frame: ImageBitmap?, people: List<Person?>, states: List<BalanceState>, players: Int, now: Long, modifier: Modifier, fill: Boolean = false) {
    Canvas(modifier) {
        val img = frame ?: return@Canvas
        // fit = whole picture inside the box (black bars), fill = picture covers the box (edges cut off)
        val scale = if (fill) maxOf(size.width / img.width, size.height / img.height)
        else minOf(size.width / img.width, size.height / img.height)
        val dw = img.width * scale
        val dh = img.height * scale
        val ox = (size.width - dw) / 2f
        val oy = (size.height - dh) / 2f
        // bottom of the picture that can be seen (the books land here)
        val floorY = minOf(oy + dh, size.height)
        drawImage(img, dstOffset = IntOffset(ox.toInt(), oy.toInt()), dstSize = IntSize(dw.toInt(), dh.toInt()))
        fun map(x: Float, y: Float) = Offset(ox + x * scale, oy + y * scale)

        people.forEachIndexed { i, person ->
            if (person == null) return@forEachIndexed
            val s = states[i]
            // in a 2-player game each skeleton has the player's colour; alone it shows how steady you are
            val boneColor = when {
                players == 2 -> PlayerColors[i]
                s.phase == BalancePhase.FELL -> MK.Bad
                s.phase == BalancePhase.WON -> MK.Good
                abs(s.lean) < BalanceGame.STEADY_LEAN -> MK.Good
                else -> Color(0xFFD9A441)
            }
            for ((a, b) in KP.BONES) {
                if (person.visible(a) && person.visible(b)) {
                    drawLine(boneColor, map(person[a].x, person[a].y), map(person[b].x, person[b].y), 10f, StrokeCap.Round)
                }
            }
            for (k in person.keypoints) if (k.score >= KP.MIN_SCORE) drawCircle(Color.White, 8f, map(k.x, k.y))

            // need the head and both shoulders to place the books
            if (!person.visible(KP.NOSE) || !person.visible(KP.L_SHOULDER) || !person.visible(KP.R_SHOULDER)) return@forEachIndexed
            val nose = map(person[KP.NOSE].x, person[KP.NOSE].y)
            val ls = map(person[KP.L_SHOULDER].x, person[KP.L_SHOULDER].y)
            val rs = map(person[KP.R_SHOULDER].x, person[KP.R_SHOULDER].y)
            val shoulderMidY = (ls.y + rs.y) / 2f
            val headTop = Offset(nose.x, nose.y - 0.75f * (shoulderMidY - nose.y))
            val bookW = (abs(ls.x - rs.x) * 0.75f).coerceAtLeast(60f)
            val bookH = bookW * 0.22f

            // line from the head straight down: where the centre of gravity should be
            if (s.phase == BalancePhase.BALANCING) {
                drawLine(Color.White.copy(alpha = 0.5f), headTop, Offset(headTop.x, floorY), 4f)
            }

            val fellAt = s.fellAtMillis
            if (s.phase == BalancePhase.FELL && fellAt != null) {
                drawFallingBooks(headTop, bookW, bookH, s.tiltDegrees, ((now - fellAt).coerceAtLeast(0L)) / 1000f, floorY)
            } else {
                drawBookStack(headTop, bookW, bookH, s.tiltDegrees)
            }
        }
    }
}

/** The stack leans around the top of the head; each higher book slides a bit further. */
private fun DrawScope.drawBookStack(base: Offset, w: Float, h: Float, tilt: Float) {
    rotate(tilt, pivot = base) {
        BookColors.forEachIndexed { i, color ->
            val slide = tilt / 60f * i * w * 0.08f
            val top = base.y - (i + 1) * h
            val left = base.x - w / 2f + slide + (if (i % 2 == 0) -w * 0.03f else w * 0.03f)
            drawBook(Offset(left, top), Size(w, h), color, 0f)
        }
    }
}

/** Books drop with gravity, spin, and scatter sideways in the direction of the lean. */
private fun DrawScope.drawFallingBooks(base: Offset, w: Float, h: Float, tilt: Float, t: Float, floorY: Float) {
    val dir = if (tilt >= 0f) 1f else -1f
    val g = size.height * 2.2f   // pixels per second squared
    BookColors.forEachIndexed { i, color ->
        val startY = base.y - (i + 1) * h
        val vx = dir * w * (0.6f + 0.35f * i)
        val x = base.x - w / 2f + vx * t
        val y = (startY + 0.5f * g * t * t - h * 2f * t).coerceAtMost(floorY - h)
        val spin = dir * (tilt + 220f * t * (1f + 0.3f * i))
        drawBook(Offset(x, y), Size(w, h), color, spin)
    }
}

private fun DrawScope.drawBook(topLeft: Offset, sz: Size, color: Color, degrees: Float) {
    val c = Offset(topLeft.x + sz.width / 2f, topLeft.y + sz.height / 2f)
    rotate(degrees, pivot = c) {
        drawRect(color, topLeft, sz)
        // pages along the right edge
        val pageW = sz.width * 0.08f
        drawRect(Color(0xFFF6F2EA), Offset(topLeft.x + sz.width - pageW, topLeft.y + sz.height * 0.15f), Size(pageW, sz.height * 0.7f))
        // spine line
        drawLine(Color.Black.copy(alpha = 0.25f), Offset(topLeft.x + sz.width * 0.1f, topLeft.y), Offset(topLeft.x + sz.width * 0.1f, topLeft.y + sz.height), 3f)
        drawRect(Color.Black.copy(alpha = 0.35f), topLeft, sz, style = Stroke(3f))
    }
}
