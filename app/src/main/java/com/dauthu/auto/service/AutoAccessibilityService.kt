package com.dauthu.auto.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.random.Random

class AutoAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: AutoAccessibilityService? = null
            private set

        private val _connected = MutableStateFlow(false)
        val connected: StateFlow<Boolean> = _connected.asStateFlow()
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _connected.value = true
        AutoStateBus.log("Đã kết nối dịch vụ cảm ứng (Accessibility)")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Not needed; we drive actions via MediaProjection + GestureDescription
    }

    override fun onInterrupt() {
        AutoStateBus.log("Dịch vụ cảm ứng tạm gián đoạn")
    }

    override fun onDestroy() {
        instance = null
        _connected.value = false
        super.onDestroy()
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
}
