package kr.dowajwo.app.a11y

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kr.dowajwo.app.overlay.OverlayController

/**
 * F1 화면 구조 읽기 + F4 화면 위 안내 그리기.
 *
 * - 화면에 있는 글자·단추 위치를 읽어 [ScreenSnapshot] 으로 만든다.
 * - 어르신이 무언가를 누르면 [onUserAction] 으로 알린다 (다음 단계 안내용).
 * - 안내 동그라미는 이 서비스의 창(TYPE_ACCESSIBILITY_OVERLAY)으로 그린다.
 *   일반 '다른 앱 위 표시' 창과 달리 아래 앱으로 가는 터치를 막지 않는다(Android 12+).
 * - 대신 누르는 기능(제스처)은 쓰지 않는다 (PRD 8장).
 */
class GuideAccessibilityService : AccessibilityService() {

    lateinit var overlay: OverlayController
        private set

    /** 어르신이 화면의 무언가를 눌렀거나 화면이 바뀌었을 때. 도움 서비스가 설정한다. */
    @Volatile var onUserAction: ((kind: UserAction) -> Unit)? = null

    enum class UserAction { Clicked, ScreenChanged }

    override fun onServiceConnected() {
        super.onServiceConnected()
        overlay = OverlayController(this)
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString()
        if (pkg == packageName) return // 우리 앱이 그린 창은 무시
        val listener = onUserAction ?: return
        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_CLICKED -> listener(UserAction.Clicked)
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> listener(UserAction.ScreenChanged)
        }
    }

    override fun onInterrupt() {}

    /**
     * 이 서비스가 끊겼을 때 (어르신이 설정에서 끄거나, 시스템이 다시 시작할 때).
     * 끊긴 뒤에는 안내 창을 그릴 수 없으므로 도움 서비스가 도움을 끝내야 한다.
     */
    @Volatile var onDisconnected: (() -> Unit)? = null

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    private fun disconnect() {
        if (instance === this) instance = null
        if (::overlay.isInitialized) overlay.clearAll()
        onUserAction = null
        onDisconnected?.let { onDisconnected = null; it() }
    }

    /** 지금 화면을 읽는다. 우리 앱이 띄운 안내 창은 빼고 읽는다. */
    fun snapshot(): ScreenSnapshot {
        val (w, h) = screenSize()
        val out = ArrayList<ScreenNode>(128)
        var topPackage: String? = null
        val roots = windows
            .filter { it.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY }
            .mapNotNull { it.root }
            .ifEmpty { listOfNotNull(rootInActiveWindow) }
        for (root in roots) {
            if (root.packageName?.toString() == packageName) continue
            if (topPackage == null && root.packageName != null) topPackage = root.packageName.toString()
            collect(root, out, depth = 0)
            if (out.size >= MAX_NODES) break
        }
        return ScreenSnapshot(topPackage, out, w, h)
    }

    private fun collect(node: AccessibilityNodeInfo, out: MutableList<ScreenNode>, depth: Int) {
        if (out.size >= MAX_NODES || depth > MAX_DEPTH) return
        if (!node.isVisibleToUser) return
        val text = listOfNotNull(node.text, node.contentDescription)
            .joinToString(" ") { it.toString().trim() }
            .trim()
        val hint = if (Build.VERSION.SDK_INT >= 26) node.hintText?.toString() else null
        if (text.isNotEmpty() || node.isClickable || node.isEditable || node.isPassword) {
            val r = Rect().also { node.getBoundsInScreen(it) }
            if (!r.isEmpty) {
                out += ScreenNode(
                    text = text,
                    bounds = r,
                    clickable = node.isClickable,
                    editable = node.isEditable,
                    password = node.isPassword,
                    viewId = node.viewIdResourceName,
                    hint = hint,
                )
            }
        }
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { collect(it, out, depth + 1) }
        }
    }

    fun screenSize(): Pair<Int, Int> {
        val wm = getSystemService(WindowManager::class.java)
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.currentWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val m = DisplayMetrics()
            @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(m)
            m.widthPixels to m.heightPixels
        }
    }

    companion object {
        private const val MAX_NODES = 400
        private const val MAX_DEPTH = 40

        /** 켜져 있을 때만 값이 있다. */
        @Volatile var instance: GuideAccessibilityService? = null
            private set
    }
}
