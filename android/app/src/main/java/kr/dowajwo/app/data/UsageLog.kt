package kr.dowajwo.app.data

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.tasks.await

/**
 * PRD 2장 성공 지표를 재기 위한 사용 기록. Firestore `sessions` 모음에 한 건씩 쌓는다.
 *
 * 화면 이미지, 목소리, 대화 내용은 기록하지 않는다 (PRD 6장 개인정보).
 * 남기는 것: 언제, 얼마나, 어디서 시작했는지, 어떻게 끝났는지, 안내 단계 수.
 */
object UsageLog {

    private const val TAG = "Dowajwo/Usage"

    enum class Outcome { Done, Stopped, Unsafe, Failed, TimeLimit }

    data class Record(
        val entry: String,
        val startedAtMs: Long,
        val endedAtMs: Long,
        val outcome: Outcome,
        val guideSteps: Int,
        val unverifiedSteps: Int,
        val reconnects: Int,
    )

    suspend fun write(record: Record) {
        try {
            val auth = Firebase.auth
            val user = auth.currentUser ?: auth.signInAnonymously().await().user ?: return
            Firebase.firestore.collection("sessions").add(
                mapOf(
                    "uid" to user.uid,
                    "entry" to record.entry,
                    "startedAtMs" to record.startedAtMs,
                    "endedAtMs" to record.endedAtMs,
                    "durationSec" to (record.endedAtMs - record.startedAtMs) / 1000,
                    "outcome" to record.outcome.name,
                    "guideSteps" to record.guideSteps,
                    "unverifiedSteps" to record.unverifiedSteps,
                    "reconnects" to record.reconnects,
                    "createdAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Log.i(TAG, "session saved (${record.outcome})")
        } catch (e: Exception) {
            // 기록 실패는 어르신 사용에 영향을 주지 않는다. 다만 왜 안 쌓이는지는 알 수 있게 남긴다.
            Log.w(TAG, "session not saved: ${e.javaClass.simpleName}: ${e.message}")
        }
    }
}
