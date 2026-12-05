package kr.dowajwo.app.ui.theme

/**
 * 디자인 토큰. docs/design-policy.md 10장과 같은 값이다.
 * Compose 화면과 화면 위 안내(일반 View)가 함께 쓰므로 순수 값으로만 둔다.
 * 여기 없는 색·크기를 코드에 직접 쓰지 않는다.
 */
object Tokens {
    // 색 (ARGB)
    const val PAPER: Int = 0xFFFFFFFF.toInt()
    const val INK: Int = 0xFF111111.toInt()
    const val ACTION: Int = 0xFF0047AB.toInt()
    const val STOP: Int = 0xFFA00000.toInt()
    const val LINE: Int = 0xFF6B6B6B.toInt()

    // 글자 (sp)
    const val TEXT_TITLE = 34f
    const val TEXT_GUIDE = 28f
    const val TEXT_BODY = 24f
    const val TEXT_BUTTON = 28f
    const val TEXT_HELP = 44f
    const val TEXT_MIN = 22f

    // 크기 (dp)
    const val TOUCH_MIN = 64
    const val BUTTON_HEIGHT = 80
    const val HELP_BUTTON_HEIGHT = 220
    const val SCREEN_PADDING_H = 24
    const val SCREEN_PADDING_V = 32
    const val GAP = 24
    const val BUTTON_GAP = 16
    const val BORDER = 3
    const val RADIUS_BUTTON = 16
    const val RADIUS_HELP = 24

    // 화면 위 안내 동그라미 (dp)
    const val OVERLAY_RING = 8
    const val OVERLAY_HALO = 4
    const val OVERLAY_MIN_DIAMETER = 96
    const val OVERLAY_MARGIN = 32
    const val OVERLAY_ARROW = 12
}
