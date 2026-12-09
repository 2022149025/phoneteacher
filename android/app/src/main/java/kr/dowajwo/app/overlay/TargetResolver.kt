package kr.dowajwo.app.overlay

import android.graphics.RectF
import kr.dowajwo.app.a11y.ScreenNode
import kr.dowajwo.app.a11y.ScreenSnapshot
import kotlin.math.hypot

/**
 * PRD 10장 리스크 대응: AI가 가리킨 위치를 접근성 정보로 한 번 더 확인한다.
 *
 * 1. AI가 알려 준 글자(label)와 같은 글자의 요소가 있으면, 그중 AI 위치에 가장 가까운 것.
 * 2. 없으면 AI 위치를 품은 누를 곳 중 가장 작은 것(화면을 크게 덮는 요소는 뺀다).
 *    AI 위치 밖의 옆 단추로는 옮기지 않는다(나란히 있는 단추 줄에서 엉뚱한 단추를 고르게 됨).
 * 3. 그것도 없으면 AI 위치 그대로(보이는 크기의 동그라미).
 *
 * [Resolved.labelMissing]: AI가 글자를 말했는데 화면 어디에도 그 글자가 없다.
 * AI가 지난 화면을 보고 말했거나 글자를 지어낸 경우라서, 부르는 쪽이 안내를 띄우지 않고 다시 묻는다.
 */
object TargetResolver {

    data class Resolved(val rect: RectF, val verified: Boolean, val labelMissing: Boolean = false)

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
        // 화면 구조를 못 읽는 앱(글자가 하나도 없음)에서는 글자가 없다고 단정하지 않는다.
        val labelMissing = wanted.isNotEmpty() && nodes.any { it.text.isNotBlank() }

        // AI 위치를 '품은' 누를 곳 중 가장 작은 것만 고른다.
        // 화면을 크게 덮는 요소(사진 보기 화면 전체, 목록 전체 등)는 단추가 아니라서 뺀다.
        // 옆 단추로 끌어다 붙이지 않는다: 단추가 나란히 있는 줄(사진 보기 아래 줄)에서 AI가 가리킨 단추가
        // 접근성 정보에 없으면, 바로 옆의 다른 단추(지우기 등)에 동그라미가 가 버렸다(실제 휴대폰에서 확인).
        val maxArea = screenW.toLong() * screenH / 5
        nodes.asSequence()
            .filter { it.clickable && it.bounds.contains(px.toInt(), py.toInt()) }
            .map { it to area(it) }
            .filter { it.second <= maxArea }
            .minByOrNull { it.second }
            ?.let { return Resolved(RectF(it.first.bounds), verified = true, labelMissing = labelMissing) }

        val half = minOf(screenW, screenH) * FALLBACK_RATIO
        return Resolved(RectF(px - half, py - half, px + half, py + half), verified = false, labelMissing = labelMissing)
    }

    /** 맞는 단추를 못 찾았을 때 AI 위치에 그리는 동그라미 반지름(화면 짧은 변 대비). */
    private const val FALLBACK_RATIO = 0.07f

    private fun area(n: ScreenNode) = n.bounds.width().toLong() * n.bounds.height()

    private fun distance(n: ScreenNode, px: Float, py: Float) =
        hypot(n.bounds.exactCenterX() - px, n.bounds.exactCenterY() - py)


    /** 띄어쓰기·따옴표를 빼고, AI가 덧붙이는 '단추'·'버튼'·'아이콘' 같은 말도 뗀다. */
    private fun normalize(s: String) = s.replace(Regex("[\\s'\"‘’“”]"), "")
        .removeSuffix("단추").removeSuffix("버튼").removeSuffix("아이콘")
}
