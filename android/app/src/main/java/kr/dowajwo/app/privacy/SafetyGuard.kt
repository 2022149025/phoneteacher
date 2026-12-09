package kr.dowajwo.app.privacy

import kr.dowajwo.app.a11y.ScreenNode

/**
 * 화면을 AI에게 보내기 전에 검게 가릴 개인정보 칸을 고른다.
 * 안내를 멈추는 기능은 없다: 로그인·평범한 화면까지 잘못 멈춰서(실제 휴대폰에서 확인) 뺐다.
 */
object SafetyGuard {

    /** 입력칸 이름·안내 글에 들어 있으면 민감한 칸으로 본다 (가림 대상). */
    private val SENSITIVE_FIELD = Regex(
        "비밀번호|암호|계좌|카드\\s*번호|주민|인증\\s*번호|보안\\s*카드|OTP|CVC|CVV|password|passwd|pin|account|card.?num|cvc|ssn",
        RegexOption.IGNORE_CASE,
    )

    fun isSensitiveField(node: ScreenNode): Boolean {
        if (node.password) return true
        if (!node.editable) return false
        val label = listOfNotNull(node.text, node.hint, node.viewId).joinToString(" ")
        return SENSITIVE_FIELD.containsMatchIn(label)
    }
}
