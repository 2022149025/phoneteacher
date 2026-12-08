package kr.dowajwo.app.overlay

import android.app.Application
import android.graphics.Rect
import android.graphics.RectF
import kr.dowajwo.app.node
import kr.dowajwo.app.screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * PRD 10장 리스크 "AI가 잘못된 버튼을 가리킴" 대응:
 * AI 위치를 접근성 정보로 한 번 더 확인해 실제 단추에 동그라미를 친다.
 * 화면은 1000 x 2000 픽셀, AI 좌표는 0~1000.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class TargetResolverTest {

    private val save = node("저장", Rect(800, 1800, 960, 1900), clickable = true)
    private val photo = node("사진", Rect(40, 600, 440, 1000), clickable = true)
    private val share = node("공유", Rect(40, 1800, 200, 1900), clickable = true)

    private fun resolve(x: Int, y: Int, label: String, vararg nodes: kr.dowajwo.app.a11y.ScreenNode) =
        TargetResolver.resolve(x, y, label, screen(*nodes), 1000, 2000)

    @Test fun `AI 위치가 조금 빗나가도 같은 글자의 단추에 동그라미를 친다`() {
        // AI는 (700, 1700) 픽셀을 가리켰지만 '저장' 단추는 (880, 1850) 에 있다.
        val r = resolve(700, 850, "저장", photo, save, share)
        assertTrue(r.verified)
        assertEquals(RectF(save.bounds), r.rect)
    }

    @Test fun `같은 글자가 여러 개면 AI 위치에 가까운 것을 고른다`() {
        val topSave = node("저장", Rect(800, 100, 960, 200), clickable = true)
        val r = resolve(880, 925, "저장", topSave, save)
        assertEquals(RectF(save.bounds), r.rect)
    }

    @Test fun `따옴표와 띄어쓰기가 달라도 같은 글자로 본다`() {
        val r = resolve(500, 500, "'저 장'", photo, save)
        assertEquals(RectF(save.bounds), r.rect)
    }

    @Test fun `단추 글자가 더 길어도 AI 글자를 담고 있으면 찾는다`() {
        val saveLong = node("사진 저장하기", Rect(100, 1500, 900, 1600), clickable = true)
        val r = resolve(500, 775, "저장", saveLong)
        assertEquals(RectF(saveLong.bounds), r.rect)
    }

    @Test fun `한 글자짜리 요소는 AI 글자의 일부여도 고르지 않는다`() {
        val oneChar = node("저", Rect(0, 0, 50, 50), clickable = true)
        val r = resolve(880, 925, "저장", oneChar, save)
        assertEquals(RectF(save.bounds), r.rect)
    }

    @Test fun `글자가 없으면 AI 위치를 품은 가장 작은 누를 곳을 고른다`() {
        val whole = node("", Rect(0, 0, 1000, 2000), clickable = true)
        // 사진(40~440, 600~1000) 안쪽 (240, 800)
        val r = resolve(240, 400, "", whole, photo)
        assertTrue(r.verified)
        assertEquals(RectF(photo.bounds), r.rect)
    }

    @Test fun `맞는 요소가 없으면 AI 위치 그대로 두고 확인 못 함으로 남긴다`() {
        val r = resolve(500, 500, "없는 단추", photo)
        assertFalse(r.verified)
        assertEquals(500f, r.rect.centerX(), 0.01f)
        assertEquals(1000f, r.rect.centerY(), 0.01f)
    }
}
