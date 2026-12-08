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
 * - 위쪽 띠 "화면을 같이 보는 중" (터치 통과)
 * - 동그라미·화살표 (화면 전체, 터치 통과)
 * - 안내 글자 띠 (터치 통과)
 * - "그만" 작은 단추 (누를 수 있음)
 * - 아래쪽 띠: 듣는 중 / 생각 중 / 다시 연결 중 / 다 됐음 (누를 수 있음, 화면을 적게 가리게 한 줄)
 * - 빨강 멈춤 화면 (화면 전체, 누를 수 있음)
 *
 * 메인 스레드에서만 부른다.
 */
class OverlayController(private val service: AccessibilityService) {

    var onStop: (() -> Unit)? = null
    var onAgain: (() -> Unit)? = null
    var onDangerAcknowledged: (() -> Unit)? = null

    private val wm = service.getSystemService(WindowManager::class.java)
    private val density = service.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    private var statusBand: View? = null
    private var guide: GuideView? = null
    private var banner: View? = null
    private var stopMini: View? = null
    private var sheet: View? = null
    private var danger: View? = null

    /** 상태에 맞게 표시를 바꾼다. [target] 은 Guiding 일 때 동그라미를 그릴 곳(화면 좌표). */
    fun render(state: SessionState, target: RectF?) {
        when (state) {
            SessionState.Idle -> clearAll()
            SessionState.Starting -> {
                removeGuide(); removeDanger(); removeSheet()
                ensureStatusBand()
            }
            SessionState.Listening -> showSheet(text = "말씀하세요", mic = true)
            SessionState.Thinking -> showSheet(text = "화면을 보고 있어요", mic = false)
            SessionState.Reconnecting -> showSheet(text = "다시 연결하고 있어요", mic = false)
            is SessionState.Guiding -> {
                removeSheet(); removeDanger()
                ensureStatusBand()
                ensureGuide().show(target)
                showBanner(state.sentence, targetInUpperHalf = target?.let { it.centerY() < screenHeight() / 2f } ?: false)
                ensureStopMini()
            }
            is SessionState.Done -> showDoneSheet(state.sentence)
            SessionState.Danger -> showDanger()
        }
    }

    fun clearAll() {
        removeGuide(); removeSheet(); removeDanger()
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

    private fun removeSheet() { sheet = remove(sheet) }
    private fun removeDanger() { danger = remove(danger) }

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

    // ---------------------------------------------------------------- 위쪽 띠

    private fun ensureStatusBand() {
        if (statusBand != null) return
        val tv = text("화면을 같이 보는 중", Tokens.TEXT_MIN, bold = true, color = Tokens.PAPER).apply {
            gravity = Gravity.CENTER
            setBackgroundColor(Tokens.ACTION)
            setPadding(0, dp(8), 0, dp(8))
        }
        statusBand = add(tv, params(MATCH, WRAP, Gravity.TOP, touchable = false))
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
            y = if (targetInUpperHalf) dp(Tokens.TOUCH_MIN + 32) + navBarInset() else dp(56)
        }
        val frame = FrameLayout(service).apply {
            setPadding(dp(12), 0, dp(12), 0)
            addView(tv, FrameLayout.LayoutParams(MATCH, WRAP))
        }
        banner = add(frame, p)
    }

    private fun ensureStopMini() {
        if (stopMini != null) return
        val b = button("그만", Tokens.STOP, Tokens.PAPER) { onStop?.invoke() }
        val p = params(dp(112), dp(Tokens.TOUCH_MIN), Gravity.BOTTOM or Gravity.END, touchable = true).apply {
            x = dp(12); y = dp(16) + navBarInset()
        }
        stopMini = add(b, p)
    }

    // ---------------------------------------------------------------- 아래쪽 띠

    /**
     * 듣는 중 / 생각 중 / 다시 연결 중: 아래쪽 한 줄 띠 [마이크] [글자] [그만].
     * 이 띠도 AI에게 가는 화면에 찍히므로, 막힌 앱 화면을 되도록 적게 가린다.
     */
    private fun showSheet(text: String, mic: Boolean) {
        removeGuide(); removeDanger(); removeSheet()
        ensureStatusBand()
        val row = sheetContainer(LinearLayout.HORIZONTAL).apply { gravity = Gravity.CENTER_VERTICAL }
        if (mic) {
            val circle = FrameLayout(service).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Tokens.ACTION) }
                addView(ImageView(service).apply { setImageResource(R.drawable.ic_mic) },
                    FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER))
            }
            row.addView(circle, LinearLayout.LayoutParams(dp(Tokens.TOUCH_MIN), dp(Tokens.TOUCH_MIN)).apply { marginEnd = dp(12) })
        }
        row.addView(text(text, Tokens.TEXT_BODY, bold = true, color = Tokens.INK),
            LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = dp(12) })
        row.addView(button("그만", Tokens.STOP, Tokens.PAPER) { onStop?.invoke() },
            LinearLayout.LayoutParams(dp(112), dp(Tokens.TOUCH_MIN)))
        sheet = add(row, params(MATCH, WRAP, Gravity.BOTTOM, touchable = true))
    }

    /** 다 됐음: 한 줄 문장 + 단추 두 개를 나란히. */
    private fun showDoneSheet(sentence: String) {
        removeGuide(); removeDanger(); removeSheet()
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
        sheet = add(col, params(MATCH, WRAP, Gravity.BOTTOM, touchable = true))
    }

    /** 흰 바탕 + 위쪽 검정 선. 아래쪽은 휴대폰 내비게이션 바만큼 띄운다. */
    private fun sheetContainer(orientation: Int) = LinearLayout(service).apply {
        this.orientation = orientation
        setPadding(dp(16), dp(14), dp(16), dp(14) + navBarInset())
        // 흰 바탕 + 위쪽 검정 3dp 선
        background = android.graphics.drawable.LayerDrawable(
            arrayOf<android.graphics.drawable.Drawable>(
                GradientDrawable().apply { setColor(Tokens.INK) },
                GradientDrawable().apply { setColor(Tokens.PAPER) },
            )
        ).apply { setLayerInset(1, 0, dp(Tokens.BORDER), 0, 0) }
    }

    // ---------------------------------------------------------------- 빨강 멈춤 화면

    private fun showDanger() {
        removeGuide(); removeSheet()
        statusBand = remove(statusBand)
        if (danger != null) return
        val col = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Tokens.STOP)
            setPadding(dp(Tokens.SCREEN_PADDING_H), dp(64), dp(Tokens.SCREEN_PADDING_H), dp(48) + navBarInset())
        }
        col.addView(ImageView(service).apply { setImageResource(R.drawable.ic_hand) }, LinearLayout.LayoutParams(dp(96), dp(96)))
        col.addView(text("여기서\n멈추세요", Tokens.TEXT_TITLE, bold = true, color = Tokens.PAPER),
            LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(Tokens.GAP) })
        col.addView(text("이 단계는 가족이나\n은행에 확인하세요.", Tokens.TEXT_GUIDE, bold = false, color = Tokens.PAPER),
            LinearLayout.LayoutParams(MATCH, 0, 1f).apply { topMargin = dp(Tokens.GAP) })
        col.addView(button("알겠어요", Tokens.PAPER, Tokens.INK) {
            // 도움이 이미 끝났더라도 멈춤 화면은 반드시 닫힌다.
            removeDanger()
            onDangerAcknowledged?.invoke()
        }, buttonLp())
        danger = add(col, params(MATCH, MATCH, Gravity.TOP, touchable = true))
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
