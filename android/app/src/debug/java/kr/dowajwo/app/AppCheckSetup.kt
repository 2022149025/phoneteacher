package kr.dowajwo.app

import com.google.firebase.Firebase
import com.google.firebase.appcheck.appCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory

/** 디버그 빌드: 로그에 찍히는 디버그 토큰을 Firebase 콘솔 App Check 에 등록해야 한다. */
internal fun installAppCheck() {
    Firebase.appCheck.installAppCheckProviderFactory(DebugAppCheckProviderFactory.getInstance())
}
