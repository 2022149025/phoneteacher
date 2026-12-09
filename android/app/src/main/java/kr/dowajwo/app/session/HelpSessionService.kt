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
import kr.dowajwo.app.ai.DoneCheck
import kr.dowajwo.app.ai.LiveHelper
import kr.dowajwo.app.ai.Prompts
import kr.dowajwo.app.capture.ScreenCapturer
import kr.dowajwo.app.data.UsageLog
import kr.dowajwo.app.overlay.TargetResolver
import kr.dowajwo.app.privacy.PrivacyMasker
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
    private var thinkingJob: Job? = null
    private val doneRejections = java.util.concurrent.atomic.AtomicInteger(0)
    @Volatile private var userConfirmed = false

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
                // 캡처 스레드. 같은 순간의 화면 구조로 개인정보 칸을 가린다.
                val snap = service.snapshot()
                latestSnapshot = snap
                masker.mask(frame, snap, scale)
            },
            onJpeg = { jpeg ->
                live?.sendFrame(jpeg)
                if (BuildConfig.DEBUG) keepDebugFrame(jpeg)
            },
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
            if (finished) return@launch
            val service = a11y ?: return@launch
            val (w, h) = service.screenSize()
            val snap = service.snapshot()
            val resolved = TargetResolver.resolve(x, y, label, snap, w, h)
            // AI가 폰선생의 '그만' 단추를 누르라고 하면 도움이 끝나 버린다. 그리지 않고 다시 묻는다.
            val stop = service.overlay.stopButtonRect()
            val pointsAtStop = label.contains("그만") ||
                (stop != null && stop.contains(resolved.rect.centerX(), resolved.rect.centerY()))
            if (pointsAtStop) {
                Log.w(TAG, "AI pointed at the stop button; asking again")
                live?.notify(Prompts.stopButtonPointed())
                return@launch
            }
            // AI가 말한 글자가 지금 화면에 없다: 지난 화면을 보고 말했거나 지어낸 것. 띄우지 않고 다시 묻는다.
            if (resolved.labelMissing) {
                Log.w(TAG, "label '$label' not on screen; asking again")
                capturer?.captureSoon(0)
                live?.notify(Prompts.labelNotOnScreen(label, question.toString()))
                return@launch
            }
            if (BuildConfig.DEBUG) Log.d(TAG, "circle at ${resolved.rect} verified=${resolved.verified}")
            guideSteps++
            if (!resolved.verified) unverifiedSteps++
            lastGuide = sentence
            setState(SessionState.Guiding(sentence.ifBlank { "동그라미 친 곳을 눌러 보세요." }), resolved.rect)
        }
    }

    override fun onDone(sentence: String, evidence: String): String? {
        if (finished) return null
        // AI가 든 근거 글자가 화면이나 최근 알림에 없으면 받아들이지 않는다.
        // 근거가 없어도 어르신이 "됐어", "네" 하고 직접 확인해 주셨으면 받아들인다(화면 글자를 못 읽는 앱 대비).
        // (예전에는 두 번 돌려보낸 뒤 그냥 받아들였더니, 톡서랍에 올린 것을 사진 저장으로 끝내 버렸다.)
        val service = a11y
        val screen = service?.snapshot()?.allText.orEmpty()
        val toasts = service?.recentToastText().orEmpty()
        val backed = DoneCheck.isBacked(evidence, screen, toasts)
        if (!backed && !userConfirmed) {
            val n = doneRejections.incrementAndGet()
            Log.i(TAG, "task_done rejected #$n (evidence='$evidence')")
            return if (n <= MAX_DONE_REJECTIONS) {
                "화면에서 '$evidence' 글자를 찾지 못했어요. 아직 끝나지 않았을 수 있어요. " +
                    "마무리하지 말고, 가장 최근 화면을 보고 다음에 누를 곳을 point_at 으로 안내하세요."
            } else {
                "화면에서 끝났다는 표시를 찾지 못했어요. 마무리하지 말고, 어르신께 " +
                    "\"원하시던 대로 됐는지 화면을 보시고 말씀해 주세요\"라고 짧게 여쭤보세요. " +
                    "어르신이 됐다고 하시면 그때 task_done 을 다시 부르세요."
            }
        }
        doneRejections.set(0)
        userConfirmed = false
        acceptDone(sentence)
        return null
    }

    /**
     * 디버그 빌드에서만: AI에게 보낸 화면(가림 처리 뒤) 최근 8장을 앱 전용 폴더에 남긴다.
     * 안내가 이상할 때 AI가 실제로 무엇을 봤는지 확인하는 용도. 출시 빌드에는 없다.
     */
    private fun keepDebugFrame(jpeg: ByteArray) {
        try {
            val dir = java.io.File(cacheDir, "frames").apply { mkdirs() }
            val n = debugFrameCount++ % 8
            java.io.File(dir, "frame_$n.jpg").writeBytes(jpeg)
        } catch (_: Exception) {
        }
    }
    private var debugFrameCount = 0

    /** FakeAiReceiver(디버그) 와 [onDone] 이 쓴다. */
    fun acceptDone(sentence: String) {
        scope.launch {
            if (finished) return@launch
            setState(SessionState.Done(sentence))
            question.clear()
            lastGuide = null
        }
    }

    override fun onUserSpeech(text: String) {
        scope.launch {
            val state = HelpSession.state.value
            if (state == SessionState.Listening || state is SessionState.Done) {
                question.clear()
                doneRejections.set(0); userConfirmed = false
                setState(SessionState.Thinking)
            }
            if (question.length < 300) question.append(text)
            // 다 됐는지 여쭌 뒤 어르신이 "네, 됐어" 하고 확인해 주신 경우.
            if (doneRejections.get() > MAX_DONE_REJECTIONS && AFFIRM.containsMatchIn(text)) userConfirmed = true
        }
    }

    override fun onDisconnected(error: Throwable?) {
        Log.w(TAG, "Live disconnected", error)
        scope.launch { reconnect() }
    }

    // ---------------------------------------------------------------- 어르신이 누름

    /**
     * 어르신이 누르거나 화면이 바뀌면 AI에게 알린다. AI는 새 그림만으로는 말을 시작하지 않으므로,
     * 알리지 않으면 화면이 바뀌어도 다음 안내가 오지 않는다.
     * 안내 중(Guiding)뿐 아니라 AI가 아직 안내하지 않은 생각 중(Thinking)에도 알린다.
     */
    private fun onUserAction(action: GuideAccessibilityService.UserAction) {
        val state = HelpSession.state.value
        if (state !is SessionState.Guiding && state != SessionState.Thinking) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastTapAt < TAP_DEBOUNCE_MS) return
        lastTapAt = now
        Log.d(TAG, "user action: $action in ${state::class.simpleName}")
        // 동그라미를 지우고, 새 화면을 먼저 보낸 뒤 다음 단계를 묻는다.
        setState(SessionState.Thinking)
        capturer?.captureSoon(SETTLE_CAPTURE_MS)
        val goal = question.toString()
        scope.launch {
            delay(SETTLE_NOTIFY_MS)
            if (finished) return@launch
            live?.notify(
                when (action) {
                    GuideAccessibilityService.UserAction.Clicked -> Prompts.tapped(goal)
                    GuideAccessibilityService.UserAction.ScreenChanged -> Prompts.screenChanged(goal)
                }
            )
        }
    }

    /**
     * 생각 중이 길어지면(AI가 말만 하고 누를 곳을 안 알려 줬거나 알림을 놓친 경우) 한 번 더 묻는다.
     * 두 번 물어도 답이 없으면 다시 듣는 상태로 돌아간다.
     */
    private fun watchThinking() {
        thinkingJob?.cancel()
        thinkingJob = scope.launch {
            repeat(THINKING_NUDGES) {
                delay(THINKING_TIMEOUT_MS)
                if (finished || HelpSession.state.value != SessionState.Thinking) return@launch
                Log.i(TAG, "no guidance for ${THINKING_TIMEOUT_MS / 1000}s, asking again")
                capturer?.captureSoon(0)
                delay(500)
                live?.notify(Prompts.nudge(question.toString()))
            }
            delay(THINKING_TIMEOUT_MS)
            if (!finished && HelpSession.state.value == SessionState.Thinking) {
                setState(SessionState.Listening)
            }
        }
    }

    // ---------------------------------------------------------------- 연결 끊김 · 끝내기

    /** PRD 6장 통신: 끊기면 음성으로 알리고 저절로 다시 연결한다. */
    private fun reconnect() {
        if (finished || reconnectJob?.isActive == true) return
        reconnectJob = scope.launch {
            setState(SessionState.Reconnecting)
            LocalVoice.say("다시 연결하고 있어요.")
            val old = live
            live = null
            old?.close()
            for (wait in RECONNECT_WAITS_MS) {
                delay(wait)
                if (finished) return@launch
                reconnects++
                if (connectLive(isReconnect = true)) return@launch
            }
            if (finished) return@launch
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
        if (next == SessionState.Thinking) watchThinking() else thinkingJob?.cancel()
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

        /** 생각 중이 이만큼 이어지면 AI에게 다시 묻는다. 어르신이 길게 말하는 동안 끼어들지 않게 넉넉히. */
        private const val THINKING_TIMEOUT_MS = 12_000L
        private const val THINKING_NUDGES = 2
        private const val MAX_DONE_REJECTIONS = 2
        /** 어르신이 "됐다"고 확인해 주시는 말. */
        private val AFFIRM = Regex("네|응|예|됐|되었|그래|맞아|맞어|저장했")

        /** 누른 뒤 화면이 다 바뀔 때까지 기다렸다 찍는다(사진 열기 같은 움직임이 0.5초쯤 걸린다). */
        private const val SETTLE_CAPTURE_MS = 800L
        /** 새 화면이 AI에게 간 뒤에 알린다. */
        private const val SETTLE_NOTIFY_MS = 1_400L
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
