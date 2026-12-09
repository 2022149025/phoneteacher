package kr.dowajwo.app.overlay

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kr.dowajwo.app.R
import kr.dowajwo.app.session.SessionState
import kr.dowajwo.app.ui.theme.Tokens

/**
 * 다른 앱 위에 띄우는 모든 표시 (F4). 접근성 서비스 창으로 그린다.
 * 상태([SessionState])를 받아 design-policy 5·7·8·8-1장 모습으로 바꾼다.
 *
 * 창 종류
 * - 위쪽 띠: 상태 표시줄 자리에 "말씀하세요" / "화면을 보고 있어요" 등 지금 상태 (터치 통과)
 * - 동그라미·화살표 (화면 전체, 터치 통과)
 * - 안내 글자 띠 (터치 통과)
 * - "그만" 작은 단추: 오른쪽 가장자리 가운데 (누를 수 있음)
 * - 아래쪽 판: 다 됐음 (누를 수 있음)
 * 도움 중에는 앱 화면을 가리는 창을 "그만" 단추 하나로 줄인다. 가린 곳은 AI도 못 보고 어르신도 못 누른다.
 * - 빨강 멈춤 화면 (화면 전체, 누를 수 있음)
 *
 * 메인 스레드에서만 부른다.
 */
class OverlayController(private val service: AccessibilityService) {

    var onStop: (() -> Unit)? = null
    var onAgain: (() -> Unit)? = null

    private val wm = service.getSystemService(WindowManager::class.java)
    private val density = service.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    private var statusBand: View? = null
    private var guide: GuideView? = null
    private var banner: View? = null
    private var stopMini: View? = null
    private var sheet: View? = null

    /** 상태에 맞게 표시를 바꾼다. [target] 은 Guiding 일 때 동그라미를 그릴 곳(화면 좌표). */
    fun render(state: SessionState, target: RectF?) {
        when (state) {
            SessionState.Idle -> clearAll()
            SessionState.Starting -> showActive("화면을 같이 보는 중")
            SessionState.Listening -> showActive("말씀하세요")
            SessionState.Thinking -> showActive("화면을 보고 있어요")
            SessionState.Reconnecting -> showActive("다시 연결하고 있어요")
            is SessionState.Guiding -> {
                removeSheet()
                setStatusBand("화면을 같이 보는 중")
                ensureGuide().show(target)
                showBanner(state.sentence, targetInUpperHalf = target?.let { it.centerY() < screenHeight() / 2f } ?: false)
                showStop(avoid = target)
            }
            is SessionState.Done -> showDoneSheet(state.sentence)
        }
    }

    fun clearAll() {
        removeGuide(); removeSheet()
        statusBand = remove(statusBand)
    }

    // ---------------------------------------------------------------- 창 만들기

