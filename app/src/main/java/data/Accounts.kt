package com.movekaki.posecam.data

import android.content.Context
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.firestore
import org.json.JSONObject

/** The two kinds of account. dbValue is what is saved in the database. */
enum class AccountType(val dbValue: String) {
    /** Does the physio's exercises. Results are saved and the physio can see them. */
    PATIENT("patient"),

    /** A family member who only plays games with a patient. Nothing about them is saved. */
    PLAYER("player");

    companion object {
        fun from(value: String?) = entries.find { it.dbValue == value } ?: PATIENT
    }
}

/** The person who is signed in. */
data class UserAccount(
    val uid: String,
    val username: String,
    val displayName: String,
    val type: AccountType,
    /** patients/{patientId} in the database for a patient account. Empty for a player. */
    val patientId: String,
) {
    val isPlayer: Boolean get() = type == AccountType.PLAYER
}

/** Why creating an account or logging in failed. The screens turn these into words. */
enum class AccountError { USERNAME_INVALID, USERNAME_TAKEN, PASSWORD_SHORT, WRONG_LOGIN, NO_INTERNET, SIGN_IN_OFF, OTHER }

/**
 * Create account, log in and log out.
 *
 * Passwords are handled by Firebase Authentication (Email/Password sign-in). Firebase stores
 * each password safely (hashed, never as plain text), so nobody can read it, not even us.
 * The username becomes a hidden email: "kaki_ah_ma" -> "kaki_ah_ma@movekaki.app".
 *
 * Everything else about the account is in Firestore:
 *   users/{uid}           username, displayName, accountType ("patient" or "player"), patientId
 *   usernames/{username}  uid and accountType (one document per username, to look people up)
 *   patients/{uid}        made for patient accounts only, so the physio sees them on the website
 *
 * Before this works: Firebase console > Authentication > Get started > Sign-in method >
 * Email/Password > Enable.
 */
object Accounts {
    private const val TAG = "Accounts"
    private const val EMAIL_DOMAIN = "movekaki.app"
    private const val PREFS_KEY = "account"
    private val USERNAME_RULE = Regex("^[a-z0-9_]{3,20}$")

    /** Usernames are saved in small letters without spaces around them. */
    fun cleanUsername(raw: String) = raw.trim().lowercase()

    fun isValidUsername(username: String) = USERNAME_RULE.matches(username)

    private fun emailFor(username: String) = "$username@$EMAIL_DOMAIN"

    /** True if Firebase still remembers someone signed in on this phone. */
    val isSignedIn: Boolean get() = Firebase.auth.currentUser != null

