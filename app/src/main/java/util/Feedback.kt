package com.movekaki.posecam.util

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.util.Log
import java.util.Locale

/** Voice guidance using Android Text-to-Speech. Slightly slower speed for elderly users. */
class Speaker(context: Context) {
    private var ready = false
    private var lastText = ""
    private var lastTime = 0L
    var enabled = true

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        if (status == TextToSpeech.SUCCESS) {
            ready = true
            setupVoice()
        }
    }

    private fun setupVoice() {
        val sg = Locale("en", "SG")
        val result = tts.setLanguage(sg)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts.setLanguage(Locale.UK)
        }
        tts.setSpeechRate(0.9f)
    }

    /**
     * interrupt = true: cut off whatever is being said (instructions, countdown, corrections).
     * interrupt = false: skip if already talking (praise, so it doesn't pile up).
     * The same sentence is not repeated within 5 s unless allowRepeat = true.
     */
    fun say(text: String, interrupt: Boolean = false, allowRepeat: Boolean = false) {
        if (!enabled || !ready || text.isBlank()) return
        val now = SystemClock.elapsedRealtime()
        if (!interrupt && tts.isSpeaking) return
        if (!allowRepeat && text == lastText && now - lastTime < 5000) return
        lastText = text
        lastTime = now
        val clean = text.replace(Regex("[^\\p{L}\\p{N}\\p{P}\\s]"), "") // drop emojis
        tts.speak(clean, if (interrupt) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "mk$now")
    }

    fun stop() { if (ready) tts.stop() }
    fun shutdown() = tts.shutdown()
}

/** Short beeps for good / bad reps. Uses ToneGenerator so we don't need sound files. */
class Sounds {
    private val tone: ToneGenerator? = try {
        ToneGenerator(AudioManager.STREAM_MUSIC, 60)
    } catch (e: RuntimeException) {
        Log.w("Sounds", "no tone generator", e)
        null
    }

    fun good() { tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 120) }
    fun bad() { tone?.startTone(ToneGenerator.TONE_PROP_NACK, 200) }
    fun pickup() { tone?.startTone(ToneGenerator.TONE_PROP_ACK, 200) }
    fun finish() { tone?.startTone(ToneGenerator.TONE_CDMA_CONFIRM, 600) }
    fun release() { tone?.release() }
}