package kr.dowajwo.app.privacy

import kr.dowajwo.app.a11y.ScreenNode
import kr.dowajwo.app.a11y.ScreenSnapshot

/**
 * PRD 6장 안전: 송금·결제·개인정보 입력 단계에서는 누를 곳을 안내하지 않는다.
 * AI가 판단하기 전에 기기 안에서 먼저 막는다. 헷갈리면 멈추는 쪽을 고른다.
 */
object SafetyGuard {

    /** 입력칸 이름·안내 글에 들어 있으면 민감한 칸으로 본다 (가림 대상). */
    private val SENSITIVE_FIELD = Regex(
        "비밀번호|암호|계좌|카드\\s*번호|주민|인증\\s*번호|보안\\s*카드|OTP|CVC|CVV|password|passwd|pin|account|card.?num|cvc|ssn",
        RegexOption.IGNORE_CASE,
    )

    /** 누르는 곳에 이 말이 있으면 돈이 오가는 단계로 본다 (멈춤 대상). */
    private val MONEY_ACTION = Regex("송금|이체|결제|구매하기|주문하기|충전하기|출금|대출|투자|매수|매도")

    fun isSensitiveField(node: ScreenNode): Boolean {
        if (node.password) return true
        if (!node.editable) return false
        val label = listOfNotNull(node.text, node.hint, node.viewId).joinToString(" ")
        return SENSITIVE_FIELD.containsMatchIn(label)
    }

    /** 지금 화면에서 안내를 멈춰야 하면 true. */
    fun isDangerous(snapshot: ScreenSnapshot): Boolean =
        snapshot.nodes.any { node ->
            isSensitiveField(node) ||
                (node.clickable && node.text.length <= 20 && MONEY_ACTION.containsMatchIn(node.text))
        }
}