    private fun params(
        width: Int,
        height: Int,
        gravity: Int,
        touchable: Boolean,
    ) = WindowManager.LayoutParams(
        width, height,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            (if (touchable) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE),
        PixelFormat.TRANSLUCENT,
    ).apply {
        this.gravity = gravity
        if (Build.VERSION.SDK_INT >= 28) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    /** 접근성 서비스 연결이 끊긴 뒤에 불리면 창을 만들 수 없다. 그때는 앱을 멈추지 않고 그리지 않는다. */
    var onAddFailed: (() -> Unit)? = null

    private fun <T : View> add(view: T, p: WindowManager.LayoutParams): T? {
        return try {
            wm.addView(view, p)
            view
        } catch (e: WindowManager.BadTokenException) {
            onAddFailed?.invoke()
            null
        } catch (e: IllegalStateException) {
            onAddFailed?.invoke()
            null
        }
    }

    private fun <T : View> remove(view: T?): T? {
        if (view != null) try { wm.removeView(view) } catch (_: Exception) {}
        return null
    }

    private fun removeGuide() {
        guide = remove(guide); banner = remove(banner); stopMini = remove(stopMini)
    }

    /** 동그라미·안내 글자만 지운다. '그만' 단추는 그대로 둔다(상태가 바뀔 때 깜빡이지 않게). */
    private fun removeGuideKeepStop() {
        guide = remove(guide); banner = remove(banner)
    }

    private fun removeSheet() { sheet = remove(sheet) }

    private fun screenHeight(): Int = service.resources.displayMetrics.heightPixels

    /** 화면 아래 휴대폰 내비게이션 바(단추 줄) 높이. 접근성 창은 그 위까지 덮으므로 이만큼 띄운다. */
    private fun navBarInset(): Int {
        if (Build.VERSION.SDK_INT >= 30) {
            return wm.currentWindowMetrics.windowInsets
                .getInsets(android.view.WindowInsets.Type.navigationBars()).bottom
        }
        @Suppress("DiscouragedApi", "InternalInsetResource")
        val id = service.resources.getIdentifier("navigation_bar_height", "dimen", "android")
        return if (id > 0) service.resources.getDimensionPixelSize(id) else 0
    }

    /**
     * 누를 수 있는 창은 내비게이션 바(뒤로·홈 단추) 위에서 끝나야 한다.
     * 안쪽 여백으로만 띄우면 창이 단추 줄을 덮어서 뒤로·홈이 눌리지 않는다.
     */
    private fun aboveNavBar(p: WindowManager.LayoutParams) = p.apply { y = navBarInset() }

    /** 상태 표시줄과 내비게이션 바까지 포함한 화면 전체 높이. */
    private fun fullHeight(): Int {
        if (Build.VERSION.SDK_INT >= 30) return wm.currentWindowMetrics.bounds.height()
        val m = android.util.DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(m)
        return m.heightPixels
    }

    // ---------------------------------------------------------------- 위쪽 띠

    /**
     * 휴대폰 맨 위 상태 표시줄(시계·배터리) 자리에 파란 띠를 띄우고 지금 상태를 쓴다.
     * 앱 화면은 가리지 않으므로 AI도 화면 전체를 보고, 어르신도 아래를 그대로 누를 수 있다.
     */
    private fun setStatusBand(text: String) {
        (statusBand as? TextView)?.let { it.text = text; return }
        val tv = text(text, Tokens.TEXT_MIN, bold = true, color = Tokens.PAPER).apply {
            gravity = Gravity.CENTER
            setBackgroundColor(Tokens.ACTION)
            maxLines = 1
            setLineSpacing(0f, 1.0f)
        }
        // 상태 표시줄 높이에 맞춘다. 글자가 들어가지 않을 만큼 낮으면 글자에 맞춘다.
        val height = maxOf(statusBarInset(), dp(36))
        statusBand = add(tv, params(MATCH, height, Gravity.TOP, touchable = false))
    }

    private fun statusBandHeight(): Int = statusBand?.height?.takeIf { it > 0 } ?: maxOf(statusBarInset(), dp(36))

    private fun statusBarInset(): Int {
        if (Build.VERSION.SDK_INT >= 30) {
            return wm.currentWindowMetrics.windowInsets
                .getInsets(android.view.WindowInsets.Type.statusBars()).top
        }
        @Suppress("DiscouragedApi", "InternalInsetResource")
        val id = service.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) service.resources.getDimensionPixelSize(id) else 0
    }

    /** 듣는 중 · 생각 중 · 다시 연결 중: 위쪽 띠 글자 + 작은 '그만' 단추만 띄운다. */
    private fun showActive(text: String) {
        removeGuideKeepStop(); removeSheet()
        setStatusBand(text)
        showStop(avoid = null)
    }

    // ---------------------------------------------------------------- 동그라미 · 안내 글자 · 그만

    private fun ensureGuide(): GuideView {
        guide?.let { return it }
        val v = GuideView(service)
        guide = add(v, params(MATCH, MATCH, Gravity.TOP or Gravity.START, touchable = false))
        return v
    }

