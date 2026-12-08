package kr.dowajwo.app.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kr.dowajwo.app.session.HelpSessionService

/**
 * 디버그 빌드 전용 테스트 장치: Gemini 대신 AI 응답을 흉내 낸다.
 * Firebase 없이 에뮬레이터에서 안내 흐름(F4, 멈춤, 완료)을 확인할 때 쓴다.
 *
 *   R=kr.dowajwo.app/.debug.FakeAiReceiver
 *   adb shell am broadcast -n $R -a fake_ai --ez on true          # 다음 도움부터 AI 연결 안 함
 *   adb shell am broadcast -n $R -a point --ei x 500 --ei y 300 --es label 저장 --es sentence "'저장'을 누르세요."
 *   adb shell am broadcast -n $R -a speech --es text "사진 저장하고 싶어"
 *   adb shell am broadcast -n $R -a done --es sentence "다 됐어요. 잘하셨어요."
 *   adb shell am broadcast -n $R -a unsafe
 */
class FakeAiReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == "fake_ai") {
            HelpSessionService.fakeAiForTest = intent.getBooleanExtra("on", true)
            Log.i(TAG, "fakeAi=${HelpSessionService.fakeAiForTest}")
            return
        }
        val session = HelpSessionService.active
        if (session == null) {
            Log.w(TAG, "도와주는 중이 아님: $action")
            return
        }
        when (action) {
            "point" -> session.onPoint(
                intent.getIntExtra("x", 500),
                intent.getIntExtra("y", 500),
                intent.getStringExtra("label").orEmpty(),
                intent.getStringExtra("sentence").orEmpty(),
            )
            "speech" -> session.onUserSpeech(intent.getStringExtra("text").orEmpty())
            "done" -> session.onDone(intent.getStringExtra("sentence").orEmpty())
            "unsafe" -> session.onUnsafe()
            else -> Log.w(TAG, "모르는 신호: $action")
        }
        Log.i(TAG, "sent $action")
    }

    private companion object { const val TAG = "FakeAi" }
}
