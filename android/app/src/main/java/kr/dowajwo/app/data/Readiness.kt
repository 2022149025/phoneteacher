package kr.dowajwo.app.data

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import kr.dowajwo.app.a11y.GuideAccessibilityService

/**
 * 처음 설치할 때 받아야 하는 허락(PRD 6장 동의).
 * 화면 같이 보기(MediaProjection)는 휴대폰이 매번 묻기 때문에 여기 없다.
 */
enum class Consent { Microphone, ScreenReading, Notifications, QuickTile }

object Readiness {
    private const val PREFS = "readiness"
    private const val KEY_TILE_ASKED = "tile_asked"

    fun isGranted(context: Context, consent: Consent): Boolean = when (consent) {
        Consent.Microphone ->
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        Consent.ScreenReading -> isAccessibilityEnabled(context)
        Consent.Notifications ->
            Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        // 상단 칸은 넣었는지 확인할 방법이 없어서 "한 번 물어봤는지"로 본다.
        Consent.QuickTile -> prefs(context).getBoolean(KEY_TILE_ASKED, false)
    }

    /** 아직 안 끝난 허락 단계. 순서는 화면에 보이는 순서와 같다. */
    fun pending(context: Context): List<Consent> = Consent.entries.filterNot { isGranted(context, it) }

    /** '도와줘'를 시작하는 데 꼭 필요한 것: 마이크와 화면 읽기. */
    fun canStartHelp(context: Context): Boolean =
        isGranted(context, Consent.Microphone) && isGranted(context, Consent.ScreenReading)

    fun markTileAsked(context: Context) {
        prefs(context).edit().putBoolean(KEY_TILE_ASKED, true).apply()
    }

    private fun isAccessibilityEnabled(context: Context): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val ours = ComponentName(context, GuideAccessibilityService::class.java)
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == ours }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
