package com.movekaki.posecam.util

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.movekaki.posecam.i18n.Lang
import java.util.Locale

/**
 * Voice guidance using Android Text-to-Speech. Slightly slower speed for elderly users.
 * Speaks in the language picked in Settings (see setLanguage).
 */
class Speaker(context: Context) {
    private var ready = false
    private var lang = Lang.EN

    /** True if the phone has no voice for the chosen language. Settings shows a tip then. */
    var voiceMissing by mutableStateOf(false)
        private set
    private var lastText = ""
    private var lastTime = 0L
    var enabled = true

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        if (status == TextToSpeech.SUCCESS) {
            ready = true
            setupVoice()
        }
    }

    /** Call when the patient picks a language. */
    fun setLanguage(l: Lang) {
        lang = l
        if (ready) setupVoice()
    }

    private fun setupVoice() {
        // try the main voice first, then other voices for the same language
        val tries = when (lang) {
            Lang.EN -> listOf(Locale("en", "SG"), Locale.UK, Locale.US)
            Lang.MS -> listOf(Locale("ms", "MY"), Locale("ms", "SG"), Locale("ms"))
            Lang.ZH -> listOf(Locale.SIMPLIFIED_CHINESE, Locale("zh", "SG"), Locale.CHINESE)
            Lang.TA -> listOf(Locale("ta", "IN"), Locale("ta", "SG"), Locale("ta"))
        }
        val found = tries.firstOrNull { loc ->
            val r = tts.setLanguage(loc)
            r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
        }
        voiceMissing = found == null
        tts.setSpeechRate(0.9f)
    }

    /**
     * interrupt = true: cut off whatever is being said (instructions, countdown, corrections).
     * interrupt = false: skip if already talking (praise, so it doesn't pile up).
     * The same sentence is not repeated within 5 s unless allowRepeat = true.
     */
    fun say(text: String, interrupt: Boolean = false, allowRepeat: Boolean = false) {
        // no voice for this language: stay quiet rather than read it with the wrong voice
        if (!enabled || !ready || voiceMissing || text.isBlank()) return
        val now = SystemClock.elapsedRealtime()
        if (!interrupt && tts.isSpeaking) return
        if (!allowRepeat && text == lastText && now - lastTime < 5000) return
        lastText = text
        lastTime = now
        // drop emojis (\p{M} keeps the vowel signs that Tamil needs)
        val clean = text.replace(Regex("[^\\p{L}\\p{M}\\p{N}\\p{P}\\s]"), "")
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