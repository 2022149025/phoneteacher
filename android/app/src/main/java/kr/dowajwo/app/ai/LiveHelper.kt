package kr.dowajwo.app.ai

import android.Manifest
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import androidx.annotation.RequiresPermission
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AudioTranscriptionConfig
import com.google.firebase.ai.type.FunctionCallPart
import com.google.firebase.ai.type.FunctionDeclaration
import com.google.firebase.ai.type.FunctionResponsePart
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.InlineData
import com.google.firebase.ai.type.LiveSession
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.Transcription
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.liveAudioConversationConfig
import com.google.firebase.ai.type.liveGenerationConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kr.dowajwo.app.BuildConfig

/**
 * F2 멀티모달 AI 판단 + F3 음성 대화.
 * Firebase AI Logic 을 거쳐 Gemini Live API 와 이어진다 (API 키는 앱에 없다).
 *
 * - 마이크와 스피커는 SDK 의 startAudioConversation 이 맡는다. AI가 말하는 동안에는 마이크를 쉰다
 *   (스피커 소리가 마이크로 다시 들어가 AI가 자기 말에 끊기고 같은 말을 되풀이했다).
 * - 화면은 [sendFrame] 으로 1초에 한 장 보낸다.
 * - AI가 누를 곳을 정하면 함수 호출(point_at 등)로 알려 온다.
 */
