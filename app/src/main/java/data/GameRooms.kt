package com.movekaki.posecam.data

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.firestore
import kotlin.random.Random

/** One person in a game room. Only rep counts are shared, never accuracy or angles. */
data class RoomPlayer(
    val uid: String,
    val name: String,
    val type: AccountType,
    val goodReps: Int,
    val badReps: Int,
    val done: Boolean,
)

/** A live race between a patient and a family member, each on their own phone. */
data class GameRoom(
    val code: String,
    val hostUid: String,
    val hostName: String,
    val exerciseId: String,
    val exerciseTitle: String,
    val exerciseEmoji: String,
    val targetReps: Int,
    val status: String,
    val players: List<RoomPlayer>,
) {
    fun partnerOf(uid: String) = players.firstOrNull { it.uid != uid }
}

/** Why joining a room failed. The screens turn these into words. */
enum class RoomError { NOT_FOUND, FULL, STARTED, NO_INTERNET, OTHER }

/**
 * Game rooms, so a family member can race the patient from their own phone.
 *
 *   rooms/{code}   code (4 digits), hostUid, hostName, exerciseId, exerciseTitle, exerciseEmoji,
 *                  targetReps, status ("waiting" -> "racing" -> "closed"), createdAt,
 *                  players: { uid: { name, accountType, goodReps, badReps, done } }
 *
 * How a race works:
 *  1. The patient picks an exercise with "Family" and gets a code (create).
 *  2. The family member types the code on their phone (join).
 *  3. The patient presses Start race (start). Both phones open the race.
 *  4. Each phone counts its own person's reps with its own camera, and writes only the number
 *     of good and bad reps here (report). The other phone moves the partner's boat from these.
 *  5. When both have finished, the room is deleted (finish). So nothing about the family
 *     member stays in the database. The patient's own result is saved as usual.
 */
object Rooms {
    private const val TAG = "Rooms"
    const val WAITING = "waiting"
    const val RACING = "racing"
    const val CLOSED = "closed"
    const val MAX_PLAYERS = 2

    /** A room older than this is treated as abandoned, and its code can be used again. */
    private const val ROOM_LIFETIME_MS = 3 * 60 * 60 * 1000L

    private val rooms get() = Firebase.firestore.collection("rooms")

    /** Makes a new room with a free 4-digit code. [onDone] gets the code, or an error message. */
    fun create(host: UserAccount, exercise: ExerciseType, targetReps: Int, onDone: (code: String?, error: String?) -> Unit) {
        tryCreate(host, exercise, targetReps, attempt = 1, onDone)
    }

