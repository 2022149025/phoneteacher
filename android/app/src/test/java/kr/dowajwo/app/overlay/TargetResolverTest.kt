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

    @Test fun `화면 전체를 덮는 요소는 고르지 않고 AI 위치에 그린다`() {
        // 카카오톡 사진 보기: 사진 화면 전체가 누를 수 있는 요소이고, 아래쪽에 글자 없는 내려받기 단추가 있다.
        val viewer = node("", Rect(0, 0, 1000, 2000), clickable = true)
        val download = node("", Rect(20, 1900, 140, 1990), clickable = true)
        // AI는 단추보다 조금 위(80, 1880)를 가리켰다. 동그라미는 그 자리에 그려지고 단추와 겹친다.
        val r = resolve(80, 940, "", viewer, download)
        assertFalse(r.verified)
        assertEquals(80f, r.rect.centerX(), 0.01f)
        assertTrue(RectF.intersects(r.rect, RectF(download.bounds)))
    }

    @Test fun `AI 위치 밖의 옆 단추로 옮기지 않는다`() {
        // 실제 휴대폰: 사진 보기 아래 단추 줄. AI는 맨 왼쪽 내려받기(접근성 정보에 없음)를 가리켰는데,
        // 11 픽셀 옆의 편집 단추로 동그라미가 옮겨 가서 "거긴 지우는 단추예요" 같은 엉뚱한 안내가 됐다.
        val edit = node("", Rect(118, 1890, 357, 1990), clickable = true)
        val trash = node("", Rect(420, 1890, 659, 1990), clickable = true)
        val r = resolve(107, 970, "", edit, trash)
        assertFalse(r.verified)
        assertEquals(107f, r.rect.centerX(), 0.01f)
    }

    @Test fun `AI 위치가 단추 안이면 그 단추에 그린다`() {
        val edit = node("", Rect(118, 1890, 357, 1990), clickable = true)
        val trash = node("", Rect(420, 1890, 659, 1990), clickable = true)
        val r = resolve(540, 970, "", edit, trash)
        assertTrue(r.verified)
        assertEquals(RectF(trash.bounds), r.rect)
    }

    @Test fun `AI가 말한 글자가 화면에 없으면 알린다`() {
        val r = resolve(490, 470, "추가하기", photo, save)
        assertTrue(r.labelMissing)
    }

    @Test fun `AI가 단추라는 말을 붙여도 같은 글자로 찾는다`() {
        val r = resolve(500, 500, "저장 단추", photo, save)
        assertEquals(RectF(save.bounds), r.rect)
        assertFalse(r.labelMissing)
    }

    @Test fun `가까운 단추가 없으면 AI 위치에 보이는 크기로 그린다`() {
        val viewer = node("", Rect(0, 0, 1000, 2000), clickable = true)
        val r = resolve(500, 500, "", viewer)
        assertFalse(r.verified)
        assertTrue(r.rect.width() >= 100f)
    }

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
        // (700, 1000) 은 사진(40~440)에서 260 픽셀 떨어져 있어 '가까운 단추'가 아니다.
        val r = resolve(700, 500, "없는 단추", photo)
        assertFalse(r.verified)
        assertEquals(700f, r.rect.centerX(), 0.01f)
        assertEquals(1000f, r.rect.centerY(), 0.01f)
    }
}
