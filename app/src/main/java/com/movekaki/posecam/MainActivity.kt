package com.movekaki.posecam

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

enum class Exercise(val label: String) {
    KNEE_ANGLES("Knee extension"), SHOULDER_RAISE("Shoulder raise"), BALANCE("Balance game")
}

/** What the analyzer produces for each frame. Width/height are of the upright frame. */
data class FrameResult(
    val person: Person?,
    val frameWidth: Int,
    val frameHeight: Int,
    val inferenceMs: Long,
    /** Rep counter output for the selected exercise (null for the balance game). */
    val rehab: RehabState? = null,
    /** Balance game output, only when the balance game is selected. */
    val balance: BalanceState? = null,
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                val context = LocalContext.current
                var granted by remember {
                    mutableStateOf(
                        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                                PackageManager.PERMISSION_GRANTED
                    )
                }
                val launcher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { granted = it }
                LaunchedEffect(Unit) { if (!granted) launcher.launch(Manifest.permission.CAMERA) }

                if (granted) PoseCameraScreen()
                else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }) {
                        Text("Allow camera")
                    }
                }
            }
        }
    }
}

@Composable
fun PoseCameraScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var useFrontCamera by remember { mutableStateOf(true) }
    var exercise by remember { mutableStateOf(Exercise.SHOULDER_RAISE) }
    var showSkeleton by remember { mutableStateOf(true) }
    // Shared with the camera thread.
    val exerciseRef = remember { AtomicReference(Exercise.SHOULDER_RAISE) }
    val resetRequested = remember { AtomicBoolean(false) }
    val shoulderCounter = remember { ShoulderRaiseCounter() }
    val kneeCounter = remember { KneeExtensionCounter() }
    val balanceGame = remember { BalanceGame() }
    var targetReps by remember { mutableStateOf(10) }
    val results = remember { MutableStateFlow<FrameResult?>(null) }
    val result by results.collectAsState()

    // Database saving: one save per set. Reset clears these.
    var savedThisSet by remember { mutableStateOf(false) }
    // Sets the target reps on both counters.
    fun applyTargetReps(reps: Int) {
        targetReps = reps
        shoulderCounter.targetReps = reps
        kneeCounter.targetReps = reps
    }
    // The physio's assignments from the database set the target reps for each exercise.
    val assignmentIds = remember { mutableStateMapOf<Exercise, String?>() }
    val assignedReps = remember { mutableStateMapOf<Exercise, Int>() }
    LaunchedEffect(Unit) {
        Exercise.entries.forEach { e ->
            SessionRepository.loadAssignment(e) { id, reps ->
                assignmentIds[e] = id
                if (reps != null) {
                    assignedReps[e] = reps
                    if (exerciseRef.get() == e) applyTargetReps(reps)
                }
            }
        }
    }
    fun targetAngleOf(e: Exercise) =
        if (e == Exercise.SHOULDER_RAISE) shoulderCounter.targetAngle else kneeCounter.targetAngle
    var saveStatus by remember { mutableStateOf<String?>(null) }
    fun saveSet(state: RehabState) {
        if (savedThisSet || state.reps == 0) return
        savedThisSet = true
        val ex = exercise
        val score = sessionScore(state, targetAngleOf(ex)).total
        saveStatus = "Saving..."
        SessionRepository.save(ex, assignmentIds[ex], state, targetAngleOf(ex)) { error, todayAverage ->
            saveStatus = when {
                error != null -> "Save failed: $error"
                todayAverage != null -> "Saved · session score $score / 100\nToday's average: $todayAverage / 100"
                else -> "Saved · score $score / 100"
            }
            if (error != null) savedThisSet = false // allow trying again
        }
    }
    fun resetSet() {
        resetRequested.set(true)
        savedThisSet = false
        saveStatus = null
    }
    // Save automatically as soon as the set is complete.
    val setComplete = result?.rehab?.setComplete == true
    LaunchedEffect(setComplete) {
        val st = result?.rehab
        if (setComplete && st != null) saveSet(st)
    }

    // Load the model once. If pose.tflite is missing, show the error instead of crashing.
    val detectorOrError = remember {
        runCatching { YoloPoseDetector(context) }
    }
    val detector = detectorOrError.getOrNull()
    val analysisExecutor: ExecutorService = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(Unit) {
        onDispose {
            // Close the model on the analysis thread, after any frame still running.
            analysisExecutor.execute { detector?.close() }
            analysisExecutor.shutdown()
        }
    }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    // (Re)bind the camera whenever the front/back choice changes.
    LaunchedEffect(useFrontCamera, detector) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            val provider = providerFuture.get()
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .build()
            if (detector != null) {
                analysis.setAnalyzer(analysisExecutor) { image ->
                    analyzeFrame(image, detector, results, exerciseRef.get(), shoulderCounter, kneeCounter, balanceGame, resetRequested)
                }
            }
            val selector = if (useFrontCamera) CameraSelector.DEFAULT_FRONT_CAMERA
            else CameraSelector.DEFAULT_BACK_CAMERA
            try {
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
            } catch (e: Exception) {
                Log.e("PoseCam", "Camera bind failed", e)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        if (showSkeleton) PoseOverlay(result, mirror = useFrontCamera, modifier = Modifier.fillMaxSize())
        if (exercise == Exercise.BALANCE) BookStackOverlay(result, mirror = useFrontCamera, modifier = Modifier.fillMaxSize())

        // Info panel
        Column(
            Modifier
                .safeDrawingPadding()
                .padding(12.dp)
                .background(Color(0x99000000))
                .padding(10.dp)
        ) {
            if (detector == null) {
                Text(
                    "Model not loaded: ${detectorOrError.exceptionOrNull()?.message}\n" +
                            "Put your model at app/src/main/assets/${YoloPoseDetector.MODEL_FILE}",
                    color = Color.Red
                )
            } else {
                val r = result
                val p = r?.person
                if (exercise == Exercise.BALANCE) {
                    BalancePanel(r?.balance ?: BalanceState())
                } else run {
                    val st = r?.rehab ?: RehabState(targetReps = targetReps)
                    Text("Reps: ${st.reps} / $targetReps", color = Color.White, fontSize = 30.sp)
                    Text("Live accuracy: ${st.liveAccuracy}%", color = accuracyColor(st.liveAccuracy), fontSize = 26.sp)
                    LinearProgressIndicator(
                        progress = { st.liveAccuracy / 100f },
                        color = accuracyColor(st.liveAccuracy),
                        modifier = Modifier.width(240.dp).height(12.dp),
                    )
                    if (st.setComplete) {
                        Text("Set complete!", color = Color(0xFF00E676), fontSize = 24.sp)
                    }
                    saveStatus?.let { Text(it, color = Color(0xFF80D8FF), fontSize = 20.sp) }
                    Text(
                        "Rep accuracy: last ${st.lastRepAccuracy?.let { "$it%" } ?: "--"}" +
                                "  ·  average ${st.averageAccuracy?.let { "$it%" } ?: "--"}",
                        color = accuracyColor(st.averageAccuracy), fontSize = 20.sp
                    )
                    val angleLabel = if (exercise == Exercise.SHOULDER_RAISE) "Arm angle" else "Knee angle"
                    Text("$angleLabel: ${st.angle}°  (${st.stage})", color = Color.White, fontSize = 20.sp)
                    Text(st.formMessage, color = Color(0xFFFFD600), fontSize = 20.sp)
                }
                Text(
                    if (p == null) "No person" else "Person %.2f".format(p.score),
                    color = Color.LightGray, fontSize = 13.sp
                )
                Text("${r?.inferenceMs ?: "-"} ms · ${detector.modelInfo}", color = Color.LightGray, fontSize = 13.sp)
            }
        }

        Column(
            Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                Exercise.entries.forEach { e ->
                    FilterChip(
                        selected = exercise == e,
                        onClick = {
                            if (exercise != e) {
                                exercise = e; exerciseRef.set(e)
                                resetSet()
                                assignedReps[e]?.let { applyTargetReps(it) }
                            }
                        },
                        label = { Text(e.label, color = Color.White) },
                    )
                }
            }
            if (exercise != Exercise.BALANCE) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.background(Color(0x99000000)).padding(horizontal = 8.dp),
                ) {
                    Text("Target reps", color = Color.White, fontSize = 18.sp)
                    Button(onClick = {
                        applyTargetReps((targetReps - 1).coerceAtLeast(1))
                    }) { Text("−", fontSize = 20.sp) }
                    Text("$targetReps", color = Color.White, fontSize = 24.sp)
                    Button(onClick = {
                        applyTargetReps((targetReps + 1).coerceAtMost(50))
                    }) { Text("+", fontSize = 20.sp) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { useFrontCamera = !useFrontCamera }) {
                    Text(if (useFrontCamera) "Back cam" else "Front cam")
                }
                Button(onClick = { showSkeleton = !showSkeleton }) {
                    Text(if (showSkeleton) "Hide skeleton" else "Show skeleton")
                }
                run {
                    val st = result?.rehab
                    // Finish early: saves the reps done so far, then starts a new set.
                    if (st != null && st.reps > 0 && !st.setComplete && !savedThisSet) {
                        Button(onClick = {
                            saveSet(st) // keeps the "Saved" message on screen
                            resetRequested.set(true)
                            savedThisSet = false // so the next set can be saved too
                        }) { Text("Finish set") }
                    }
                    Button(onClick = { resetSet() }) { Text("Reset") }
                }
            }
        }
    }
}

