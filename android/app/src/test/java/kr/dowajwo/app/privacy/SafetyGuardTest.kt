package kr.dowajwo.app.privacy

import android.app.Application
import kr.dowajwo.app.node
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** AI에게 보내기 전에 가릴 개인정보 칸. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SafetyGuardTest {

    @Test fun `비밀번호 칸은 가린다`() {
        assertTrue(SafetyGuard.isSensitiveField(node(editable = true, password = true)))
    }

    @Test fun `계좌번호 입력칸은 가린다`() {
        assertTrue(SafetyGuard.isSensitiveField(node(editable = true, hint = "계좌번호 입력")))
    }

    @Test fun `입력칸 id 가 영어 password 면 가린다`() {
        assertTrue(SafetyGuard.isSensitiveField(node(editable = true, viewId = "com.bank:id/password_input")))
    }

    @Test fun `평범한 메시지 입력칸은 가리지 않는다`() {
        assertFalse(SafetyGuard.isSensitiveField(node("메시지 입력", editable = true)))
    }

    @Test fun `입력칸이 아닌 글자에 비밀번호라는 말이 있어도 가리지 않는다`() {
        assertFalse(SafetyGuard.isSensitiveField(node("비밀번호를 잊으셨나요?", clickable = true)))
    }
}