    private fun showBanner(sentence: String, targetInUpperHalf: Boolean) {
        banner = remove(banner)
        val tv = text(sentence, Tokens.TEXT_GUIDE, bold = false, color = Tokens.INK).apply {
            background = box(Tokens.PAPER, stroke = Tokens.INK, radius = 12)
            setPadding(dp(18), dp(16), dp(18), dp(16))
        }
        // 동그라미와 반대쪽에 둔다. 아래쪽이면 '그만' 단추 위로 띄운다.
        val p = params(MATCH, WRAP, if (targetInUpperHalf) Gravity.BOTTOM else Gravity.TOP, touchable = false).apply {
            x = 0
            y = if (targetInUpperHalf) dp(16) + navBarInset() else statusBandHeight() + dp(8)
        }
        val frame = FrameLayout(service).apply {
            setPadding(dp(12), 0, dp(12), 0)
            addView(tv, FrameLayout.LayoutParams(MATCH, WRAP))
        }
        banner = add(frame, p)
    }

    /** 화면 위 '그만' 단추 자리(화면 좌표). 없으면 null. AI가 이 단추를 가리키는지 확인할 때 쓴다. */
    fun stopButtonRect(): RectF? {
        val v = stopMini ?: return null
        if (v.width == 0) return null
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        return RectF(loc[0].toFloat(), loc[1].toFloat(), (loc[0] + v.width).toFloat(), (loc[1] + v.height).toFloat())
    }

    /**
     * 작은 '그만' 단추. 화면 오른쪽 가장자리 가운데에 둔다: 아래쪽(내려받기·보내기 단추)과
     * 위쪽(뒤로·검색)은 앱의 중요한 단추가 많은 자리라 피한다.
     * [avoid] 동그라미 친 곳이 단추와 겹치면, 잘못 누르지 않게 단추를 위나 아래로 비킨다.
     */
    private fun showStop(avoid: RectF?) {
        val w = dp(112)
        val h = dp(Tokens.TOUCH_MIN)
        val margin = dp(8)
        val screenH = screenHeight()
        val centerY = screenH / 2
        var offset = 0 // CENTER_VERTICAL 기준, + 는 아래쪽
        if (avoid != null) {
            val screenW = service.resources.displayMetrics.widthPixels
            val left = screenW - w - margin * 3
            val top = centerY - h / 2 - margin * 2
            val bottom = centerY + h / 2 + margin * 2
            if (avoid.right > left && avoid.bottom > top && avoid.top < bottom) {
                offset = if (avoid.centerY() >= centerY) -screenH / 4 else screenH / 4
            }
        }
        val current = stopMini
        if (current != null) {
            val p = current.layoutParams as WindowManager.LayoutParams
            if (p.y == offset) return
            p.y = offset
            try { wm.updateViewLayout(current, p) } catch (_: Exception) {}
            return
        }
        val b = button("그만", Tokens.STOP, Tokens.PAPER) { onStop?.invoke() }
        val p = params(w, h, Gravity.END or Gravity.CENTER_VERTICAL, touchable = true).apply {
            x = margin; y = offset
        }
        stopMini = add(b, p)
    }

    // ---------------------------------------------------------------- 아래쪽 판 (다 됐음)

