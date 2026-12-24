package com.movekaki.posecam.util

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Music and sound effects for the balance game.
 *
 * All sounds are made in code (no sound files to add), like Sounds in Feedback.kt:
 *  - music: a calm looping tune (soft bells + bass), quiet so the voice can still be heard
 *  - booksFall(): a whoosh, then the books thudding on the floor one after another
 *  - win(): a short happy jingle
 *
 * Make it once per screen, call release() when the screen closes.
 * Building the sounds takes a moment, so it happens on its own thread; calls before then are skipped.
 */
class BalanceAudio {
    companion object {
        private const val RATE = 22050
        private const val TAG = "BalanceAudio"

        /** TUNE: music volume, 0..1. Kept low so the spoken tips are clear. */
        const val MUSIC_VOLUME = 0.35f
        /** TUNE: sound effect volume, 0..1. */
        const val EFFECT_VOLUME = 0.9f
        /** TUNE: music speed in beats per minute. */
        private const val BPM = 96.0
    }

    @Volatile private var music: AudioTrack? = null
    @Volatile private var fall: AudioTrack? = null
    @Volatile private var jingle: AudioTrack? = null
    @Volatile private var released = false
    @Volatile private var wantMusic = false

    /** Turn everything on or off (the 🔊 button). */
    var muted = false
        set(value) {
            field = value
            if (value) { pauseMusic(); stopTrack(fall); stopTrack(jingle) } else if (wantMusic) startMusic()
        }

    init {
        Thread {
            try {
                val m = staticTrack(makeMusic(), loop = true)
                val f = staticTrack(makeBooksFall(), loop = false)
                val j = staticTrack(makeWin(), loop = false)
                synchronized(this) {
                    if (released) { m?.release(); f?.release(); j?.release(); return@Thread }
                    music = m; fall = f; jingle = j
                    m?.setVolume(MUSIC_VOLUME)
                    f?.setVolume(EFFECT_VOLUME)
                    j?.setVolume(EFFECT_VOLUME)
                }
                if (wantMusic && !muted) startMusic()
            } catch (e: Exception) {
                Log.w(TAG, "could not make the game sounds", e)
            }
        }.apply { name = "BalanceAudio"; start() }
    }

    /** Starts (or carries on) the background music. */
    fun startMusic() {
        wantMusic = true
        if (muted) return
        synchronized(this) {
            val m = music ?: return
            try { if (m.playState != AudioTrack.PLAYSTATE_PLAYING) m.play() } catch (e: IllegalStateException) { Log.w(TAG, "music", e) }
        }
    }

    fun pauseMusic() {
        synchronized(this) {
            try { music?.takeIf { it.playState == AudioTrack.PLAYSTATE_PLAYING }?.pause() } catch (e: IllegalStateException) { Log.w(TAG, "music", e) }
        }
    }

    /** The books fall off the head and land on the floor. */
    fun booksFall() = playOnce(fall)

    /** Made it to 15 seconds. */
    fun win() = playOnce(jingle)

    fun release() {
        synchronized(this) {
            released = true
            listOf(music, fall, jingle).forEach { it?.release() }
            music = null; fall = null; jingle = null
        }
    }

    // ---------------------------------------------------------------- playback

    private fun playOnce(t: AudioTrack?) {
        if (muted || t == null) return
        synchronized(this) {
            if (released) return
            try {
                // a static track plays from the start again after stop() + reloadStaticData()
                if (t.playState != AudioTrack.PLAYSTATE_STOPPED) t.stop()
                t.reloadStaticData()
                t.play()
            } catch (e: IllegalStateException) {
                Log.w(TAG, "effect", e)
            }
        }
    }

    private fun stopTrack(t: AudioTrack?) {
        synchronized(this) {
            try { t?.takeIf { it.playState == AudioTrack.PLAYSTATE_PLAYING }?.stop() } catch (e: IllegalStateException) { Log.w(TAG, "stop", e) }
        }
    }