/** Timer, status and stability for the balance game. */
@Composable
fun BalancePanel(b: BalanceState) {
    val timerColor = when (b.phase) {
        BalancePhase.WON -> Color(0xFF00E676)
        BalancePhase.FELL -> Color(0xFFFF5252)
        else -> Color.White
    }
    Text("Time left: %.1f s".format(b.secondsLeft), color = timerColor, fontSize = 30.sp)
    LinearProgressIndicator(
        progress = { b.secondsLeft / BalanceGame.GAME_SECONDS },
        color = timerColor,
        modifier = Modifier.width(240.dp).height(12.dp),
    )
    when (b.phase) {
        BalancePhase.WON -> Text("You win!", color = Color(0xFF00E676), fontSize = 24.sp)
        BalancePhase.FELL -> Text("The books fell!", color = Color(0xFFFF5252), fontSize = 24.sp)
        else -> {}
    }
    if (b.phase == BalancePhase.BALANCING) {
        // Lean meter: 0% = perfectly centred over the standing foot.
        val leanPct = (kotlin.math.abs(b.lean) / BalanceGame.FALL_LEAN * 100).toInt().coerceAtMost(100)
        val leanColor = when {
            kotlin.math.abs(b.lean) < BalanceGame.STEADY_LEAN -> Color(0xFF00E676)
            kotlin.math.abs(b.lean) < BalanceGame.FALL_LEAN -> Color(0xFFFFD600)
            else -> Color(0xFFFF5252)
        }
        Text("Lean: $leanPct%", color = leanColor, fontSize = 20.sp)
    }
    Text("Stability: ${b.stability}%  ·  best ${"%.1f".format(b.bestSeconds)} s", color = accuracyColor(b.stability), fontSize = 20.sp)
    Text(b.message, color = Color(0xFFFFD600), fontSize = 20.sp)
}

