package kr.dowajwo.app

import android.app.Application
import kr.dowajwo.app.session.LocalVoice

class DowajwoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // PRD 6장 보안: API 키를 앱에 넣지 않고, App Check 로 정상 앱의 요청만 받는다.
        installAppCheck()
        LocalVoice.init(this)
    }
}
