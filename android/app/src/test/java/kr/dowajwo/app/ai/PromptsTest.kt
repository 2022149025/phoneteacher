package kr.dowajwo.app.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** AI 규칙 문장이 PRD·디자인 정책의 핵심 규칙을 빠뜨리지 않았는지 확인한다. */
class PromptsTest {

    @Test fun `안전 규칙이 들어 있다`() {
        assertTrue(Prompts.SYSTEM.contains("unsafe_step"))
        assertTrue(Prompts.SYSTEM.contains("이 단계는 가족이나 은행에 확인하세요"))
    }

    @Test fun `대신 누르지 않는다는 규칙이 들어 있다`() {
        assertTrue(Prompts.SYSTEM.contains("대신 누를 수 없어"))
    }

    @Test fun `가린 곳을 읽지 말라는 규칙이 들어 있다`() {
        assertTrue(Prompts.SYSTEM.contains("검정 상자"))
    }

    @Test fun `다시 연결할 때 질문과 마지막 안내를 이어 준다`() {
        val text = Prompts.resume("사진 저장하고 싶어", "사진을 한 번 눌러 보세요.")
        assertTrue(text.contains("사진 저장하고 싶어"))
        assertTrue(text.contains("사진을 한 번 눌러 보세요."))
    }

    @Test fun `질문이 없으면 질문 문장을 넣지 않는다`() {
        assertFalse(Prompts.resume(null, null).contains("어르신 질문"))
    }
}
