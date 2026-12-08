package kr.dowajwo.app.session

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 기기 안에서 바로 말하는 목소리. AI 연결 없이도 해야 하는 말에 쓴다:
 * "네, 말씀하세요", "다시 연결하고 있어요", "여기서 멈추세요", 허락 받기 화면 읽기.
 * design-policy 6장: 보통의 0.85배 빠르기.
 */
object LocalVoice {
    private const val TAG = "Dowajwo/Voice"

    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: String? = null
    private val main = Handler(Looper.getMainLooper())

    fun init(context: Context) {
        if (tts != null) return
        tts = TextToSpeech(context.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            Log.i(TAG, "TTS init status=$status")
            if (ready) {
                tts?.language = Locale.KOREAN
                tts?.setSpeechRate(0.85f)
                pending?.let { say(it) }
                pending = null
            }
        }
    }

    /**
     * 하던 말을 끊고 새로 말한다. [onDone] 은 말이 끝나거나, 끊기거나, 실패해도 꼭 한 번 불린다.
     * 휴대폰에 따라 끝났다는 알림이 오지 않는 경우가 있어, 넉넉한 시간이 지나면 끝난 것으로 본다.
     */
    fun say(text: String, onDone: (() -> Unit)? = null) {
        val engine = tts
        if (engine == null || !ready) {
            pending = text
            onDone?.invoke()
            return
        }
        val id = "say-${System.nanoTime()}"
        if (onDone != null) {
            val called = AtomicBoolean(false)
            val finish = {
                if (called.compareAndSet(false, true)) main.post { onDone() }
            }
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) { if (utteranceId == id) finish() }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { if (utteranceId == id) finish() }
                override fun onStop(utteranceId: String?, interrupted: Boolean) { if (utteranceId == id) finish() }
            })
            // 한 글자에 0.3초 + 2초. "네, 말씀하세요." 라면 약 4초.
            main.postDelayed({
                if (!called.get()) Log.w(TAG, "no utterance callback, continuing")
                finish()
            }, 2_000L + text.length * 300L)
        }
        val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
        if (result != TextToSpeech.SUCCESS) Log.w(TAG, "speak failed: $result")
    }

    fun stop() {
        tts?.stop()
    }
}
