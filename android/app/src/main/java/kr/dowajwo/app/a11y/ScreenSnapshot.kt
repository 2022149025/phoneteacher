package kr.dowajwo.app.a11y

import android.graphics.Rect

/** 화면에 보이는 요소 하나. 좌표는 화면 픽셀 기준. */
data class ScreenNode(
    val text: String,
    val bounds: Rect,
    val clickable: Boolean,
    val editable: Boolean,
    val password: Boolean,
    val viewId: String?,
    val hint: String?,
)

/** 접근성 서비스로 읽은 지금 화면의 구조 (F1). */
data class ScreenSnapshot(
    val packageName: String?,
    val nodes: List<ScreenNode>,
    val screenWidth: Int,
    val screenHeight: Int,
) {
    val allText: String by lazy { nodes.joinToString(" ") { it.text } }

    companion object {
        val EMPTY = ScreenSnapshot(null, emptyList(), 0, 0)
    }
}
