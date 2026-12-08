package kr.dowajwo.app.session

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.service.quicksettings.TileService
import android.util.Log
import androidx.core.content.IntentCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kr.dowajwo.app.BuildConfig
import kr.dowajwo.app.R
import kr.dowajwo.app.a11y.GuideAccessibilityService
import kr.dowajwo.app.a11y.ScreenSnapshot
import kr.dowajwo.app.ai.LiveHelper
import kr.dowajwo.app.ai.Prompts
import kr.dowajwo.app.capture.ScreenCapturer
import kr.dowajwo.app.data.UsageLog
import kr.dowajwo.app.overlay.TargetResolver
import kr.dowajwo.app.privacy.PrivacyMasker
import kr.dowajwo.app.privacy.SafetyGuard
import kr.dowajwo.app.tile.HelpTileService
import kr.dowajwo.app.ui.MainActivity

/**
 * 도와주는 동안 계속 도는 서비스. PRD 4장 핵심 흐름을 한곳에서 돌린다.
 *
 *   도와줘 → 말로 질문 → AI 화면 판단 → 동그라미 + 음성 → 어르신이 직접 누름 → (반복) → 완료
 *
 * 화면 캡처(F1) → 개인정보 가림 → Gemini Live(F2·F3) → 화면 위 안내(F4).
 * 위험 단계는 AI보다 먼저 기기 안에서 잡아 멈춘다.
 */
class HelpSessionService : Service(), LiveHelper.Listener {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var capturer: ScreenCapturer? = null
    private var masker: PrivacyMasker? = null
    private var live: LiveHelper? = null
    private var a11y: GuideAccessibilityService? = null
    private var timeLimitJob: Job? = null
    private var reconnectJob: Job? = null

    @Volatile private var latestSnapshot: ScreenSnapshot = ScreenSnapshot.EMPTY
    @Volatile private var dangerous = false
    private var finished = false

    // 사용 기록
    private var entry = EntryPoint.Home
    private var startedAtMs = 0L
    private var guideSteps = 0
    private var unverifiedSteps = 0
    private var reconnects = 0

