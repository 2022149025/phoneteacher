package kr.dowajwo.app.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** AI 규칙 문장이 PRD·디자인 정책의 핵심 규칙을 빠뜨리지 않았는지 확인한다. */
class PromptsTest {

    @Test fun `멈추는 규칙은 없다`() {
        assertFalse(Prompts.SYSTEM.contains("unsafe_step"))
        assertFalse(Prompts.SYSTEM.contains("여기서 멈추세요"))
        assertFalse(Prompts.SYSTEM.contains("가족이나 은행"))
    }

    @Test fun `로그인은 안내하되 비밀번호는 묻지 않는다`() {
        assertTrue(Prompts.SYSTEM.contains("로그인·송금·결제도 안내해도 돼"))
        assertTrue(Prompts.SYSTEM.contains("비밀번호나 인증번호를 말로 묻거나 읽지 마"))
    }

    @Test fun `화면이 예상과 다르면 뒤로 가기부터, 앱 안에서는 홈으로 보내지 않는다`() {
        assertTrue(Prompts.SYSTEM.contains("화면이 예상과 다르면 서두르지 말고 \"뒤로 가기\"부터 안내해"))
        assertTrue(Prompts.SYSTEM.contains("이미 그 앱 안에 있으면"))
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

    @Test fun `화면이 바뀐 알림에 어르신이 원하신 일을 넣는다`() {
        val text = Prompts.screenChanged("카톡 사진 저장")
        assertTrue(text.contains("카톡 사진 저장"))
        assertTrue(text.contains("point_at"))
        assertTrue(text.contains("확실히 끝났을 때만 task_done"))
    }

    @Test fun `화면이 바뀐 것만으로 끝났다고 하지 말라는 규칙이 들어 있다`() {
        assertTrue(Prompts.SYSTEM.contains("화면이 바뀌었다는 것만으로 끝났다고 하지 마"))
    }

    @Test fun `그만 단추를 누르라고 하지 말라는 규칙이 들어 있다`() {
        assertTrue(Prompts.SYSTEM.contains("절대로 누르라고 하지 말고"))
        assertTrue(Prompts.stopButtonPointed().contains("그만"))
    }

    @Test fun `질문이 없으면 질문 문장을 넣지 않는다`() {
        assertFalse(Prompts.resume(null, null).contains("어르신 질문"))
    }
}
