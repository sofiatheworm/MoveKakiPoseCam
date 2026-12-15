package com.movekaki.posecam

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.util.Log
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

/**
 * Runs a YOLO11-Pose .tflite model on a Bitmap and returns one Person (the most confident).
 * Named YoloPoseDetector so it doesn't clash with pose.PoseDetector elsewhere in the project.
 * Reads input size/layout and output layout from the model file, so a retrained
 * 1-class, 17-keypoint model can be swapped in by replacing assets/pose.tflite.
 */
class YoloPoseDetector(context: Context, modelAsset: String = MODEL_FILE) : AutoCloseable {

    companion object {
        const val MODEL_FILE = "pose.tflite"
        const val NUM_KEYPOINTS = 17
        private const val TAG = "YoloPoseDetector"
        private const val CONF_THRESHOLD = 0.35f
    }

    private val interpreter: Interpreter
    val inputWidth: Int
    val inputHeight: Int
    private val inputType: DataType
    private val channelsFirstInput: Boolean
    private val inputScale: Float
    private val inputZeroPoint: Int
    private val outputShape: IntArray
    private val outputType: DataType
    private val outputScale: Float
    private val outputZeroPoint: Int

    private val inputBuffer: ByteBuffer
    private val outputBuffer: ByteBuffer
    private val letterboxBitmap: Bitmap
    private val letterboxCanvas: Canvas
    private val pixels: IntArray
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    /** Short human-readable description of what was loaded, shown on screen. */
    val modelInfo: String

    init {
        val options = Interpreter.Options().apply { numThreads = 4 }
        interpreter = Interpreter(loadModel(context, modelAsset), options)

        val inT = interpreter.getInputTensor(0)
        val inShape = inT.shape()
        channelsFirstInput = inShape[1] == 3
        if (channelsFirstInput) { inputHeight = inShape[2]; inputWidth = inShape[3] }  // [1, 3, H, W]
        else { inputHeight = inShape[1]; inputWidth = inShape[2] }                    // [1, H, W, 3]
        inputType = inT.dataType()
        inputScale = inT.quantizationParams().scale
        inputZeroPoint = inT.quantizationParams().zeroPoint

        val outT = interpreter.getOutputTensor(0)
        outputShape = outT.shape()
        outputType = outT.dataType()
        outputScale = outT.quantizationParams().scale
        outputZeroPoint = outT.quantizationParams().zeroPoint

        inputBuffer = ByteBuffer.allocateDirect(inT.numBytes()).order(ByteOrder.nativeOrder())
        outputBuffer = ByteBuffer.allocateDirect(outT.numBytes()).order(ByteOrder.nativeOrder())
        letterboxBitmap = Bitmap.createBitmap(inputWidth, inputHeight, Bitmap.Config.ARGB_8888)
        letterboxCanvas = Canvas(letterboxBitmap)
        pixels = IntArray(inputWidth * inputHeight)

        modelInfo = "in ${inputWidth}x$inputHeight ${if (channelsFirstInput) "nchw" else "nhwc"} " +
                "${inputType.name.lowercase()} " +
                "out ${outputShape.joinToString("x")}"
        Log.i(TAG, "Loaded $modelAsset: $modelInfo")
    }

    private fun loadModel(context: Context, asset: String): MappedByteBuffer {
        context.assets.openFd(asset).use { fd ->
            FileInputStream(fd.fileDescriptor).use { stream ->
                return stream.channel.map(
                    FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength
                )
            }
        }
    }