@OptIn(PublicPreviewAPI::class)
class LiveHelper(
    private val scope: CoroutineScope,
    private val listener: Listener,
) {
    interface Listener {
        /** x, y 는 0~1000 (화면 그림 기준). label 은 화면에 쓰인 글자(없으면 빈칸). */
        fun onPoint(x: Int, y: Int, label: String, sentence: String)
        /**
         * AI가 다 됐다고 했다. [evidence] 는 그 근거로 AI가 든 화면 글자.
         * 받아들이면 null, 아니면 AI에게 돌려줄 까닭을 돌려준다. SDK 스레드에서 불린다.
         */
        fun onDone(sentence: String, evidence: String): String?
        /** 어르신이 말한 내용(받아쓰기). */
        fun onUserSpeech(text: String)
        /** 연결이 끊겼다. */
        fun onDisconnected(error: Throwable?)
    }

    private var session: LiveSession? = null
    private val frames = Channel<ByteArray>(Channel.CONFLATED)
    private var frameJob: Job? = null
    private var audioJob: Job? = null

    private val model by lazy {
        Firebase.ai(backend = GenerativeBackend.googleAI()).liveModel(
            modelName = BuildConfig.LIVE_MODEL,
            generationConfig = liveGenerationConfig {
                responseModality = ResponseModality.AUDIO
                speechConfig = SpeechConfig(voice = Voice(VOICE))
                inputAudioTranscription = AudioTranscriptionConfig()
            },
            tools = listOf(Tool.functionDeclarations(TOOLS)),
            systemInstruction = content { text(Prompts.SYSTEM) },
        )
    }

    /** 연결만 기다린다. 음성 대화는 따로 띄운다 (대화가 이어지는 동안 돌아오지 않을 수 있다). */
    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    @android.annotation.SuppressLint("MissingPermission") // 이 함수의 @RequiresPermission 으로 호출하는 쪽이 확인한다.
    suspend fun connect() {
        val s = model.connect()
        Log.i(TAG, "socket open, starting audio")
        session = s
        audioJob = scope.launch {
            try {
                s.startAudioConversation(
                    liveAudioConversationConfig {
                        functionCallHandler = ::handleCall
                        transcriptHandler = ::handleTranscript
                        goAwayHandler = { listener.onDisconnected(null) } // 서버가 곧 끊겠다고 알림 → 다시 연결
                        // 끼어들기를 켜면 휴대폰 스피커 소리가 마이크로 들어가 AI가 자기 말을 "어르신 말"로 듣고
                        // 스스로 멈춘 뒤 같은 문장을 다시 시작한다(실제 휴대폰에서 확인). 끄면 SDK 가 AI가 말하는
                        // 동안 녹음을 쉰다. 말 도중에 멈추고 싶으면 화면의 '그만' 단추를 쓴다.
                        enableInterruptions = false
                        // SDK 기본 재생 버퍼는 기기 최소값(수십 ms)이라, 화면 캡처·글자 인식으로
                        // 재생 스레드가 잠깐만 밀려도 소리가 끊긴다. 0.25초로 늘린다.
                        // 너무 키우면 SDK 가 녹음을 다시 켠 뒤에도 남은 소리가 나와 마이크로 들어간다.
                        initializationHandler = { _, track ->
                            val min = AudioTrack.getMinBufferSize(
                                OUTPUT_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
                            )
                            track.setBufferSizeInBytes(maxOf(min, PLAYBACK_BUFFER_BYTES))
                        }
                    },
                )
                Log.i(TAG, "audio conversation started")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "audio conversation failed", e)
                listener.onDisconnected(e)
            }
        }
        frameJob = scope.launch {
            for (jpeg in frames) {
                val current = session ?: break
                if (current.isClosed()) {
                    listener.onDisconnected(null)
                    break
                }
                try {
                    current.sendVideoRealtime(InlineData(jpeg, "image/jpeg"))
                } catch (e: Exception) {
                    listener.onDisconnected(e)
                    break
                }
            }
        }
    }

    /** 가장 최근 화면만 보낸다 (밀린 화면은 버림). */
    fun sendFrame(jpeg: ByteArray) {
        frames.trySend(jpeg)
    }

    /** 어르신 목소리가 아닌, 앱이 AI에게 알리는 말. */
    fun notify(text: String) {
        val s = session ?: return
        scope.launch {
            try { s.sendTextRealtime(text) } catch (e: Exception) { listener.onDisconnected(e) }
        }
    }

    /** 마이크·스피커를 끄고 연결을 닫는다. */
    suspend fun close() {
        frameJob?.cancel()
        frameJob = null
        audioJob?.cancel()
        audioJob = null
        val s = session ?: return
        session = null
        try {
            s.stopAudioConversation()
            s.close()
        } catch (_: Exception) {
        }
    }

    private fun handleCall(call: FunctionCallPart): FunctionResponsePart {
        fun str(key: String) = call.args[key]?.jsonPrimitive?.contentOrNull.orEmpty()
        fun int(key: String) = call.args[key]?.jsonPrimitive?.intOrNull ?: 500
        // 디버그 빌드에서만: AI가 무엇을 가리키고 무엇을 끝났다고 했는지 남긴다(안내가 이상할 때 원인 찾기).
        if (BuildConfig.DEBUG) Log.d(TAG, "call ${call.name} ${call.args}")
        var rejection: String? = null
        when (call.name) {
            FN_POINT -> listener.onPoint(int("x").coerceIn(0, 1000), int("y").coerceIn(0, 1000), str("label"), str("sentence"))
            FN_DONE -> rejection = listener.onDone(str("sentence"), str("evidence"))
        }
        val result = buildMap<String, kotlinx.serialization.json.JsonElement> {
            put("ok", JsonPrimitive(rejection == null))
            if (rejection != null) put("reason", JsonPrimitive(rejection))
        }
        return FunctionResponsePart(call.name, JsonObject(result), call.id)
    }

    private fun handleTranscript(input: Transcription?, output: Transcription?) {
        input?.text?.takeIf { it.isNotBlank() }?.let {
            // 디버그 빌드에서만: AI 목소리가 마이크로 다시 들어가 스스로 끊기는지 확인용.
            if (BuildConfig.DEBUG) Log.d(TAG, "heard: $it")
            listener.onUserSpeech(it)
        }
        if (BuildConfig.DEBUG) output?.text?.takeIf { it.isNotBlank() }?.let { Log.d(TAG, "said: $it") }
    }

    companion object {
        /** 차분한 여성 목소리. 현장 조사에서 어르신 반응을 보고 바꾼다. */
        private const val VOICE = "Kore"
        private const val TAG = "Dowajwo/Live"

        /** Gemini Live 음성 출력: 24kHz, 16비트, 모노. */
        private const val OUTPUT_RATE = 24_000
        private const val PLAYBACK_BUFFER_BYTES = OUTPUT_RATE * 2 / 4 // 0.25초

        private const val FN_POINT = "point_at"
        private const val FN_DONE = "task_done"

        private val TOOLS = listOf(
            FunctionDeclaration(
                name = FN_POINT,
                description = "어르신이 다음에 누를 곳 한 곳에 동그라미를 그린다. 말로 안내하기 전에 부른다.",
                parameters = mapOf(
                    "x" to Schema.integer("누를 곳 가운데의 가로 위치. 그림 왼쪽 0 ~ 오른쪽 1000."),
                    "y" to Schema.integer("누를 곳 가운데의 세로 위치. 그림 위쪽 0 ~ 아래쪽 1000."),
                    "label" to Schema.string("누를 곳에 쓰인 글자 그대로. 글자가 없으면 빈 문자열."),
                    "sentence" to Schema.string("소리 내어 말할 안내 문장과 똑같은 문장."),
                ),
            ),
            FunctionDeclaration(
                name = FN_DONE,
                description = "어르신이 원하던 일이 끝났다는 표시가 화면에 보일 때 부른다. " +
                    "마무리 문장은 결과가 ok 일 때만 말한다. ok 가 false 면 마무리하지 말고 reason 을 보고 다음 단계를 안내한다.",
                parameters = mapOf(
                    "evidence" to Schema.string("일이 끝났다고 보여 주는, 화면이나 잠깐 뜬 알림에 쓰인 글자 그대로. 예: 사진이 저장되었습니다"),
                    "sentence" to Schema.string("마무리 문장. 예: 다 됐어요. 잘하셨어요."),
                ),
            ),
        )
    }
}