    private fun tryCreate(host: UserAccount, exercise: ExerciseType, reps: Int, attempt: Int, onDone: (String?, String?) -> Unit) {
        val code = Random.nextInt(1000, 10000).toString()
        val ref = rooms.document(code)
        val now = System.currentTimeMillis()
        Firebase.firestore.runTransaction { tx ->
            val old = tx.get(ref)
            val oldTime = old.getLong("createdAtMillis") ?: 0L
            if (old.exists() && old.getString("status") != CLOSED && now - oldTime < ROOM_LIFETIME_MS) {
                throw FirebaseFirestoreException("code in use", FirebaseFirestoreException.Code.ALREADY_EXISTS)
            }
            tx.set(
                ref,
                mapOf(
                    "code" to code,
                    "hostUid" to host.uid,
                    "hostName" to host.displayName,
                    "exerciseId" to exercise.dbId,
                    "exerciseTitle" to exercise.title,
                    "exerciseEmoji" to exercise.emoji,
                    "targetReps" to reps,
                    "status" to WAITING,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "createdAtMillis" to now,
                    "players" to mapOf(host.uid to playerMap(host)),
                ),
            )
            code
        }
            .addOnSuccessListener { onDone(it, null) }
            .addOnFailureListener { e ->
                val inUse = (e as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.ALREADY_EXISTS
                if (inUse && attempt < 8) tryCreate(host, exercise, reps, attempt + 1, onDone)
                else {
                    Log.e(TAG, "Creating a room failed", e)
                    onDone(null, e.message ?: "error")
                }
            }
    }

    /** Adds [me] to room [code]. */
    fun join(code: String, me: UserAccount, onDone: (GameRoom?, RoomError?) -> Unit) {
        val ref = rooms.document(code.trim())
        Firebase.firestore.runTransaction { tx ->
            val snap = tx.get(ref)
            val room = parse(snap) ?: throw RoomProblem(RoomError.NOT_FOUND)
            if (room.status == CLOSED) throw RoomProblem(RoomError.NOT_FOUND)
            if (room.players.none { it.uid == me.uid }) {
                if (room.status != WAITING) throw RoomProblem(RoomError.STARTED)
                if (room.players.size >= MAX_PLAYERS) throw RoomProblem(RoomError.FULL)
                tx.update(ref, "players.${me.uid}", playerMap(me))
            }
            room
        }
            .addOnSuccessListener { onDone(it, null) }
            .addOnFailureListener { e ->
                Log.e(TAG, "Joining room $code failed", e)
                val problem = generateSequence(e as Throwable) { it.cause }.filterIsInstance<RoomProblem>().firstOrNull()
                onDone(
                    null,
                    when {
                        problem != null -> problem.error
                        (e as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.UNAVAILABLE -> RoomError.NO_INTERNET
                        else -> RoomError.OTHER
                    },
                )
            }
    }

    /** Follows the room live. [onChange] gets null if the room was deleted. */
    fun listen(code: String, onChange: (GameRoom?) -> Unit): ListenerRegistration =
        rooms.document(code).addSnapshotListener { snap, err ->
            if (err != null) { Log.e(TAG, "Room listener failed", err); return@addSnapshotListener }
            onChange(snap?.let { parse(it) })
        }

    fun start(code: String) {
        rooms.document(code).update("status", RACING)
            .addOnFailureListener { Log.e(TAG, "Starting room $code failed", it) }
    }

    /** Shares how many good and bad reps this person has done so far. */
    fun report(code: String, uid: String, goodReps: Int, badReps: Int) {
        rooms.document(code).update("players.$uid.goodReps", goodReps, "players.$uid.badReps", badReps)
            .addOnFailureListener { Log.e(TAG, "Reporting reps failed", it) }
    }

    /** This person has finished. When everyone has, the room is deleted. */
    fun finish(code: String, uid: String) {
        val ref = rooms.document(code)
        Firebase.firestore.runTransaction { tx ->
            val room = parse(tx.get(ref)) ?: return@runTransaction null
            val everyoneDone = room.players.all { it.uid == uid || it.done }
            if (everyoneDone) tx.delete(ref) else tx.update(ref, "players.$uid.done", true)
            null
        }.addOnFailureListener { Log.e(TAG, "Finishing room $code failed", it) }
    }

    /** Leaving before the race: the host closes the room, a guest just leaves it. */
    fun leave(code: String, me: UserAccount, isHost: Boolean) {
        val ref = rooms.document(code)
        val task = if (isHost) ref.delete() else ref.update("players.${me.uid}", FieldValue.delete())
        task.addOnFailureListener { Log.e(TAG, "Leaving room $code failed", it) }
    }

    /**
     * Everything a phone needs to play the room's exercise: for a family member this replaces
     * the physio's plan (they have none). The angles are the exercise's normal ones.
     */
    fun planFor(room: GameRoom, onDone: (ExercisePlan?) -> Unit) {
        Firebase.firestore.collection("exercises").document(room.exerciseId).get()
            .addOnSuccessListener { d ->
                val doc = runCatching { d.toObject(Exercise::class.java)?.copy(id = d.id) }.getOrNull()
                val builtIn = ExerciseType.entries.find { it.dbId == room.exerciseId }
                val type = builtIn ?: doc?.takeIf { it.playable }?.let { ExerciseType.fromDatabase(it) }
                if (type == null) return@addOnSuccessListener onDone(null)
                onDone(planOf(type, doc, room.targetReps))
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "Loading the room's exercise failed", e)
                // the two built-in exercises work without the database
                val builtIn = ExerciseType.entries.find { it.dbId == room.exerciseId }
                onDone(builtIn?.let { planOf(it, null, room.targetReps) })
            }
    }

    private fun planOf(type: ExerciseType, doc: Exercise?, reps: Int) = ExercisePlan(
        reps = mapOf(type to reps),
        enabled = setOf(type),
        exercises = listOf(type),
        documents = doc?.let { mapOf(type to it) } ?: emptyMap(),
        settings = mapOf(type to ExerciseSettings.from(type, doc, null)),
    )

    private fun playerMap(a: UserAccount) = mapOf(
        "name" to a.displayName,
        "accountType" to a.type.dbValue,
        "goodReps" to 0,
        "badReps" to 0,
        "done" to false,
    )

    private fun parse(d: DocumentSnapshot): GameRoom? {
        if (!d.exists()) return null
        val players = (d.get("players") as? Map<*, *>).orEmpty().mapNotNull { (k, v) ->
            val m = v as? Map<*, *> ?: return@mapNotNull null
            RoomPlayer(
                uid = k.toString(),
                name = m["name"]?.toString() ?: "",
                type = AccountType.from(m["accountType"]?.toString()),
                goodReps = (m["goodReps"] as? Number)?.toInt() ?: 0,
                badReps = (m["badReps"] as? Number)?.toInt() ?: 0,
                done = m["done"] as? Boolean ?: false,
            )
        }
        val hostUid = d.getString("hostUid") ?: ""
        return GameRoom(
            code = d.id,
            hostUid = hostUid,
            hostName = d.getString("hostName") ?: "",
            exerciseId = d.getString("exerciseId") ?: "",
            exerciseTitle = d.getString("exerciseTitle") ?: "",
            exerciseEmoji = d.getString("exerciseEmoji") ?: "🏃",
            targetReps = d.getLong("targetReps")?.toInt() ?: 10,
            status = d.getString("status") ?: WAITING,
            // host first in the list
            players = players.sortedBy { if (it.uid == hostUid) 0 else 1 },
        )
    }

    private class RoomProblem(val error: RoomError) : Exception(error.name)
}