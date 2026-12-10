package com.movekaki.posecam.game

import com.movekaki.posecam.data.ExerciseType
import com.movekaki.posecam.data.FoodType
import com.movekaki.posecam.data.SessionResult
import com.movekaki.posecam.i18n.T
import kotlin.math.abs
import kotlin.math.min

/**
 * Rowing boat race. No Android code in here so we can unit test it.
 *
 * How it works:
 *  - Every GOOD rep = one paddle stroke. Boat moves forward.
 *  - Steady rhythm (reps evenly spaced) and combos make each stroke longer.
 *  - BAD rep (wrong form) = boat wobbles and slips back a bit, combo lost.
 *  - Stop moving for too long = the river current pulls the boat backwards.
 *  - Combo of 3 / 6 / 9 ... drops food on the river ahead. Row to it to collect it.
 *  - Race against "Ah Huat's sampan" (1 player) or against your kaki (2 players).
 */
class RowingGame(
    val exercise: ExerciseType,
    val targetReps: Int,
    val players: Int,
    startTimeMs: Long,
    /** Seconds one rep should take, from the database (detection.tempoSeconds). */
    private val tempoSec: Float = exercise.tempoSec,
) {
    var startTimeMs = startTimeMs
        private set

    companion object {
        const val METERS_PER_REP = 11f       // race length = reps x this (steady rowing finishes near the target reps)
        const val BASE_STROKE = 8f           // metres per good rep (before bonus)
        const val COMBO_BONUS = 0.5f         // extra metres per combo level
        const val MAX_COMBO_BONUS_LEVEL = 5
        const val BAD_REP_SLIP = 3f          // metres back for a wrong rep
        const val CURRENT_SPEED = 1.2f       // m/s backwards when idle
        const val IDLE_FACTOR = 2.2f         // idle after (tempo x this) seconds
        const val RIVAL_SLOWNESS = 1.35f     // rival is a bit slower than perfect pace
        const val STEADY_FOR_COMBO = 0.6f    // rhythm below this resets the combo
        const val PICKUP_EVERY_COMBO = 3
        const val PICKUP_AHEAD_M = 12f
    }

    val raceLength = targetReps * METERS_PER_REP
    val hasRival = players == 1
    val rivalName get() = T.rivalName
    private val rivalSpeed = raceLength / (targetReps * tempoSec * RIVAL_SLOWNESS)
    val timeLimitSec = targetReps * tempoSec * 3f + 30f

    var rivalDistance = 0f
        private set
    var rivalFinishedAtMs: Long? = null
        private set

    val boats = List(players) { Boat(index = it) }
    val popups = mutableListOf<Popup>()
    val pickups = mutableListOf<Pickup>()
    var isOver = false
        private set
    var endTimeMs = 0L
        private set

    class Boat(val index: Int) {
        var distance = 0f              // what we draw
        var target = 0f                // where the boat is gliding to
        var goodReps = 0
        var badReps = 0
        var combo = 0
        var bestCombo = 0
        var lastRepMs = -1L
        val intervals = ArrayDeque<Float>()
        var rhythm = 0.7f              // latest rhythm score 0..1 (shown on the meter)
        var rhythmSum = 0f
        var rhythmCount = 0
        var lastStrokeMs = -100_000L   // for oar / splash animation
        var lastWobbleMs = -100_000L   // for bad rep wobble
        var drifting = false
        var visible = true
        var finishedAtMs: Long? = null
        val food = mutableMapOf<FoodType, Int>()
        val mistakes = mutableMapOf<String, Int>()

        val consistency: Float get() = if (rhythmCount == 0) 0f else rhythmSum / rhythmCount
        val finished get() = finishedAtMs != null
    }

    enum class PopupKind { GOOD, BAD, INFO, FOOD }
    data class Popup(val text: String, val kind: PopupKind, val player: Int, val timeMs: Long)
    data class Pickup(val food: FoodType, val atMeters: Float, val player: Int, var collected: Boolean = false)

    /** Called by the exercise checker every time a rep is finished. */
    fun onRep(player: Int, good: Boolean, message: String, nowMs: Long) {
        if (isOver) return
        val b = boats.getOrNull(player) ?: return
        if (b.finished) return

        if (good) {
            // rhythm: how close this gap between reps is to the player's recent gaps
            val r = if (b.lastRepMs > 0) {
                val gap = (nowMs - b.lastRepMs) / 1000f
                val score = rhythmScore(b.intervals, gap)
                b.intervals.addLast(gap)
                if (b.intervals.size > 4) b.intervals.removeFirst()
                score
            } else 0.7f
            b.rhythm = r
            b.rhythmSum += r
            b.rhythmCount++
            // off-beat rep (much faster or slower than usual) breaks the combo
            val offBeat = r < STEADY_FOR_COMBO && b.intervals.size >= 2
            if (offBeat) b.combo = 0

            val comboLevel = min(b.combo, MAX_COMBO_BONUS_LEVEL)
            val stroke = BASE_STROKE * (0.7f + 0.6f * r) + comboLevel * COMBO_BONUS
            b.target += stroke
            b.goodReps++
            b.combo++
            b.bestCombo = maxOf(b.bestCombo, b.combo)
            b.lastStrokeMs = nowMs

            val text = when {
                b.combo >= 3 && b.combo % PICKUP_EVERY_COMBO == 0 -> T.comboPopup(b.combo)
                offBeat -> T.steadyPace(stroke.toInt())
                r >= 0.85f && b.intervals.size >= 2 -> T.perfectRhythm(stroke.toInt())
                else -> T.plusMetres(message, stroke.toInt())
            }
            popups += Popup(text, PopupKind.GOOD, player, nowMs)

            if (b.combo % PICKUP_EVERY_COMBO == 0) {
                // better combo = better food floating on the river
                val food = when {
                    b.combo >= 9 -> FoodType.ICE_KACANG
                    b.combo >= 6 -> FoodType.CHICKEN_RICE
                    else -> FoodType.KAYA_TOAST
                }
                pickups += Pickup(food, b.target + PICKUP_AHEAD_M, player)
            }
        } else {
            b.badReps++
            b.combo = 0
            b.target = (b.target - BAD_REP_SLIP).coerceAtLeast(0f)
            b.lastWobbleMs = nowMs
            b.mistakes[message] = (b.mistakes[message] ?: 0) + 1   // English, saved to the database
            popups += Popup(T.cue(message), PopupKind.BAD, player, nowMs)
        }
        b.lastRepMs = nowMs
    }

    fun setVisible(player: Int, visible: Boolean) {
        boats.getOrNull(player)?.visible = visible
    }

    /** Call every frame. dt in seconds. */
    fun update(dt: Float, nowMs: Long) {
        if (isOver) return
        val elapsed = (nowMs - startTimeMs) / 1000f

        for (b in boats) {
            if (b.finished) continue
            val lastMove = if (b.lastRepMs > 0) b.lastRepMs else startTimeMs
            val idle = (nowMs - lastMove) / 1000f
            // don't punish if the camera can't see them (they may be adjusting)
            b.drifting = b.visible && idle > tempoSec * IDLE_FACTOR
            if (b.drifting) {
                b.target = (b.target - CURRENT_SPEED * dt).coerceAtLeast(0f)
                if (b.combo > 0) {
                    b.combo = 0
                    popups += Popup(T.currentPulling, PopupKind.INFO, b.index, nowMs)
                }
            }
            // smooth glide towards target
            b.distance += (b.target - b.distance) * min(1f, dt * 3f)

            for (p in pickups) {
                if (!p.collected && p.player == b.index && b.distance >= p.atMeters) {
                    p.collected = true
                    b.food[p.food] = (b.food[p.food] ?: 0) + 1
                    popups += Popup(T.gotFood(p.food.emoji, T.food(p.food)), PopupKind.FOOD, b.index, nowMs)
                }
            }
            if (b.distance >= raceLength) {
                b.distance = raceLength
                b.finishedAtMs = nowMs
                popups += Popup(T.finishPopup, PopupKind.INFO, b.index, nowMs)
            }
        }

        if (hasRival && rivalFinishedAtMs == null) {
            rivalDistance = min(raceLength, rivalDistance + rivalSpeed * dt)
            if (rivalDistance >= raceLength) rivalFinishedAtMs = nowMs
        }

        // drop old popups
        popups.removeAll { nowMs - it.timeMs > 2200 }

        if (boats.all { it.finished } || elapsed > timeLimitSec) {
            isOver = true
            endTimeMs = nowMs
        }
    }

    /** After a pause: move all the clocks forward so the pause doesn't count. */
    fun shiftTime(ms: Long) {
        startTimeMs += ms
        for (b in boats) if (b.lastRepMs > 0) b.lastRepMs += ms
    }

    /** Stop early (patient pressed Stop). */
    fun stop(nowMs: Long) {
        if (!isOver) {
            isOver = true
            endTimeMs = nowMs
        }
    }

    fun beatRival(b: Boat): Boolean {
        if (!hasRival || !b.finished) return false
        val rf = rivalFinishedAtMs ?: return true
        return b.finishedAtMs!! <= rf
    }

    fun stars(b: Boat): Int {
        val total = b.goodReps + b.badReps
        val accuracy = if (total == 0) 0f else b.goodReps.toFloat() / total
        return when {
            b.finished && accuracy >= 0.8f && b.consistency >= 0.7f -> 3
            b.finished -> 2
            b.goodReps > 0 -> 1     // always reward trying
            else -> 0
        }
    }

    /** Food from the race = river pickups + end bonus. More reps + better rhythm = more food. */
    fun foodEarned(b: Boat): Map<FoodType, Int> {
        val food = b.food.toMutableMap()
        fun add(f: FoodType, n: Int) { if (n > 0) food[f] = (food[f] ?: 0) + n }
        add(FoodType.KAYA_TOAST, b.goodReps / 3)
        if (b.finished) add(FoodType.CHICKEN_RICE, 1)
        if (b.consistency >= 0.8f && b.goodReps >= 5) add(FoodType.ICE_KACANG, 1)
        if (beatRival(b)) add(FoodType.ICE_KACANG, 1)
        return food
    }

    fun result(player: Int): SessionResult {
        val b = boats[player]
        val end = if (endTimeMs > 0) endTimeMs else b.lastRepMs
        return SessionResult(
            exercise = exercise,
            timestamp = startTimeMs,
            goodReps = b.goodReps,
            badReps = b.badReps,
            consistency = b.consistency,
            durationSec = ((end - startTimeMs) / 1000).toInt().coerceAtLeast(0),
            distanceM = b.distance.toInt(),
            raceLengthM = raceLength.toInt(),
            finished = b.finished,
            beatRival = beatRival(b),
            stars = stars(b),
            food = foodEarned(b),
            players = players,
            mistakes = b.mistakes.toMap(),
        )
    }

    /**
     * 1.0 = this gap is the same as your usual gap (very steady).
     * 0.0 = this gap is double (or zero) compared to usual.
     */
    private fun rhythmScore(previous: ArrayDeque<Float>, gap: Float): Float {
        if (previous.isEmpty()) return 0.75f
        val avg = previous.average().toFloat()
        if (avg <= 0f) return 0.5f
        return (1f - abs(gap - avg) / avg).coerceIn(0f, 1f)
    }
}