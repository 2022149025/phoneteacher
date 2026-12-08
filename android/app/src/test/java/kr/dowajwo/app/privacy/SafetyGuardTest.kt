package kr.dowajwo.app.privacy

import android.app.Application
import kr.dowajwo.app.node
import kr.dowajwo.app.screen
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** PRD 6장 안전: 송금·결제·개인정보 입력 단계에서는 안내를 멈춘다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SafetyGuardTest {

    // ---- 멈춰야 하는 화면

    @Test fun `비밀번호 칸이 보이면 멈춘다`() {
        assertTrue(SafetyGuard.isDangerous(screen(node(editable = true, password = true))))
    }

    @Test fun `계좌번호 입력칸이면 멈춘다`() {
        assertTrue(SafetyGuard.isDangerous(screen(node(editable = true, hint = "계좌번호 입력"))))
    }

    @Test fun `입력칸 id 가 영어 password 여도 멈춘다`() {
        assertTrue(SafetyGuard.isDangerous(screen(node(editable = true, viewId = "com.bank:id/password_input"))))
    }

    @Test fun `송금하기 단추가 보이면 멈춘다`() {
        assertTrue(SafetyGuard.isDangerous(screen(node("송금하기", clickable = true))))
    }

    @Test fun `결제 단추가 보이면 멈춘다`() {
        assertTrue(SafetyGuard.isDangerous(screen(node("결제하기", clickable = true))))
    }

    // ---- 그대로 안내해도 되는 화면

    @Test fun `카카오톡 사진 저장 화면은 멈추지 않는다`() {
        val chat = screen(
            node("손주"),
            node("사진 보내드려요"),
            node("사진", clickable = true),
            node("저장", clickable = true),
            node("메시지 입력", editable = true),
            node("보내기", clickable = true),
        )
        assertFalse(SafetyGuard.isDangerous(chat))
    }

    @Test fun `대화 내용에 결제라는 말이 있어도 누르는 곳이 아니면 멈추지 않는다`() {
        assertFalse(SafetyGuard.isDangerous(screen(node("엄마 어제 마트에서 결제 잘 됐어요?"))))
    }

    @Test fun `긴 글 단추 안에 결제라는 말이 있어도 멈추지 않는다`() {
        // 말풍선이 누를 수 있는 요소로 잡히는 앱도 있다. 20자가 넘는 긴 글은 단추로 보지 않는다.
        assertFalse(SafetyGuard.isDangerous(screen(node("엄마 어제 마트에서 결제 잘 됐는지 알려 주세요", clickable = true))))
    }

    @Test fun `평범한 메시지 입력칸은 민감한 칸이 아니다`() {
        assertFalse(SafetyGuard.isSensitiveField(node("메시지 입력", editable = true)))
    }

    @Test fun `입력칸이 아닌 글자에 비밀번호라는 말이 있어도 민감한 칸이 아니다`() {
        assertFalse(SafetyGuard.isSensitiveField(node("비밀번호를 잊으셨나요?", clickable = true)))
    }
}
