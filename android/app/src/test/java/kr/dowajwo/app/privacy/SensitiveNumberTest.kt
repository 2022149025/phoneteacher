package kr.dowajwo.app.privacy

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** PRD 6장 개인정보: 글자 인식으로 찾은 번호 중 가려야 할 것. (안드로이드 없이 도는 테스트) */
class SensitiveNumberTest {

    private fun masked(text: String) = PrivacyMasker.isSensitiveNumber(text)

    @Test fun `계좌번호는 가린다`() {
        assertTrue(masked("국민 123456-01-234567"))
        assertTrue(masked("110-123-456789"))
        assertTrue(masked("1002-123-456789"))
    }

    @Test fun `하이픈 없는 계좌번호도 가린다`() {
        assertTrue(masked("3333012345678"))
    }

    @Test fun `카드번호는 가린다`() {
        assertTrue(masked("1234-5678-9012-3456"))
        assertTrue(masked("1234 5678 9012 3456"))
    }

    @Test fun `주민등록번호는 가린다`() {
        assertTrue(masked("800101-1234567"))
        assertTrue(masked("800101 - 2234567"))
    }

    @Test fun `전화번호도 가린다`() {
        // 계좌번호 모양과 같아서 함께 가려진다. 누를 곳을 찾는 데는 번호 자체가 필요 없다.
        assertTrue(masked("010-1234-5678"))
    }

    @Test fun `평범한 대화와 시각은 가리지 않는다`() {
        assertFalse(masked("오후 3:15"))
        assertFalse(masked("사진 3장"))
        assertFalse(masked("2026년 12월 4일 금요일"))
        assertFalse(masked("읽지 않음 12"))
        assertFalse(masked("배터리 87%"))
    }
}
