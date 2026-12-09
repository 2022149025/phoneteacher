package kr.dowajwo.app.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import kr.dowajwo.app.ui.theme.Tokens
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * design-policy 5장 화면 위 안내: 파랑 동그라미(흰 테두리 두 겹) + 동그라미를 가리키는 화살표.
 * 화면 전체 크기의 투명한 창에 그린다. 화면을 어둡게 덮지 않는다.
 * 동그라미는 1초에 한 번 천천히 커졌다 작아진다(100%↔110%). 깜빡이지 않는다.
 */
class GuideView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density
    private fun dp(v: Int) = v * density
    private val MAX_DIAMETER_RATIO = 0.6f

    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = Tokens.ACTION; strokeWidth = dp(Tokens.OVERLAY_RING)
    }
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = Tokens.PAPER
        strokeWidth = dp(Tokens.OVERLAY_RING + Tokens.OVERLAY_HALO * 2)
    }
    private val arrow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = Tokens.ACTION; strokeWidth = dp(Tokens.OVERLAY_ARROW)
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val arrowHalo = Paint(arrow).apply {
        color = Tokens.PAPER; strokeWidth = dp(Tokens.OVERLAY_ARROW + Tokens.OVERLAY_HALO * 2)
    }

    /** 누를 곳 (이 창 좌표 = 화면 좌표). null 이면 아무것도 그리지 않는다. */
    private var target: RectF? = null
    private var pulse = 1f

    private val animator = ValueAnimator.ofFloat(1f, 1.1f).apply {
        duration = 1000
        repeatMode = ValueAnimator.REVERSE
        repeatCount = ValueAnimator.INFINITE
        interpolator = AccelerateDecelerateInterpolator()
        addUpdateListener { pulse = it.animatedValue as Float; invalidate() }
    }

    fun show(rect: RectF?) {
        target = rect
        if (rect != null && ValueAnimator.areAnimatorsEnabled()) {
            if (!animator.isStarted) animator.start()
        } else {
            animator.cancel()
            pulse = 1f
        }
        invalidate()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    private val loc = IntArray(2)
    /** 1초에 수십 번 다시 그리므로 미리 만들어 두고 재사용한다. */
    private val arrowPath = Path()

    override fun onDraw(canvas: Canvas) {
        val t = target ?: return
        // target 은 화면 좌표다. 창이 화면 맨 위·왼쪽에 딱 붙지 않았을 때를 대비해 창 위치만큼 뺀다.
        getLocationOnScreen(loc)
        val cx = t.centerX() - loc[0]
        val cy = t.centerY() - loc[1]
        // 넓은 요소(대화 한 줄 전체 등)를 감싸면 동그라미가 화면 밖까지 커져 어디를 누를지 모른다.
        // 지름은 화면 폭의 60%를 넘지 않게 한다.
        val wanted = max(max(t.width(), t.height()) + dp(Tokens.OVERLAY_MARGIN), dp(Tokens.OVERLAY_MIN_DIAMETER))
        val base = if (width > 0) minOf(wanted, width * MAX_DIAMETER_RATIO) else wanted
        val r = base / 2f * pulse

        canvas.drawCircle(cx, cy, r, halo)
        canvas.drawCircle(cx, cy, r, ring)

        // 화살표: 공간이 넓은 쪽(위/아래)에서 동그라미 가장자리를 향해 비스듬히 온다.
        val fromBelow = cy < height / 2f
        val startX = if (cx < width / 2f) cx + r + dp(72) else cx - r - dp(72)
        val startY = if (fromBelow) cy + r + dp(96) else cy - r - dp(96)
        val angle = atan2(cy - startY, cx - startX)
        val tipX = cx - cos(angle) * (r + dp(14))
        val tipY = cy - sin(angle) * (r + dp(14))
        val head = dp(30)
        val path = arrowPath.apply {
            reset()
            moveTo(startX, startY); lineTo(tipX, tipY)
            moveTo(tipX - cos(angle - 0.5f) * head, tipY - sin(angle - 0.5f) * head)
            lineTo(tipX, tipY)
            lineTo(tipX - cos(angle + 0.5f) * head, tipY - sin(angle + 0.5f) * head)
        }
        canvas.drawPath(path, arrowHalo)
        canvas.drawPath(path, arrow)
    }
}
