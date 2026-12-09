package kr.dowajwo.app.ai

/**
 * AI가 "다 됐어요"(task_done)라고 할 때, 그 근거가 실제 화면에 있는지 확인한다.
 *
 * AI는 화면이 바뀐 것만 보고 다 됐다고 착각하기도 한다(실제 휴대폰에서: 사진을 열고 뒤로 갔을 뿐인데
 * "사진 저장이 다 됐어요"). 그래서 task_done 에 근거 글자(evidence)를 받고, 그 글자가
 * - 지금 화면의 글자에 그대로 있거나,
 * - 최근 잠깐 떴던 알림(토스트)에 있거나,
 * - 최근 알림에 '저장·완료' 같은 끝남을 뜻하는 말이 있고 근거에도 같은 말이 있을 때만 받아들인다.
 * 화면 글자는 '저장' 단추처럼 끝나기 전에도 보이므로, 끝남을 뜻하는 말은 알림에서만 찾는다.
 */
object DoneCheck {

    private val COMPLETION_WORDS = listOf("저장", "완료", "보냈", "전송", "설치", "다운로드", "등록", "변경", "삭제", "추가")

    fun isBacked(evidence: String, screenText: String, toastText: String): Boolean {
        val ev = normalize(evidence)
        if (ev.length < 2) return false
        val screen = normalize(screenText)
        val toast = normalize(toastText)
        if (screen.contains(ev) || toast.contains(ev)) return true
        return COMPLETION_WORDS.any { it in ev && it in toast }
    }

    /** 띄어쓰기·문장부호·대소문자 차이는 무시한다. */
    internal fun normalize(s: String): String =
        s.lowercase().filter { it.isLetterOrDigit() }
}
