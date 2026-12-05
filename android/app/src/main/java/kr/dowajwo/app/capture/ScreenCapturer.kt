package kr.dowajwo.app.capture

import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.HandlerThread
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * F1 실시간 화면 인식: 화면을 1초에 1장, 낮은 해상도 JPEG 로 만든다 (PRD 6장 통신).
 * Live API 권장 크기에 맞춰 긴 변을 768px 이하로 줄인다.
 *
 * 화면 이미지는 [onFrame] 이 끝나면 바로 버린다. 파일로 저장하지 않는다.
 */
class ScreenCapturer(
    private val projection: MediaProjection,
    private val screenWidth: Int,
    private val screenHeight: Int,
    private val densityDpi: Int,
    /** 캡처 스레드에서 불린다. 수정 가능한 비트맵과 (화면 픽셀 → 비트맵 픽셀) 비율을 받는다. */
    private val onFrame: (frame: Bitmap, scale: Float) -> Unit,
    /** 가린 뒤 만든 JPEG. */
    private val onJpeg: (ByteArray) -> Unit,
    /** 휴대폰 쪽에서 화면 공유를 끊었을 때. */
    private val onProjectionStopped: () -> Unit,
) {
    private val thread = HandlerThread("screen-capture").apply { start() }
    private val handler = Handler(thread.looper)

    private val scale: Float = MAX_SIDE.toFloat() / max(screenWidth, screenHeight)
    private val w = (screenWidth * scale).roundToInt()
    private val h = (screenHeight * scale).roundToInt()

    private val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
    private var display: VirtualDisplay? = null
    @Volatile private var paused = false
    @Volatile private var running = false

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            if (running) {
                stop()
                onProjectionStopped()
            }
        }
    }

    fun start() {
        // Android 14+: 화면을 만들기 전에 콜백을 먼저 등록해야 한다.
        projection.registerCallback(projectionCallback, handler)
        display = projection.createVirtualDisplay(
            "dowajwo-capture", w, h, densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface, null, handler,
        )
        running = true
        handler.postDelayed(tick, INTERVAL_MS)
    }

    /** 위험 단계 등에서 잠시 보내지 않는다. */
    fun setPaused(value: Boolean) { paused = value }

    /** 지금 바로 한 장 더 (어르신이 누른 직후 새 화면을 빨리 보여주려고). */
    fun captureSoon(delayMs: Long = 600) {
        handler.postDelayed({ grab() }, delayMs)
    }

    fun stop() {
        if (!running) return
        running = false
        handler.removeCallbacksAndMessages(null)
        display?.release()
        display = null
        reader.close()
        projection.unregisterCallback(projectionCallback)
        projection.stop()
        thread.quitSafely()
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            grab()
            handler.postDelayed(this, INTERVAL_MS)
        }
    }

    private fun grab() {
        if (!running || paused) return
        val image = reader.acquireLatestImage() ?: return
        val bitmap: Bitmap
        try {
            val plane = image.planes[0]
            val rowPadding = plane.rowStride - plane.pixelStride * w
            val padded = Bitmap.createBitmap(w + rowPadding / plane.pixelStride, h, Bitmap.Config.ARGB_8888)
            padded.copyPixelsFromBuffer(plane.buffer)
            // 가림 처리를 위해 수정 가능한 비트맵이어야 한다.
            bitmap = if (padded.width == w) padded else {
                val cropped = Bitmap.createBitmap(padded, 0, 0, w, h)
                cropped.copy(Bitmap.Config.ARGB_8888, true).also { cropped.recycle(); padded.recycle() }
            }
        } finally {
            image.close()
        }
        try {
            onFrame(bitmap, scale)
            val out = ByteArrayOutputStream(64 * 1024)
            bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            onJpeg(out.toByteArray())
        } finally {
            bitmap.recycle()
        }
    }

    companion object {
        private const val MAX_SIDE = 768
        private const val INTERVAL_MS = 1000L
        private const val JPEG_QUALITY = 60
    }
}
