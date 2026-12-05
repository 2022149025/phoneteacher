package kr.dowajwo.app.overlay

import android.graphics.RectF
import kr.dowajwo.app.a11y.ScreenNode
import kr.dowajwo.app.a11y.ScreenSnapshot
import kotlin.math.hypot

/**
 * PRD 10장 리스크 대응: AI가 가리킨 위치를 접근성 정보로 한 번 더 확인한다.
 *
 * 1. AI가 알려 준 글자(label)와 같은 글자의 요소가 있으면, 그중 AI 위치에 가장 가까운 것.
 * 2. 없으면 AI 위치를 품은 누를 수 있는 요소 중 가장 작은 것.
 * 3. 그것도 없으면 AI 위치 그대로(작은 사각형).
 */
object TargetResolver {

    data class Resolved(val rect: RectF, val verified: Boolean)

    /** [x], [y] 는 0~1000 (AI가 본 화면 그림 기준). */
    fun resolve(x: Int, y: Int, label: String, snapshot: ScreenSnapshot, screenW: Int, screenH: Int): Resolved {
        val px = x / 1000f * screenW
        val py = y / 1000f * screenH
        val nodes = snapshot.nodes

        val wanted = normalize(label)
        if (wanted.isNotEmpty()) {
            val byLabel = nodes.filter { n ->
                val t = normalize(n.text)
                t.isNotEmpty() && (t == wanted || t.contains(wanted) || (wanted.contains(t) && t.length >= 2))
            }
            byLabel.minByOrNull { distance(it, px, py) }?.let {
                return Resolved(RectF(it.bounds), verified = true)
            }
        }

        nodes.filter { it.clickable && it.bounds.contains(px.toInt(), py.toInt()) }
            .minByOrNull { it.bounds.width().toLong() * it.bounds.height() }
            ?.let { return Resolved(RectF(it.bounds), verified = true) }

        val half = 24f
        return Resolved(RectF(px - half, py - half, px + half, py + half), verified = false)
    }

    private fun distance(n: ScreenNode, px: Float, py: Float) =
        hypot(n.bounds.exactCenterX() - px, n.bounds.exactCenterY() - py)

    private fun normalize(s: String) = s.replace(Regex("[\\s'\"‘’“”]"), "")
}