/** Green for good accuracy, amber for OK, red for poor. White before the first rep. */
fun accuracyColor(accuracy: Int?): Color = when {
    accuracy == null -> Color.White
    accuracy >= 80 -> Color(0xFF00E676)
    accuracy >= 50 -> Color(0xFFFFD600)
    else -> Color(0xFFFF5252)
}

/** Converts the camera frame to an upright Bitmap, runs the model, publishes the result. */
private fun analyzeFrame(
    image: ImageProxy,
    detector: YoloPoseDetector,
    results: MutableStateFlow<FrameResult?>,
    exercise: Exercise,
    shoulderCounter: ShoulderRaiseCounter,
    kneeCounter: KneeExtensionCounter,
    balanceGame: BalanceGame,
    resetRequested: AtomicBoolean,
) {
    image.use {
        val raw = it.toBitmap()
        val rotation = it.imageInfo.rotationDegrees
        val upright = if (rotation == 0) raw else Bitmap.createBitmap(
            raw, 0, 0, raw.width, raw.height,
            Matrix().apply { postRotate(rotation.toFloat()) }, true
        )
        val t0 = SystemClock.uptimeMillis()
        val person = try {
            detector.detect(upright)
        } catch (e: Exception) {
            Log.e("PoseCam", "Inference failed", e)
            null
        }
        val ms = SystemClock.uptimeMillis() - t0
        if (resetRequested.getAndSet(false)) { shoulderCounter.reset(); kneeCounter.reset(); balanceGame.reset() }
        val aspect = upright.width.toFloat() / upright.height
        val now = SystemClock.uptimeMillis()
        val rehab = when (exercise) {
            Exercise.SHOULDER_RAISE -> shoulderCounter.update(person, aspect, now)
            Exercise.KNEE_ANGLES -> kneeCounter.update(person, aspect, now)
            Exercise.BALANCE -> null
        }
        val balance = if (exercise == Exercise.BALANCE) balanceGame.update(person, aspect, now) else null
        results.value = FrameResult(person, upright.width, upright.height, ms, rehab, balance)
    }
}

/**
 * Draws the skeleton. Maps frame coordinates (0..1) to screen coordinates using the same
 * center-crop that PreviewView's FILL_CENTER uses. Front camera preview is mirrored, so mirror x.
 */
@Composable
fun PoseOverlay(result: FrameResult?, mirror: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val r = result ?: return@Canvas
        val p = r.person ?: return@Canvas
        val scale = maxOf(size.width / r.frameWidth, size.height / r.frameHeight)
        val offX = (size.width - r.frameWidth * scale) / 2f
        val offY = (size.height - r.frameHeight * scale) / 2f
        fun toScreen(k: Keypoint): Offset {
            val nx = if (mirror) 1f - k.x else k.x
            return Offset(offX + nx * r.frameWidth * scale, offY + k.y * r.frameHeight * scale)
        }

        for ((a, b) in Coco.SKELETON) {
            val ka = p.keypoints[a]; val kb = p.keypoints[b]
            if (ka.score >= KEYPOINT_MIN_SCORE && kb.score >= KEYPOINT_MIN_SCORE) {
                drawLine(Color(0xFF00E676), toScreen(ka), toScreen(kb), strokeWidth = 8f)
            }
        }
        p.keypoints.forEachIndexed { i, k ->
            if (k.score >= KEYPOINT_MIN_SCORE) {
                val isKnee = i == Coco.LEFT_KNEE || i == Coco.RIGHT_KNEE
                drawCircle(
                    if (isKnee) Color(0xFFFFD600) else Color.White,
                    radius = if (isKnee) 16f else 10f,
                    center = toScreen(k)
                )
            }
        }
    }
}