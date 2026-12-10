package com.movekaki.posecam.data

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.firestore
import com.movekaki.posecam.SessionRepository
import java.util.Date

/**
 * One filled-in EQ-5D-5L form.
 * Each of the 5 answers is 1 (no problems) to 5 (extreme / unable). [vas] is 0 to 100.
 */
data class Eq5dAnswers(
    val mobility: Int,
    val selfCare: Int,
    val usualActivities: Int,
    val pain: Int,
    val anxiety: Int,
    val vas: Int,
) {
    /** The usual 5-digit code, e.g. "11223". */
    val healthState: String get() = "$mobility$selfCare$usualActivities$pain$anxiety"

    /** EQ-5D-5L index (utility) with the Singapore value set: 1 = full health, below 0 = worse than dead. */
    val index: Double get() = Eq5dIndex.singapore(this)
}

/**
 * Singapore EQ-5D-5L value set (Luo N, Vasan Thakumar A, Cheng LJ, et al.
 * "Developing an EQ-5D-5L Value Set for Singapore". PharmacoEconomics 2025;43:1419-1431,
 * doi:10.1007/s40273-025-01519-7). Selected model ADD20-I, Table 4.
 *
 *   index = 1 - (decrements for each answer) - interactions
 *   interactions use (level - 1), e.g. MOxAD = (mobility - 1) * (anxiety - 1)
 *
 * The paper rounds to 3 decimals; 11111 = 1.000 and 55555 is about -0.85.
 * CHECK the two interaction numbers against Table 4 / Online Resource 1 of the paper before
 * using the index for research: they were the hardest to read from the published table.
 */
object Eq5dIndex {
    const val VALUE_SET = "Singapore EQ-5D-5L (Luo et al. 2025, ADD20-I)"

    // index 0 = level 1 (no problems), so it is always 0
    private val MO = doubleArrayOf(0.0, 0.065, 0.129, 0.314, 0.391)
    private val SC = doubleArrayOf(0.0, 0.063, 0.121, 0.274, 0.328)
    private val UA = doubleArrayOf(0.0, 0.070, 0.127, 0.246, 0.278)
    private val PD = doubleArrayOf(0.0, 0.044, 0.145, 0.479, 0.572)
    private val AD = doubleArrayOf(0.0, 0.086, 0.179, 0.432, 0.497)
    private const val MO_X_AD = -0.007
    private const val PD_X_AD = -0.007

    fun singapore(a: Eq5dAnswers): Double {
        val mo = a.mobility - 1; val sc = a.selfCare - 1; val ua = a.usualActivities - 1
        val pd = a.pain - 1; val ad = a.anxiety - 1
        val loss = MO[mo] + SC[sc] + UA[ua] + PD[pd] + AD[ad] +
                MO_X_AD * mo * ad + PD_X_AD * pd * ad
        return Math.round((1.0 - loss) * 1000.0) / 1000.0   // 3 decimals, like the paper
    }
}

/**
 * Saves EQ-5D forms to Firestore:
 *   patients/{patientId}/eq5d/{autoId}
 * and puts the latest one on the patient document (lastEq5d), so the website can show it quickly.
 * Firestore keeps the form on the phone and sends it later if there is no internet.
 */
object Eq5d {
    private const val TAG = "Eq5d"

    fun save(a: Eq5dAnswers, language: String, onDone: (error: String?) -> Unit) {
        val db = Firebase.firestore
        val patientRef = db.collection("patients").document(SessionRepository.PATIENT_ID)
        val now = System.currentTimeMillis()
        val doc = hashMapOf<String, Any?>(
            "version" to "EQ-5D-5L",
            "mobility" to a.mobility,
            "selfCare" to a.selfCare,
            "usualActivities" to a.usualActivities,
            "pain" to a.pain,
            "anxiety" to a.anxiety,
            "healthState" to a.healthState,
            "index" to a.index,
            "valueSet" to Eq5dIndex.VALUE_SET,
            "vas" to a.vas,
            "language" to language,
            "filledAt" to Timestamp(Date(now)),
            "filledAtMillis" to now,
            "reviewedByPhysio" to false,
        )
        patientRef.collection("eq5d").add(doc)
            .addOnSuccessListener {
                Log.d(TAG, "Saved EQ-5D ${it.id}: ${a.healthState}, index ${a.index}, VAS ${a.vas}")
                patientRef.set(
                    mapOf(
                        "lastActive" to now,
                        "lastEq5d" to mapOf(
                            "id" to it.id,
                            "healthState" to a.healthState,
                            "index" to a.index,
                            "vas" to a.vas,
                            "filledAtMillis" to now,
                        ),
                    ),
                    SetOptions.merge(),
                )
                onDone(null)
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "Saving EQ-5D failed", e)
                onDone(e.message ?: "Unknown error")
            }
    }
}