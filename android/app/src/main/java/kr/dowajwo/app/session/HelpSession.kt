package kr.dowajwo.app.session

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** design-policy 7장 상태별 표시와 1:1로 맞춘 도움 상태. */
sealed interface SessionState {
    /** 도와주는 중이 아님. */
    data object Idle : SessionState
    /** 화면 같이 보기 허락을 받고 AI에 연결하는 중. */
    data object Starting : SessionState
    /** "말씀하세요. 듣고 있어요" — 아래 절반 판. */
    data object Listening : SessionState
    /** "화면을 보고 있어요". */
    data object Thinking : SessionState
    /** 동그라미 + 안내 문장. */
    data class Guiding(val sentence: String) : SessionState
    /** "다 됐어요. 잘하셨어요". */
    data class Done(val sentence: String) : SessionState
    /** "다시 연결하고 있어요". */
    data object Reconnecting : SessionState
    /** 송금·결제·비밀번호 단계 — 빨강 멈춤 화면. */
    data object Danger : SessionState

    val isActive: Boolean get() = this != Idle
}

/** 어디서 시작했는지 (사용 기록용). */
enum class EntryPoint { Home, Tile }

/** 앱 전체(홈 화면, 상단 칸, 서비스)가 함께 보는 현재 상태. */
object HelpSession {
    private val _state = MutableStateFlow<SessionState>(SessionState.Idle)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    internal fun set(next: SessionState) {
        _state.value = next
    }
}
