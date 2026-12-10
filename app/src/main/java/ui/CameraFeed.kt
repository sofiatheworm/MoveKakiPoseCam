package com.movekaki.posecam.ui

import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Log
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.movekaki.posecam.pose.Person
import com.movekaki.posecam.pose.PoseDetector
import java.util.concurrent.Executors

/**
 * Opens the camera with CameraX and runs YOLO11-Pose on every frame (on a background thread).
 * Doesn't draw anything itself: it hands each upright frame + the people found to onFrame.
 * Front camera frames are mirrored so the patient sees themselves like a mirror.
 * When the phone is turned (upright or sideways), the frames are turned to match.
 */
@Composable
fun CameraBinder(
    useFront: Boolean,
    onModelLoaded: (Boolean) -> Unit,
    onFrame: (frame: Bitmap, people: List<Person>) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnFrame by rememberUpdatedState(onFrame)
    val latestOnModel by rememberUpdatedState(onModelLoaded)

    // which way up the screen is now; changes when the phone is turned
    val orientation = LocalConfiguration.current.orientation
    val rotation = remember(orientation) { ContextCompat.getDisplayOrDefault(context).rotation }
    val analysisNow = remember { arrayOfNulls<ImageAnalysis>(1) }
    // tell the camera, so the frames we get stay upright (no restart needed)
    SideEffect { analysisNow[0]?.targetRotation = rotation }

    DisposableEffect(useFront, lifecycleOwner) {
        val worker = Executors.newSingleThreadExecutor()
        val main = ContextCompat.getMainExecutor(context)
        var detector: PoseDetector? = null
        var provider: ProcessCameraProvider? = null

        // load the AI model on the worker thread (takes a moment)
        worker.execute {
            detector = PoseDetector.create(context)
            val ok = detector != null
            main.execute { latestOnModel(ok) }
        }

        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                    ).build()
            )
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .setTargetRotation(rotation)
            .build()
        analysisNow[0] = analysis

        analysis.setAnalyzer(worker) { image ->
            try {
                val raw = image.toBitmap()
                val matrix = Matrix().apply {
                    postRotate(image.imageInfo.rotationDegrees.toFloat())
                    if (useFront) postScale(-1f, 1f)
                }
                val upright = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
                val people = detector?.detect(upright) ?: emptyList()
                main.execute { latestOnFrame(upright, people) }
            } catch (e: Exception) {
                Log.e("CameraBinder", "frame failed", e)
            } finally {
                image.close()
            }
        }

        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val p = future.get()
                provider = p
                val selector = if (useFront) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                p.unbindAll()
                p.bindToLifecycle(lifecycleOwner, selector, analysis)
            } catch (e: Exception) {
                Log.e("CameraBinder", "camera bind failed", e)
            }
        }, main)

        onDispose {
            analysisNow[0] = null
            provider?.unbindAll()
            analysis.clearAnalyzer()
            // close the model on the worker thread AFTER any frame still being processed
            worker.execute { detector?.close() }
            worker.shutdown()
        }
    }
}