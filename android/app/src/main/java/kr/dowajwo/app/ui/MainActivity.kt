package kr.dowajwo.app.ui

import android.Manifest
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kr.dowajwo.app.R
import kr.dowajwo.app.data.Consent
import kr.dowajwo.app.data.Readiness
import kr.dowajwo.app.session.EntryPoint
import kr.dowajwo.app.session.HelpSession
import kr.dowajwo.app.session.HelpSessionService
import kr.dowajwo.app.session.LocalVoice
import kr.dowajwo.app.session.StartHelpActivity
import kr.dowajwo.app.tile.HelpTileService
import kr.dowajwo.app.ui.theme.DowajwoTheme

class MainActivity : ComponentActivity() {

    /** 화면에 돌아올 때마다 허락 상태를 다시 읽게 하는 신호. */
    private var refresh by mutableIntStateOf(0)
    /** 허락 단계에서 '나중에 할게요'를 누른 단계들 (이번 실행 동안만). */
    private var skipped by mutableStateOf(setOf<Consent>())
    /** 홈 화면에서 '도와줘'를 눌렀는데 준비가 덜 된 경우, 허락 단계를 다시 보여준다. */
    private var forceOnboarding by mutableStateOf(false)

    private val askPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        refresh++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.getBooleanExtra(EXTRA_NEED_SETUP, false)) forceOnboarding = true

        setContent {
            DowajwoTheme {
                val state by HelpSession.state.collectAsStateWithLifecycle()
                // 이 화면의 '도와줘'로 시작했으면, 도움이 시작되는 순간 폰선생 화면을 비켜 준다.
                // 그대로 두면 AI가 폰선생 화면('그만할래요' 단추)을 보고 그걸 누르라고 안내한다.
                // 비켜 주면 원래 보던 화면(보통 홈 화면)이 나와서 AI가 거기서부터 안내한다.
                LaunchedEffect(state.isActive) {
                    if (state.isActive && helpStartedHere) {
                        helpStartedHere = false
                        moveTaskToBack(true)
                    }
                }
                // refresh 를 읽어서, 값이 바뀔 때마다 허락 상태를 다시 계산한다.
                val all = refresh.let { Readiness.pending(this@MainActivity) }
                val pending = if (forceOnboarding) all else all.filterNot { it in skipped }
                val firstRun = !Readiness.isGranted(this, Consent.QuickTile)

                if (pending.isNotEmpty() && (firstRun || forceOnboarding)) {
                    val step = pending.first()
                    val total = Consent.entries.size
                    val index = Consent.entries.indexOf(step) + 1
                    ConsentScreen(
                        step = step,
                        index = index,
                        total = total,
                        onAllow = { allow(step) },
                        onLater = {
                            skipped = skipped + step
                            forceOnboarding = false
                            if (step == Consent.QuickTile) Readiness.markTileAsked(this)
                            refresh++
                        },
                    )
                } else {
                    HomeScreen(
                        state = state,
                        onHelp = { startHelp() },
                        onStop = { HelpSessionService.stop(this) },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_NEED_SETUP, false)) {
            skipped = emptySet()
            forceOnboarding = true
        }
    }

    override fun onResume() {
        super.onResume()
        refresh++
    }

    override fun onPause() {
        super.onPause()
        LocalVoice.stop()
    }

    private fun startHelp() {
        if (!Readiness.canStartHelp(this)) {
            skipped = emptySet()
            forceOnboarding = true
            LocalVoice.say("먼저 준비를 마쳐 주세요.")
            return
        }
        helpStartedHere = true
        startActivity(StartHelpActivity.intent(this, EntryPoint.Home))
    }

    /** 이 화면의 '도와줘'로 도움을 시작했는지. 허락 창에서 취소하면 다음 시작 때 다시 정해진다. */
    private var helpStartedHere = false

    private fun allow(step: Consent) {
        when (step) {
            Consent.Microphone -> askPermission.launch(Manifest.permission.RECORD_AUDIO)
            Consent.Notifications -> if (Build.VERSION.SDK_INT >= 33) {
                askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            Consent.ScreenReading -> {
                LocalVoice.say("다음 화면에서 '폰선생'을 찾아 눌러 켜 주세요.")
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            Consent.QuickTile -> requestTile()
        }
    }

    /** design-policy 8-1장: 상단 빠른 설정 판에 '폰선생' 칸 넣기. */
    private fun requestTile() {
        Readiness.markTileAsked(this)
        if (Build.VERSION.SDK_INT >= 33) {
            val sbm = getSystemService(StatusBarManager::class.java)
            sbm.requestAddTileService(
                ComponentName(this, HelpTileService::class.java),
                getString(R.string.tile_label),
                Icon.createWithResource(this, R.drawable.ic_help_bubble),
                mainExecutor,
            ) { refresh++ }
        } else {
            // Android 12 이하는 앱이 칸을 넣을 수 없다. 설치 방문 때 팀이 직접 넣어 드린다.
            refresh++
        }
    }

    companion object {
        const val EXTRA_NEED_SETUP = "need_setup"
    }
}
