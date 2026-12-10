package com.movekaki.posecam.pose

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.Log
import org.tensorflow.lite.Interpreter
import java.io.Closeable
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import kotlin.math.max
import kotlin.math.min

/**
 * Runs Ultralytics YOLO11-Pose (exported to TFLite / LiteRT) on the phone.
 *
 * Model file: app/src/main/assets/pose.tflite (yolo11n-pose, exported with imgsz=320).
 * Works with both input layouts:
 *   [1, 3, S, S] (channels first, what the new Ultralytics LiteRT export gives) or
 *   [1, S, S, 3] (channels last, older TF exports).
 * Output is [1, 56, N]: 4 box values, 1 person score, then 17 joints x (x, y, visibility).
 */
class PoseDetector private constructor(private val interpreter: Interpreter) : Closeable {

    private val inShape = interpreter.getInputTensor(0).shape()
    private val channelsFirstIn = inShape[1] == 3
    val inputSize = if (channelsFirstIn) inShape[2] else inShape[1]

    private val outShape = interpreter.getOutputTensor(0).shape()
    private val channelsFirstOut = outShape[1] == 56
    private val numAnchors = if (channelsFirstOut) outShape[2] else outShape[1]
    private val output = Array(1) { Array(outShape[1]) { FloatArray(outShape[2]) } }

    private val inputBuffer: ByteBuffer =
        ByteBuffer.allocateDirect(4 * 3 * inputSize * inputSize).order(ByteOrder.nativeOrder())
    private val pixels = IntArray(inputSize * inputSize)
    private val letterbox = Bitmap.createBitmap(inputSize, inputSize, Bitmap.Config.ARGB_8888)
    private val letterboxCanvas = Canvas(letterbox)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    var lastInferenceMs = 0L
        private set

    companion object {
        const val MODEL_FILE = "pose.tflite"
        private const val SCORE_THRESHOLD = 0.4f
        private const val IOU_THRESHOLD = 0.5f
        private const val MAX_PEOPLE = 4

        /** Returns null if the model file is missing (app then offers Demo mode). */
        fun create(context: Context): PoseDetector? = try {
            val options = Interpreter.Options().apply { setNumThreads(4) }
            PoseDetector(Interpreter(loadModel(context, MODEL_FILE), options))
        } catch (e: Exception) {
            Log.e("PoseDetector", "Could not load model", e)
            null
        }

        private fun loadModel(context: Context, name: String): MappedByteBuffer {
            context.assets.openFd(name).use { fd ->
                FileInputStream(fd.fileDescriptor).use { input ->
                    return input.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
                }
            }
        }
    }

    private fun out(ch: Int, i: Int): Float =
        if (channelsFirstOut) output[0][ch][i] else output[0][i][ch]

    /** Finds people in an upright camera frame. Coordinates come back in that frame's pixels. */
    fun detect(frame: Bitmap): List<Person> {
        val start = System.currentTimeMillis()
        val s = inputSize

        // 1. letterbox: fit the frame inside a square, fill the rest with grey (same as Ultralytics)
        val scale = s / max(frame.width, frame.height).toFloat()
        val newW = frame.width * scale
        val newH = frame.height * scale
        val padX = (s - newW) / 2f
        val padY = (s - newH) / 2f
        letterboxCanvas.drawColor(Color.rgb(114, 114, 114))
        letterboxCanvas.drawBitmap(frame, null, RectF(padX, padY, padX + newW, padY + newH), paint)
        letterbox.getPixels(pixels, 0, s, 0, 0, s, s)

        // 2. pixels -> floats 0..1
        inputBuffer.rewind()
        val fb = inputBuffer.asFloatBuffer()
        if (channelsFirstIn) {
            for (p in pixels) fb.put(((p shr 16) and 0xFF) / 255f)
            for (p in pixels) fb.put(((p shr 8) and 0xFF) / 255f)
            for (p in pixels) fb.put((p and 0xFF) / 255f)
        } else {
            for (p in pixels) {
                fb.put(((p shr 16) and 0xFF) / 255f)
                fb.put(((p shr 8) and 0xFF) / 255f)
                fb.put((p and 0xFF) / 255f)
            }
        }
        inputBuffer.rewind()

        // 3. run the model
        interpreter.run(inputBuffer, output)

        // 4. read candidates above threshold
        val candidates = ArrayList<Int>()
        var maxCoord = 0f
        for (i in 0 until numAnchors) {
            if (out(4, i) >= SCORE_THRESHOLD) {
                candidates += i
                maxCoord = max(maxCoord, out(0, i))
            }
        }
        // new exports give 0..1 coordinates, older ones give pixels of the input square
        val coordScale = if (maxCoord <= 2f) s.toFloat() else 1f

        fun toFrameX(v: Float) = (v * coordScale - padX) / scale
        fun toFrameY(v: Float) = (v * coordScale - padY) / scale

        val people = candidates.map { i ->
            val cx = out(0, i); val cy = out(1, i); val w = out(2, i); val h = out(3, i)
            val kps = List(17) { k ->
                Keypoint(
                    x = toFrameX(out(5 + k * 3, i)),
                    y = toFrameY(out(6 + k * 3, i)),
                    score = out(7 + k * 3, i),
                )
            }
            Person(
                score = out(4, i),
                left = toFrameX(cx - w / 2), top = toFrameY(cy - h / 2),
                right = toFrameX(cx + w / 2), bottom = toFrameY(cy + h / 2),
                keypoints = kps,
            )
        }

        lastInferenceMs = System.currentTimeMillis() - start
        return nms(people)
    }

    /** Non-max suppression: the model gives many boxes for the same person, keep the best one. */
    private fun nms(people: List<Person>): List<Person> {
        val sorted = people.sortedByDescending { it.score }
        val kept = ArrayList<Person>()
        for (p in sorted) {
            if (kept.none { iou(it, p) > IOU_THRESHOLD }) kept += p
            if (kept.size >= MAX_PEOPLE) break
        }
        return kept
    }

    private fun iou(a: Person, b: Person): Float {
        val ix = max(0f, min(a.right, b.right) - max(a.left, b.left))
        val iy = max(0f, min(a.bottom, b.bottom) - max(a.top, b.top))
        val inter = ix * iy
        val union = (a.right - a.left) * (a.bottom - a.top) + (b.right - b.left) * (b.bottom - b.top) - inter
        return if (union <= 0f) 0f else inter / union
    }

    override fun close() = interpreter.close()
}