    /** Puts the whole sound in the track up front (MODE_STATIC), so it can loop or replay at once. */
    private fun staticTrack(samples: FloatArray, loop: Boolean): AudioTrack? {
        val pcm = ShortArray(samples.size) { (samples[it].coerceIn(-1f, 1f) * 32000).toInt().toShort() }
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(pcm.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        if (t.write(pcm, 0, pcm.size) != pcm.size) { t.release(); return null }
        if (loop) t.setLoopPoints(0, pcm.size, -1)   // -1 = loop forever
        return t
    }

    // ---------------------------------------------------------------- making the sounds

    /** Frequency of a note: 0 = middle C, 1 = C#, ... 12 = the C above. */
    private fun freq(semitone: Int) = 261.63 * 2.0.pow(semitone / 12.0)

    /** Adds a soft bell-like note (sine plus a quiet octave, fading out) into [out]. */
    private fun addNote(out: FloatArray, startSec: Double, lenSec: Double, f: Double, vol: Float, wrap: Boolean = false) {
        val start = (startSec * RATE).toInt()
        val n = (lenSec * RATE).toInt()
        for (i in 0 until n) {
            // wrap = notes that run past the end carry on at the start, so a loop has no click
            val idx = if (wrap) (start + i) % out.size else start + i
            if (idx !in out.indices) break
            val t = i.toDouble() / RATE
            val attack = (t / 0.01).coerceAtMost(1.0)                  // no click at the start
            val decay = exp(-3.0 * t / lenSec)
            val release = ((n - i).toDouble() / (0.02 * RATE)).coerceAtMost(1.0)   // no click at the end
            val wave = sin(2 * PI * f * t) + 0.3 * sin(4 * PI * f * t)
            out[idx] += (vol * attack * decay * release * wave).toFloat()
        }
    }

    /** A calm 8-bar tune in C major that loops: C - Am - F - G, twice, with a different melody each time. */
    private fun makeMusic(): FloatArray {
        val beat = 60.0 / BPM
        val bars = 8
        val out = FloatArray((bars * 4 * beat * RATE).toInt())
        // chord roots (bass, one octave down) and chord notes for each bar
        val roots = listOf(-12, -15, -19, -17, -12, -15, -19, -17)
        val chords = listOf(
            listOf(0, 4, 7), listOf(-3, 0, 4), listOf(-7, -3, 0), listOf(-5, -1, 2),
            listOf(0, 4, 7), listOf(-3, 0, 4), listOf(-7, -3, 0), listOf(-5, -1, 2),
        )
        // melody: (beat in the bar, semitone), 2 bars per line
        val melody = listOf(
            listOf(0.0 to 12, 1.0 to 16, 2.0 to 19, 3.0 to 16), listOf(0.0 to 12, 1.5 to 14, 2.0 to 16, 3.0 to 12),
            listOf(0.0 to 9, 1.0 to 12, 2.0 to 17, 3.0 to 16), listOf(0.0 to 14, 1.0 to 11, 2.0 to 14, 3.0 to 19),
            listOf(0.0 to 19, 1.0 to 16, 2.0 to 12, 3.0 to 16), listOf(0.0 to 21, 1.5 to 19, 2.0 to 16, 3.0 to 12),
            listOf(0.0 to 17, 1.0 to 21, 2.0 to 19, 3.0 to 17), listOf(0.0 to 14, 1.0 to 11, 2.0 to 7, 3.0 to 11),
        )
        for (bar in 0 until bars) {
            val t0 = bar * 4 * beat
            // bass on beats 1 and 3
            addNote(out, t0, 2 * beat, freq(roots[bar]), 0.22f, wrap = true)
            addNote(out, t0 + 2 * beat, 2 * beat, freq(roots[bar]), 0.16f, wrap = true)
            // soft broken chord on every half beat
            for (h in 0 until 8) {
                val note = chords[bar][listOf(0, 1, 2, 1, 0, 1, 2, 1)[h]]
                addNote(out, t0 + h * beat / 2, beat * 0.9, freq(note), 0.07f, wrap = true)
            }
            for ((b, note) in melody[bar]) addNote(out, t0 + b * beat, beat * 1.2, freq(note), 0.16f, wrap = true)
        }
        normalise(out, 0.8f)
        return out
    }

    /** Whoosh as the books slide off, then five thuds, one per book, like they land on the floor. */
    private fun makeBooksFall(): FloatArray {
        val out = FloatArray((1.6 * RATE).toInt())
        val rnd = Random(7)
        // whoosh: filtered noise that rises and fades (0 - 0.35 s)
        var lp = 0.0
        val whooshN = (0.35 * RATE).toInt()
        for (i in 0 until whooshN) {
            val t = i.toDouble() / whooshN
            val cutoff = 0.05 + 0.25 * t                 // gets brighter as the books speed up
            lp += cutoff * (rnd.nextDouble(-1.0, 1.0) - lp)
            out[i] += (0.5 * sin(PI * t) * lp).toFloat()
        }
        // thuds: a low "boom" whose pitch drops, plus a slap of noise for the cover hitting the floor
        val hits = listOf(0.38, 0.50, 0.58, 0.70, 0.82)
        hits.forEachIndexed { k, at ->
            val start = (at * RATE).toInt()
            val n = (0.30 * RATE).toInt()
            val base = 95.0 + 18 * k
            var phase = 0.0
            var slap = 0.0
            for (i in 0 until n) {
                val idx = start + i
                if (idx !in out.indices) break
                val t = i.toDouble() / RATE
                val f = base * (1.0 + 1.5 * exp(-t * 40))   // quick pitch drop = heavy thump
                phase += 2 * PI * f / RATE
                val boom = sin(phase) * exp(-t * 18)
                slap += 0.6 * (rnd.nextDouble(-1.0, 1.0) - slap)
                val slapEnv = exp(-t * 70)
                out[idx] += (0.9 * boom + 0.5 * slap * slapEnv).toFloat() * (1f - 0.08f * k)
            }
        }
        normalise(out, 0.95f)
        return out
    }

    /** Short rising jingle: C E G C, then a chord. */
    private fun makeWin(): FloatArray {
        val out = FloatArray((1.4 * RATE).toInt())
        listOf(12, 16, 19, 24).forEachIndexed { i, n -> addNote(out, i * 0.12, 0.35, freq(n), 0.3f) }
        for (n in listOf(12, 16, 19, 24)) addNote(out, 0.5, 0.85, freq(n), 0.18f)
        normalise(out, 0.9f)
        return out
    }

    private fun normalise(a: FloatArray, peak: Float) {
        var max = 0f
        for (v in a) if (kotlin.math.abs(v) > max) max = kotlin.math.abs(v)
        if (max > 0f) for (i in a.indices) a[i] = a[i] / max * peak
    }
}
