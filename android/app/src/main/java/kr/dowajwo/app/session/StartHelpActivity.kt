package kr.dowajwo.app.session

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import kr.dowajwo.app.data.Readiness
import kr.dowajwo.app.ui.MainActivity

/**
 * 보이지 않는 투명 화면. 홈의 '도와줘' 단추와 상단 '폰선생' 칸이 모두 여기로 온다.
 * 휴대폰의 "화면 같이 보기" 허락 창을 띄우고, 허락을 받으면 도움 서비스를 켠 뒤 바로 닫힌다.
 * 닫히면 막혀 있던 앱 화면이 그대로 다시 보인다.
 */
class StartHelpActivity : Activity() {

    private lateinit var entry: EntryPoint

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        entry = EntryPoint.valueOf(intent.getStringExtra(EXTRA_ENTRY) ?: EntryPoint.Home.name)

        if (HelpSession.state.value.isActive) {
            LocalVoice.say("지금 도와드리고 있어요.")
            finish()
            return
        }
        if (!Readiness.canStartHelp(this)) {
            LocalVoice.say("먼저 준비를 마쳐 주세요.")
            startActivity(
                Intent(this, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_NEED_SETUP, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            finish()
            return
        }

        HelpSession.set(SessionState.Starting)
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val request = if (Build.VERSION.SDK_INT >= 34) {
            // 앱 하나가 아니라 화면 전체를 봐야 막힌 곳을 알 수 있다.
            mpm.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else {
            mpm.createScreenCaptureIntent()
        }
        // design-policy 8-1장: 휴대폰이 띄우는 창이라 동그라미를 그릴 수 없어서 말로 안내한다.
        LocalVoice.say("화면에 뜨는 작은 창에서 오른쪽 아래 파란 단추를 눌러 주세요.") // 픽셀은 '시작', 삼성은 '화면 공유'
        @Suppress("DEPRECATION")
        startActivityForResult(request, REQUEST_PROJECTION)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_PROJECTION) return
        if (resultCode == RESULT_OK && data != null) {
            HelpSessionService.start(this, resultCode, data, entry)
        } else {
            HelpSession.set(SessionState.Idle)
            LocalVoice.say("괜찮아요. 필요하시면 다시 눌러 주세요.")
        }
        finish()
    }

    companion object {
        private const val REQUEST_PROJECTION = 1
        private const val EXTRA_ENTRY = "entry"

        fun intent(context: Context, entry: EntryPoint): Intent =
            Intent(context, StartHelpActivity::class.java)
                .putExtra(EXTRA_ENTRY, entry.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
