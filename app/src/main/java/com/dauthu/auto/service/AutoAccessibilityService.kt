package com.dauthu.auto.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Path
import android.os.Build
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import androidx.annotation.RequiresApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.random.Random

class AutoAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: AutoAccessibilityService? = null
            private set

        private val _connected = MutableStateFlow(false)
        val connected: StateFlow<Boolean> = _connected.asStateFlow()

        fun supportsNativeScreenshot(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
    }

    private val shotMutex = Mutex()

    @Volatile
    private var lastShotAtMs: Long = 0L

    /**
     * Waits out Android 11+'s ~1s screenshot rate-limit BEFORE hiding the floating overlay pill,
     * so the pill only blinks out for the ~100ms of the actual capture instead of >1 second.
     */
    suspend fun awaitScreenshotCooldown() {
        val elapsed = SystemClock.elapsedRealtime() - lastShotAtMs
        if (lastShotAtMs > 0L && elapsed in 0..1060L) {
            delay(1080L - elapsed)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _connected.value = true
        AutoStateBus.log("Đã kết nối dịch vụ cảm ứng (Accessibility)")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Not needed; automation is driven on-demand by AutomationEngine
    }

    override fun onInterrupt() {
        AutoStateBus.log("Dịch vụ cảm ứng tạm gián đoạn")
    }

    override fun onDestroy() {
        instance = null
        _connected.value = false
        super.onDestroy()
    }

    fun getScreenMetrics(): Triple<Int, Int, Float> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            Triple(bounds.width(), bounds.height(), resources.displayMetrics.density)
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(metrics)
            Triple(metrics.widthPixels, metrics.heightPixels, metrics.density)
        }
    }

    /**
     * Captures a single software ARGB_8888 screenshot on Android 11+ without MediaProjection
     * (no persistent screen-recording status icon!). Respects Android's ~1s rate limit.
     */
    @RequiresApi(Build.VERSION_CODES.R)
    suspend fun takeScreenshotBitmap(): Bitmap? = shotMutex.withLock {
        val elapsed = SystemClock.elapsedRealtime() - lastShotAtMs
        if (lastShotAtMs > 0L && elapsed in 0..1050L) {
            delay(1080L - elapsed)
        }
        val (firstBmp, errCode) = captureSingleNativeShot()
        if (firstBmp != null) return@withLock firstBmp

        if (errCode == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
            delay(400L)
            val (retryBmp, retryErr) = captureSingleNativeShot()
            if (retryBmp == null && retryErr != null) {
                AutoStateBus.log("Chụp màn hình thất bại (mã lỗi $retryErr)")
            }
            return@withLock retryBmp
        }

        if (errCode != null) {
            val detail = when (errCode) {
                ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS -> "chưa cấp quyền Trợ năng"
                ERROR_TAKE_SCREENSHOT_INVALID_DISPLAY -> "màn hình không hợp lệ"
                else -> "mã $errCode"
            }
            AutoStateBus.log("Chụp màn hình thất bại ($detail)")
        }
        null
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun captureSingleNativeShot(): Pair<Bitmap?, Int?> {
        return withTimeoutOrNull(4500L) {
            suspendCancellableCoroutine<Pair<Bitmap?, Int?>> { cont ->
                try {
                    takeScreenshot(
                        Display.DEFAULT_DISPLAY,
                        mainExecutor,
                        object : TakeScreenshotCallback {
                            override fun onSuccess(screenshot: ScreenshotResult) {
                                lastShotAtMs = SystemClock.elapsedRealtime()
                                val soft = try {
                                    val hw = Bitmap.wrapHardwareBuffer(
                                        screenshot.hardwareBuffer,
                                        screenshot.colorSpace
                                    )
                                    val copy = hw?.copy(Bitmap.Config.ARGB_8888, false)
                                    hw?.recycle()
                                    copy
                                } catch (_: Exception) {
                                    null
                                } finally {
                                    runCatching { screenshot.hardwareBuffer.close() }
                                }
                                if (cont.isActive) {
                                    cont.resume(soft to null)
                                } else {
                                    soft?.recycle()
                                }
                            }

                            override fun onFailure(errorCode: Int) {
                                lastShotAtMs = SystemClock.elapsedRealtime()
                                if (cont.isActive) cont.resume(null to errorCode)
                            }
                        }
                    )
                } catch (_: Exception) {
                    if (cont.isActive) cont.resume(null to -1)
                }
            }
        } ?: (null to null)
    }

    suspend fun tap(x: Float, y: Float, holdMs: Long = 55L): Boolean {
        val jx = x + Random.nextFloat() * 4f - 2f
        val jy = y + Random.nextFloat() * 4f - 2f
        val path = Path().apply {
            moveTo(jx.coerceAtLeast(1f), jy.coerceAtLeast(1f))
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, holdMs.coerceAtLeast(25L))
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchAwait(gesture)
    }

    suspend fun drag(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Long = 320L
    ): Boolean {
        val sx = (x1 + Random.nextFloat() * 4f - 2f).coerceAtLeast(1f)
        val sy = (y1 + Random.nextFloat() * 4f - 2f).coerceAtLeast(1f)
        val ex = (x2 + Random.nextFloat() * 4f - 2f).coerceAtLeast(1f)
        val ey = (y2 + Random.nextFloat() * 4f - 2f).coerceAtLeast(1f)

        val midX = (sx + ex) * 0.5f + (Random.nextFloat() * 8f - 4f)
        val midY = (sy + ey) * 0.5f + (Random.nextFloat() * 8f - 4f)

        val path = Path().apply {
            moveTo(sx, sy)
            quadTo(midX, midY, ex, ey)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(150L, 900L))
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchAwait(gesture)
    }

    private suspend fun dispatchAwait(gesture: GestureDescription): Boolean =
        withTimeoutOrNull(3500L) {
            suspendCancellableCoroutine { cont ->
                val ok = dispatchGesture(
                    gesture,
                    object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(true)
                        }

                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(false)
                        }
                    },
                    null
                )
                if (!ok && cont.isActive) {
                    cont.resume(false)
                }
            }
        } ?: false
}
