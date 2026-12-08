package kr.dowajwo.app.privacy

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import kr.dowajwo.app.a11y.ScreenSnapshot
import kr.dowajwo.app.ui.theme.Tokens
import java.util.concurrent.TimeUnit

/**
 * PRD 6장 개인정보: 화면을 보내기 전에 기기 안에서 민감한 곳을 검정으로 덮는다.
 *
 * 1. 접근성 정보로 찾은 비밀번호·계좌번호 등 입력칸
 * 2. ML Kit 글자 인식으로 찾은 계좌번호·카드번호·주민등록번호 모양의 숫자
 *
 * 화면 이미지는 이 함수 안에서만 쓰고 어디에도 저장하지 않는다.
 */
class PrivacyMasker {

    private val recognizer = TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
    private val paint = Paint().apply { color = Tokens.INK; style = Paint.Style.FILL }

    /**
     * [frame] 을 그 자리에서 가린다. [frame] 은 수정 가능한 비트맵이어야 한다.
     * [scale] 은 화면 픽셀 → 비트맵 픽셀 비율.
     */
    fun mask(frame: Bitmap, snapshot: ScreenSnapshot, scale: Float) {
        val canvas = Canvas(frame)

        // 1. 접근성으로 찾은 민감한 입력칸
        snapshot.nodes.filter(SafetyGuard::isSensitiveField).forEach { node ->
            canvas.drawRect(scaled(node.bounds, scale, pad = 4f), paint)
        }

        // 2. 글자 인식으로 찾은 번호
        val result = try {
            Tasks.await(recognizer.process(InputImage.fromBitmap(frame, 0)), 800, TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            null // 인식이 늦거나 실패하면 1번 가림만으로 보낸다
        } ?: return

        for (block in result.textBlocks) for (line in block.lines) {
            if (isSensitiveNumber(line.text)) {
                line.boundingBox?.let { canvas.drawRect(RectF(it).apply { inset(-4f, -4f) }, paint) }
            }
        }
    }

    fun close() = recognizer.close()

    private fun scaled(r: Rect, s: Float, pad: Float) =
        RectF(r.left * s - pad, r.top * s - pad, r.right * s + pad, r.bottom * s + pad)

    companion object {
        private val SENSITIVE_NUMBER = listOf(
            Regex("\\d{6}\\s*-\\s*[1-4]\\d{6}"),                        // 주민등록번호
            Regex("\\d{4}[\\s-]\\d{4}[\\s-]\\d{4}[\\s-]\\d{3,4}"),      // 카드번호
            Regex("\\d{2,6}-\\d{2,6}-\\d{2,7}(-\\d{1,3})?"),            // 계좌번호
            Regex("\\d{10,}"),                                          // 하이픈 없는 긴 번호
        )

        /** 글자 인식으로 읽은 한 줄이 가려야 할 번호를 담고 있으면 true. */
        fun isSensitiveNumber(text: String): Boolean = SENSITIVE_NUMBER.any { it.containsMatchIn(text) }
    }
}
