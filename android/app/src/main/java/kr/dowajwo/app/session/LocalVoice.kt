package kr.dowajwo.app.session

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * 기기 안에서 바로 말하는 목소리. AI 연결 없이도 해야 하는 말에 쓴다:
 * "네, 말씀하세요", "다시 연결하고 있어요", "여기서 멈추세요", 허락 받기 화면 읽기.
 * design-policy 6장: 보통의 0.85배 빠르기.
 */
object LocalVoice {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: String? = null

    fun init(context: Context) {
        if (tts != null) return
        tts = TextToSpeech(context.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) {
                tts?.language = Locale.KOREAN
                tts?.setSpeechRate(0.85f)
                pending?.let { say(it) }
                pending = null
            }
        }
    }

    /** 하던 말을 끊고 새로 말한다. */
    fun say(text: String, onDone: (() -> Unit)? = null) {
        val engine = tts
        if (engine == null || !ready) {
            pending = text
            onDone?.invoke()
            return
        }
        val id = "say-${System.nanoTime()}"
        if (onDone != null) {
            engine.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) { if (utteranceId == id) onDone() }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { if (utteranceId == id) onDone() }
            })
        }
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
    }

    fun stop() {
        tts?.stop()
    }
}
