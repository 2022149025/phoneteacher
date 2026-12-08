package kr.dowajwo.app

import android.graphics.Rect
import kr.dowajwo.app.a11y.ScreenNode
import kr.dowajwo.app.a11y.ScreenSnapshot

/** 테스트용 화면 요소. 좌표는 화면 픽셀 (화면 1000 x 2000 기준). */
fun node(
    text: String = "",
    rect: Rect = Rect(0, 0, 100, 100),
    clickable: Boolean = false,
    editable: Boolean = false,
    password: Boolean = false,
    viewId: String? = null,
    hint: String? = null,
) = ScreenNode(text, rect, clickable, editable, password, viewId, hint)

fun screen(vararg nodes: ScreenNode) = ScreenSnapshot("com.example.chat", nodes.toList(), 1000, 2000)
