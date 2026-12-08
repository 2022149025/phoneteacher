package kr.dowajwo.app.ai

import android.Manifest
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
 * - 마이크와 스피커는 SDK 의 startAudioConversation 이 맡는다. 말하는 도중 끼어들기를 켠다.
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
        fun onDone(sentence: String)
        fun onUnsafe()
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
                    functionCallHandler = ::handleCall,
                    transcriptHandler = ::handleTranscript,
                    goAwayHandler = { listener.onDisconnected(null) }, // 서버가 곧 끊겠다고 알림 → 다시 연결
                    enableInterruptions = true,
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
        when (call.name) {
            FN_POINT -> listener.onPoint(int("x").coerceIn(0, 1000), int("y").coerceIn(0, 1000), str("label"), str("sentence"))
            FN_DONE -> listener.onDone(str("sentence"))
            FN_UNSAFE -> listener.onUnsafe()
        }
        return FunctionResponsePart(call.name, JsonObject(mapOf("ok" to JsonPrimitive(true))), call.id)
    }

    private fun handleTranscript(input: Transcription?, output: Transcription?) {
        input?.text?.takeIf { it.isNotBlank() }?.let(listener::onUserSpeech)
    }

    companion object {
        /** 차분한 여성 목소리. 현장 조사에서 어르신 반응을 보고 바꾼다. */
        private const val VOICE = "Kore"
        private const val TAG = "Dowajwo/Live"

        private const val FN_POINT = "point_at"
        private const val FN_DONE = "task_done"
        private const val FN_UNSAFE = "unsafe_step"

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
                description = "어르신이 원하던 일이 끝났을 때 부른다.",
                parameters = mapOf(
                    "sentence" to Schema.string("마무리 문장. 예: 다 됐어요. 잘하셨어요."),
                ),
            ),
            FunctionDeclaration(
                name = FN_UNSAFE,
                description = "송금·결제·비밀번호 등 개인정보 입력 단계라서 안내를 멈춰야 할 때 부른다.",
                parameters = mapOf(
                    "reason" to Schema.string("멈추는 까닭을 짧게."),
                ),
            ),
        )
    }
}