    // 다시 연결할 때 AI에게 이어 줄 내용
    private val question = StringBuilder()
    private var lastGuide: String? = null
    private var lastTapAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            finish(UsageLog.Outcome.Stopped)
            return START_NOT_STICKY
        }
        if (capturer != null) return START_NOT_STICKY // 이미 도와주는 중

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        val data = intent?.let { IntentCompat.getParcelableExtra(it, EXTRA_DATA, Intent::class.java) }
        entry = intent?.getStringExtra(EXTRA_ENTRY)?.let(EntryPoint::valueOf) ?: EntryPoint.Home

        // Android 14+: 화면 캡처를 얻기 전에 먼저 포그라운드로 올라가야 한다.
        goForeground()

        val service = GuideAccessibilityService.instance
        if (data == null || service == null) {
            LocalVoice.say("먼저 준비를 마쳐 주세요.")
            finish(UsageLog.Outcome.Failed)
            return START_NOT_STICKY
        }
        a11y = service
        startedAtMs = System.currentTimeMillis()
        start(service, resultCode, data)
        return START_NOT_STICKY
    }

    private fun start(service: GuideAccessibilityService, resultCode: Int, data: Intent) {
        // 화면 위 표시: 상태가 바뀔 때마다 다시 그린다.
        service.overlay.onStop = { finish(UsageLog.Outcome.Stopped) }
        service.overlay.onAgain = { setState(SessionState.Listening) }
        service.overlay.onDangerAcknowledged = { finish(UsageLog.Outcome.Unsafe) }
        service.onUserAction = { action -> scope.launch { onUserAction(action) } }
        // 접근성 연결이 끊기면 누를 곳을 보여줄 수 없다. 앱을 멈추지 말고 도움을 끝낸다.
        val lostScreenReading = {
            scope.launch {
                if (!finished) {
                    a11y = null
                    LocalVoice.say("화면 읽기가 꺼져서 여기서 멈출게요. 다시 켜고 눌러 주세요.")
                    finish(UsageLog.Outcome.Failed)
                }
            }
            Unit
        }
        service.onDisconnected = lostScreenReading
        service.overlay.onAddFailed = lostScreenReading

        val mpm = getSystemService(MediaProjectionManager::class.java)
        val projection = mpm.getMediaProjection(resultCode, data) ?: run {
            finish(UsageLog.Outcome.Failed)
            return
        }
        val (w, h) = service.screenSize()
        val masker = PrivacyMasker().also { this.masker = it }

        capturer = ScreenCapturer(
            projection = projection,
            screenWidth = w,
            screenHeight = h,
            densityDpi = resources.displayMetrics.densityDpi,
            onFrame = { frame, scale ->
                // 캡처 스레드. 같은 순간의 화면 구조로 위험 판단과 가림을 한다.
                val snap = service.snapshot()
                latestSnapshot = snap
                if (SafetyGuard.isDangerous(snap)) {
                    dangerous = true
                    scope.launch { enterDanger("screen") }
                }
                masker.mask(frame, snap, scale)
            },
            onJpeg = { jpeg -> if (!dangerous) live?.sendFrame(jpeg) },
            // 어르신이 휴대폰 위쪽의 '공유 중지'로 끈 경우
            onProjectionStopped = { scope.launch { finish(UsageLog.Outcome.Stopped) } },
        ).also { it.start() }

        setState(SessionState.Starting)
        // 이 말이 끝난 뒤에 마이크를 연다. 앱 목소리를 어르신 말로 잘못 듣지 않게.
        LocalVoice.say("네, 말씀하세요.") {
            scope.launch {
                if (finished) return@launch
                // 디버그 빌드의 테스트 장치(FakeAiReceiver)가 AI 역할을 대신할 때는 연결하지 않는다.
                if (BuildConfig.DEBUG && fakeAiForTest) setState(SessionState.Listening)
                else connectLive(isReconnect = false)
            }
        }
        active = this

        timeLimitJob = scope.launch {
            delay(BuildConfig.MAX_SESSION_MINUTES * 60_000L)
            LocalVoice.say("오늘은 여기까지 할게요. 필요하시면 다시 눌러 주세요.")
            finish(UsageLog.Outcome.TimeLimit)
        }
    }

    @SuppressLint("MissingPermission") // 시작 전에 Readiness.canStartHelp 로 마이크 허락을 확인했다.
    private suspend fun connectLive(isReconnect: Boolean): Boolean {
        val helper = LiveHelper(scope, this)
        return try {
            Log.i(TAG, "Live connecting (model=${BuildConfig.LIVE_MODEL}, reconnect=$isReconnect)")
            // 연결이 응답 없이 멈추면 '시작 중'에서 영영 안 넘어간다. 시간을 넘기면 실패로 본다.
            withTimeout(CONNECT_TIMEOUT_MS) { helper.connect() }
            Log.i(TAG, "Live connected")
            live = helper
            if (isReconnect) {
                helper.notify(Prompts.resume(question.toString(), lastGuide))
                setState(SessionState.Thinking)
            } else {
                setState(SessionState.Listening)
            }
            true
        } catch (e: kotlinx.coroutines.CancellationException) {
            // 위험 멈춤·끝내기로 취소된 것. 실패가 아니므로 다시 연결하지 않는다.
            helper.close()
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Live connect failed", e)
            helper.close()
            if (!isReconnect) reconnect()
            false
        }
    }

    // ---------------------------------------------------------------- AI가 알려 오는 것 (LiveHelper.Listener)

    override fun onPoint(x: Int, y: Int, label: String, sentence: String) {
        scope.launch {
            if (dangerous || finished) return@launch
            val service = a11y ?: return@launch
            val (w, h) = service.screenSize()
            val snap = service.snapshot()
            if (SafetyGuard.isDangerous(snap)) { enterDanger("screen at point"); return@launch }
            val resolved = TargetResolver.resolve(x, y, label, snap, w, h)
            guideSteps++
            if (!resolved.verified) unverifiedSteps++
            lastGuide = sentence
            setState(SessionState.Guiding(sentence.ifBlank { "동그라미 친 곳을 눌러 보세요." }), resolved.rect)
        }
    }

    override fun onDone(sentence: String) {
        scope.launch {
            if (dangerous || finished) return@launch
            setState(SessionState.Done(sentence))
            question.clear()
            lastGuide = null
        }
    }

    override fun onUnsafe() {
        scope.launch { enterDanger("ai") }
    }

    override fun onUserSpeech(text: String) {
        scope.launch {
            val state = HelpSession.state.value
            if (state == SessionState.Listening || state is SessionState.Done) {
                question.clear()
                setState(SessionState.Thinking)
            }
            if (question.length < 300) question.append(text)
        }
    }

    override fun onDisconnected(error: Throwable?) {
        Log.w(TAG, "Live disconnected", error)
        scope.launch { reconnect() }
    }

    // ---------------------------------------------------------------- 어르신이 누름

    private fun onUserAction(action: GuideAccessibilityService.UserAction) {
        if (HelpSession.state.value !is SessionState.Guiding) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastTapAt < TAP_DEBOUNCE_MS) return
        lastTapAt = now
        // 눌렀으면 동그라미를 지우고, 새 화면을 먼저 보낸 뒤 다음 단계를 묻는다.
        setState(SessionState.Thinking)
        capturer?.captureSoon(500)
        scope.launch {
            delay(900)
            if (!dangerous && !finished) live?.notify(Prompts.USER_TAPPED)
        }
    }

    // ---------------------------------------------------------------- 위험 · 연결 끊김 · 끝내기

    /** PRD 6장 안전: 송금·결제·개인정보 입력 단계에서는 안내하지 않는다. AI 연결도 닫는다. */
    private fun enterDanger(reason: String) {
        if (finished || HelpSession.state.value == SessionState.Danger) return
        Log.i(TAG, "danger: $reason")
        dangerous = true
        capturer?.setPaused(true)
        // 취소가 그 자리에서 바로 돌 수 있다(Main.immediate). 그 사이 끝났으면 멈춤 화면을 그리지 않는다.
        reconnectJob?.cancel()
        if (finished) return
        setState(SessionState.Danger)
        val helper = live
        live = null
        scope.launch { helper?.close() }
        LocalVoice.say("여기서 멈추세요. 이 단계는 가족이나 은행에 확인하세요.")
    }

    /** PRD 6장 통신: 끊기면 음성으로 알리고 저절로 다시 연결한다. */
    private fun reconnect() {
        if (finished || dangerous || reconnectJob?.isActive == true) return
        reconnectJob = scope.launch {
            setState(SessionState.Reconnecting)
            LocalVoice.say("다시 연결하고 있어요.")
            val old = live
            live = null
            old?.close()
            for (wait in RECONNECT_WAITS_MS) {
                delay(wait)
                if (finished || dangerous) return@launch
                reconnects++
                if (connectLive(isReconnect = true)) return@launch
            }
            if (finished || dangerous) return@launch
            LocalVoice.say("연결이 잘 안 돼요. 조금 있다가 다시 눌러 주세요.")
            finish(UsageLog.Outcome.Failed)
        }
    }

    private fun finish(outcome: UsageLog.Outcome) {
        if (finished) return
        finished = true
        if (active === this) active = null
        timeLimitJob?.cancel()
        reconnectJob?.cancel()

        capturer?.stop(); capturer = null
        masker?.close(); masker = null
        a11y?.onUserAction = null
        a11y?.onDisconnected = null
        a11y?.overlay?.onAddFailed = null
        a11y?.overlay?.clearAll()
        val helper = live
        live = null
        HelpSession.set(SessionState.Idle)
        refreshTile()

        if (startedAtMs > 0) {
            val record = UsageLog.Record(
                entry = entry.name,
                startedAtMs = startedAtMs,
                endedAtMs = System.currentTimeMillis(),
                outcome = outcome,
                guideSteps = guideSteps,
                unverifiedSteps = unverifiedSteps,
                reconnects = reconnects,
            )
            LogScope.launch { UsageLog.write(record) }
        }
        LogScope.launch { helper?.close() }

        scope.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        finish(UsageLog.Outcome.Stopped)
        super.onDestroy()
    }

    // ---------------------------------------------------------------- 도우미

    private fun setState(next: SessionState, target: android.graphics.RectF? = null) {
        Log.d(TAG, "state -> ${next::class.simpleName}")
        HelpSession.set(next)
        a11y?.overlay?.render(next, target)
        refreshTile()
    }

    private fun refreshTile() {
        TileService.requestListeningState(this, ComponentName(this, HelpTileService::class.java))
    }

    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW)
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification: Notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_help_bubble)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        when {
            Build.VERSION.SDK_INT >= 30 -> startForeground(
                NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
            )
            Build.VERSION.SDK_INT >= 29 -> startForeground(
                NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
            )
            else -> startForeground(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val ACTION_STOP = "kr.dowajwo.app.STOP"
        private const val EXTRA_RESULT_CODE = "result_code"
        private const val EXTRA_DATA = "data"
        private const val EXTRA_ENTRY = "entry"
        private const val CHANNEL = "helping"
        private const val NOTIFICATION_ID = 1
        private const val TAP_DEBOUNCE_MS = 1500L
        private const val CONNECT_TIMEOUT_MS = 15_000L
        private const val TAG = "Dowajwo/Session"
        private val RECONNECT_WAITS_MS = listOf(1_000L, 3_000L, 6_000L)

        /** 지금 도와주고 있는 서비스. 디버그 테스트 장치가 AI 응답을 흉내 낼 때 쓴다. */
        @Volatile internal var active: HelpSessionService? = null
            private set

        /** 디버그 빌드 전용: true 면 Gemini 에 연결하지 않고 테스트 장치의 신호만 받는다. */
        @Volatile internal var fakeAiForTest = false

        /** 서비스가 끝난 뒤에도 기록을 마저 보내기 위한 범위. */
        private val LogScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun start(context: Context, resultCode: Int, data: Intent, entry: EntryPoint) {
            val intent = Intent(context, HelpSessionService::class.java)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_DATA, data)
                .putExtra(EXTRA_ENTRY, entry.name)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            context.startService(Intent(context, HelpSessionService::class.java).setAction(ACTION_STOP))
        }
    }
}