    /** 다 됐음: 한 줄 문장 + 단추 두 개를 나란히. 일이 끝난 뒤라 아래를 잠깐 가려도 된다. */
    private fun showDoneSheet(sentence: String) {
        removeGuide(); removeSheet()
        setStatusBand("다 됐어요")
        val col = sheetContainer(LinearLayout.VERTICAL)
        val row = LinearLayout(service).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(ImageView(service).apply { setImageResource(R.drawable.ic_check) },
            LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(12) })
        row.addView(text(sentence.ifBlank { "다 됐어요. 잘하셨어요" }, Tokens.TEXT_BODY, bold = true, color = Tokens.INK).apply {
            maxLines = 3
        })
        col.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        val buttons = LinearLayout(service).apply { orientation = LinearLayout.HORIZONTAL }
        buttons.addView(button("또 물어볼래요", Tokens.ACTION, Tokens.PAPER, small = true) { onAgain?.invoke() },
            LinearLayout.LayoutParams(0, dp(Tokens.TOUCH_MIN), 1f).apply { marginEnd = dp(Tokens.BUTTON_GAP) })
        buttons.addView(button("끝내기", Tokens.PAPER, Tokens.INK, stroke = Tokens.INK, small = true) { onStop?.invoke() },
            LinearLayout.LayoutParams(0, dp(Tokens.TOUCH_MIN), 1f))
        col.addView(buttons, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })
        sheet = add(col, aboveNavBar(params(MATCH, WRAP, Gravity.BOTTOM, touchable = true)))
    }

    /** 흰 바탕 + 위쪽 검정 선. 아래쪽은 휴대폰 내비게이션 바만큼 띄운다. */
    private fun sheetContainer(orientation: Int) = LinearLayout(service).apply {
        this.orientation = orientation
        setPadding(dp(16), dp(14), dp(16), dp(14))
        // 흰 바탕 + 위쪽 검정 3dp 선
        background = android.graphics.drawable.LayerDrawable(
            arrayOf<android.graphics.drawable.Drawable>(
                GradientDrawable().apply { setColor(Tokens.INK) },
                GradientDrawable().apply { setColor(Tokens.PAPER) },
            )
        ).apply { setLayerInset(1, 0, dp(Tokens.BORDER), 0, 0) }
    }

    // ---------------------------------------------------------------- 작은 부품

    private fun text(s: String, sp: Float, bold: Boolean, color: Int) = TextView(service).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        setLineSpacing(0f, 1.4f)
        typeface = weight(if (bold) 700 else 500)
        // 한국어를 어절 단위로 줄바꿈한다 ("드/리려면" 방지).
        if (Build.VERSION.SDK_INT >= 33) {
            lineBreakWordStyle = android.graphics.text.LineBreakConfig.LINE_BREAK_WORD_STYLE_PHRASE
        }
    }

    /** 굵기 500/700. Android 9 미만은 보통/굵게 두 가지뿐이라 500 도 굵게 보여 준다(가는 글꼴 금지). */
    private fun weight(w: Int): android.graphics.Typeface =
        if (Build.VERSION.SDK_INT >= 28) android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, w, false)
        else android.graphics.Typeface.DEFAULT_BOLD

    private fun box(fill: Int, stroke: Int? = null, radius: Int = Tokens.RADIUS_BUTTON) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radius).toFloat()
        if (stroke != null) setStroke(dp(Tokens.BORDER), stroke)
    }

    /** design-policy 3장: 누르면 바탕이 검정으로, 짧은 진동. */
    private fun button(
        label: String, fill: Int, textColor: Int, stroke: Int? = null, small: Boolean = false, onClick: () -> Unit,
    ) =
        TextView(service).apply {
            text = label
            gravity = Gravity.CENTER
            // small: 두 단추를 나란히 놓을 때 (24sp, 최소 글자 22sp 이상)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (small) Tokens.TEXT_BODY else Tokens.TEXT_BUTTON)
            typeface = weight(700)
            setTextColor(android.content.res.ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_pressed), intArrayOf()),
                intArrayOf(Tokens.PAPER, textColor),
            ))
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_pressed), box(Tokens.INK))
                addState(intArrayOf(), box(fill, stroke))
            }
            minHeight = dp(Tokens.TOUCH_MIN)
            isClickable = true
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                onClick()
            }
        }

    private fun buttonLp() = LinearLayout.LayoutParams(MATCH, dp(Tokens.BUTTON_HEIGHT))

    private companion object {
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }
}