    fun createAccount(
        rawUsername: String,
        password: String,
        displayName: String,
        type: AccountType,
        onDone: (UserAccount?, AccountError?, String?) -> Unit,
    ) {
        val username = cleanUsername(rawUsername)
        if (!isValidUsername(username)) return onDone(null, AccountError.USERNAME_INVALID, null)
        if (password.length < 6) return onDone(null, AccountError.PASSWORD_SHORT, null)

        Firebase.auth.createUserWithEmailAndPassword(emailFor(username), password)
            .addOnSuccessListener { result ->
                val user = result.user ?: return@addOnSuccessListener onDone(null, AccountError.OTHER, "no user")
                val uid = user.uid
                val account = UserAccount(
                    uid = uid,
                    username = username,
                    displayName = displayName.trim().ifBlank { username },
                    type = type,
                    patientId = if (type == AccountType.PATIENT) uid else "",
                )
                val db = Firebase.firestore
                val batch = db.batch()
                batch.set(
                    db.collection("users").document(uid),
                    mapOf(
                        "username" to username,
                        "displayName" to account.displayName,
                        "accountType" to type.dbValue,
                        "patientId" to account.patientId.ifBlank { null },
                        "createdAt" to FieldValue.serverTimestamp(),
                    ),
                )
                batch.set(
                    db.collection("usernames").document(username),
                    mapOf("uid" to uid, "accountType" to type.dbValue),
                )
                if (type == AccountType.PATIENT) {
                    // the physio's website lists everyone in "patients"
                    batch.set(
                        db.collection("patients").document(uid),
                        mapOf(
                            "name" to account.displayName,
                            "username" to username,
                            "accountUid" to uid,
                            "physioId" to "test_physio",
                            "createdAt" to FieldValue.serverTimestamp(),
                        ),
                        SetOptions.merge(),
                    )
                }
                batch.commit()
                    .addOnSuccessListener { onDone(account, null, null) }
                    .addOnFailureListener { e ->
                        Log.e(TAG, "Saving the new account failed", e)
                        user.delete()   // so the username can be tried again
                        Firebase.auth.signOut()
                        onDone(null, errorFor(e), e.message)
                    }
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "Create account failed", e)
                onDone(null, errorFor(e), e.message)
            }
    }

    fun logIn(rawUsername: String, password: String, onDone: (UserAccount?, AccountError?, String?) -> Unit) {
        val username = cleanUsername(rawUsername)
        if (!isValidUsername(username) || password.isEmpty()) return onDone(null, AccountError.WRONG_LOGIN, null)
        Firebase.auth.signInWithEmailAndPassword(emailFor(username), password)
            .addOnSuccessListener { result ->
                val uid = result.user?.uid ?: return@addOnSuccessListener onDone(null, AccountError.OTHER, "no user")
                loadProfile(uid, onDone)
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "Log in failed", e)
                onDone(null, errorFor(e), e.message)
            }
    }

    /** Reads users/{uid}. Works offline too if it was read before. */
    fun loadProfile(uid: String, onDone: (UserAccount?, AccountError?, String?) -> Unit) {
        Firebase.firestore.collection("users").document(uid).get()
            .addOnSuccessListener { d ->
                if (!d.exists()) return@addOnSuccessListener onDone(null, AccountError.OTHER, "This account has no profile in the database")
                val type = AccountType.from(d.getString("accountType"))
                onDone(
                    UserAccount(
                        uid = uid,
                        username = d.getString("username") ?: "",
                        displayName = d.getString("displayName") ?: d.getString("username") ?: "",
                        type = type,
                        patientId = if (type == AccountType.PATIENT) d.getString("patientId") ?: uid else "",
                    ),
                    null, null,
                )
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "Loading the profile failed", e)
                onDone(null, errorFor(e), e.message)
            }
    }

    fun logOut(context: Context) {
        Firebase.auth.signOut()
        prefs(context).edit().remove(PREFS_KEY).apply()
    }

    // ---- a copy on the phone, so the app opens straight away (and offline) ----

    fun saveOnPhone(context: Context, a: UserAccount) {
        prefs(context).edit().putString(
            PREFS_KEY,
            JSONObject()
                .put("uid", a.uid).put("username", a.username).put("displayName", a.displayName)
                .put("type", a.type.dbValue).put("patientId", a.patientId)
                .toString(),
        ).apply()
    }

    /** The account saved on the phone, if Firebase still has the same person signed in. */
    fun loadFromPhone(context: Context): UserAccount? {
        val json = prefs(context).getString(PREFS_KEY, null) ?: return null
        val uid = Firebase.auth.currentUser?.uid ?: return null
        return runCatching {
            val j = JSONObject(json)
            if (j.getString("uid") != uid) return null
            UserAccount(
                uid = uid,
                username = j.optString("username"),
                displayName = j.optString("displayName"),
                type = AccountType.from(j.optString("type")),
                patientId = j.optString("patientId"),
            )
        }.getOrNull()
    }

    private fun prefs(context: Context) = context.getSharedPreferences("movekaki", Context.MODE_PRIVATE)

    private fun errorFor(e: Exception): AccountError {
        val code = (e as? FirebaseAuthException)?.errorCode ?: ""
        val text = (e.message ?: "") + code
        return when {
            e is FirebaseAuthUserCollisionException -> AccountError.USERNAME_TAKEN
            e is FirebaseAuthWeakPasswordException -> AccountError.PASSWORD_SHORT
            e is FirebaseAuthInvalidUserException || e is FirebaseAuthInvalidCredentialsException -> AccountError.WRONG_LOGIN
            e is FirebaseNetworkException -> AccountError.NO_INTERNET
            "OPERATION_NOT_ALLOWED" in text || "CONFIGURATION_NOT_FOUND" in text -> AccountError.SIGN_IN_OFF
            else -> AccountError.OTHER
        }
    }
}