    /** Detects the most confident person in [bitmap] (already rotated upright), or null. */
    fun detect(bitmap: Bitmap): Person? {
        // 1. Letterbox: scale to fit the model input, keep aspect ratio, pad with gray (114).
        val scale = minOf(inputWidth.toFloat() / bitmap.width, inputHeight.toFloat() / bitmap.height)
        val newW = (bitmap.width * scale).toInt()
        val newH = (bitmap.height * scale).toInt()
        val padX = (inputWidth - newW) / 2
        val padY = (inputHeight - newH) / 2
        letterboxCanvas.drawColor(Color.rgb(114, 114, 114))
        letterboxCanvas.drawBitmap(bitmap, null, Rect(padX, padY, padX + newW, padY + newH), paint)

        // 2. Fill the input tensor: RGB, float 0..1 (or quantized equivalent).
        letterboxBitmap.getPixels(pixels, 0, inputWidth, 0, 0, inputWidth, inputHeight)
        inputBuffer.rewind()
        if (channelsFirstInput) {
            for (shift in intArrayOf(16, 8, 0)) for (p in pixels) putChannel((p shr shift) and 0xFF)
        } else {
            for (p in pixels) {
                putChannel((p shr 16) and 0xFF)
                putChannel((p shr 8) and 0xFF)
                putChannel(p and 0xFF)
            }
        }
        inputBuffer.rewind()

        // 3. Run.
        outputBuffer.rewind()
        interpreter.run(inputBuffer, outputBuffer)
        outputBuffer.rewind()
        val out = readOutput()

        // 4. Best candidate: (box confidence, 51 keypoint values).
        val best = parseBest(out) ?: return null
        val (score, kpts) = best

        // 5. Undo letterbox -> coordinates relative to the original bitmap, 0..1.
        val normalized = (0 until NUM_KEYPOINTS).all { kpts[it * 3] <= 1.5f && kpts[it * 3 + 1] <= 1.5f }
        val sx = if (normalized) inputWidth.toFloat() else 1f
        val sy = if (normalized) inputHeight.toFloat() else 1f
        val keypoints = List(NUM_KEYPOINTS) { i ->
            val px = kpts[i * 3] * sx
            val py = kpts[i * 3 + 1] * sy
            Keypoint(
                x = ((px - padX) / scale) / bitmap.width,
                y = ((py - padY) / scale) / bitmap.height,
                score = kpts[i * 3 + 2],
            )
        }
        return Person(score, keypoints)
    }

    private fun putChannel(v: Int) {
        when (inputType) {
            DataType.FLOAT32 -> inputBuffer.putFloat(v / 255f)
            DataType.UINT8 -> inputBuffer.put(quantize(v / 255f, 0, 255).toByte())
            DataType.INT8 -> inputBuffer.put(quantize(v / 255f, -128, 127).toByte())
            else -> error("Unsupported input type $inputType")
        }
    }

    private fun quantize(x: Float, lo: Int, hi: Int): Int {
        if (inputScale == 0f) return (x * 255).toInt().coerceIn(lo, hi)
        return (x / inputScale + inputZeroPoint).toInt().coerceIn(lo, hi)
    }

    private fun readOutput(): FloatArray {
        val n = outputShape.fold(1) { a, b -> a * b }
        val arr = FloatArray(n)
        when (outputType) {
            DataType.FLOAT32 -> outputBuffer.asFloatBuffer().get(arr)
            DataType.INT8 -> for (i in 0 until n) arr[i] = (outputBuffer.get().toInt() - outputZeroPoint) * outputScale
            DataType.UINT8 -> for (i in 0 until n) arr[i] = ((outputBuffer.get().toInt() and 0xFF) - outputZeroPoint) * outputScale
            else -> error("Unsupported output type $outputType")
        }
        return arr
    }

    /** (confidence, 51 keypoint values x,y,v,...) of the best detection, or null. */
    private fun parseBest(out: FloatArray): Pair<Float, FloatArray>? {
        val d1 = outputShape[1]
        val d2 = outputShape[2]
        val kptValues = NUM_KEYPOINTS * 3

        val channels: Int
        val count: Int
        val channelsFirst: Boolean
        when {
            d1 == 56 || d1 == 57 -> { channels = d1; count = d2; channelsFirst = true }
            d2 == 56 || d2 == 57 -> { channels = d2; count = d1; channelsFirst = false }
            else -> error("Unexpected output shape ${outputShape.joinToString("x")}. " +
                    "Expected a 1-class, 17-keypoint pose model (56 or 57 values per detection).")
        }
        val kptOffset = if (channels == 57) 6 else 5  // skip class id in NMS format
        val confIdx = 4

        fun value(det: Int, ch: Int): Float =
            if (channelsFirst) out[ch * count + det] else out[det * channels + ch]

        var bestIdx = -1
        var bestConf = CONF_THRESHOLD
        for (i in 0 until count) {
            val c = value(i, confIdx)
            if (c > bestConf) { bestConf = c; bestIdx = i }
        }
        if (bestIdx < 0) return null
        val kpts = FloatArray(kptValues) { value(bestIdx, kptOffset + it) }
        return bestConf to kpts
    }

    override fun close() = interpreter.close()
}