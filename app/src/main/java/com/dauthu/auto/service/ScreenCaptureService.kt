package com.dauthu.auto.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.content.IntentCompat
import com.dauthu.auto.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class ScreenCaptureService : Service() {

    companion object {
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        private const val CHANNEL_ID = "dauthu_capture_channel"
        private const val NOTIF_ID = 1001

        @Volatile
        var instance: ScreenCaptureService? = null
            private set

        private val _active = MutableStateFlow(false)
        val active: StateFlow<Boolean> = _active.asStateFlow()
    }

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var handlerThread: HandlerThread? = null
    private var handler: Handler? = null
    private val frameLock = Any()
    private var lastCapturedFrame: Bitmap? = null

    var captureWidth: Int = 1080
        private set
    var captureHeight: Int = 2280
        private set
    var captureDensity: Float = 3f
        private set

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel()
        val notif = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, notif)
        }

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        val resultData: Intent? = intent?.let {
            IntentCompat.getParcelableExtra(it, EXTRA_RESULT_DATA, Intent::class.java)
        }

        if (resultCode != 0 && resultData != null) {
            startProjection(resultCode, resultData)
        } else {
            AutoStateBus.log("Không có quyền chụp màn hình (MediaProjection)")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startProjection(resultCode: Int, data: Intent) {
        stopProjection()

        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val densityDpi: Int
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            captureWidth = bounds.width()
            captureHeight = bounds.height()
            captureDensity = resources.displayMetrics.density
            densityDpi = resources.displayMetrics.densityDpi
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(metrics)
            captureWidth = metrics.widthPixels
            captureHeight = metrics.heightPixels
            captureDensity = metrics.density
            densityDpi = metrics.densityDpi
        }

        handlerThread = HandlerThread("ScreenCaptureThread").apply { start() }
        handler = Handler(handlerThread!!.looper)

        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val proj = mgr.getMediaProjection(resultCode, data) ?: run {
            AutoStateBus.log("Không khởi tạo được MediaProjection")
            stopSelf()
            return
        }
        mediaProjection = proj

        proj.registerCallback(
            object : MediaProjection.Callback() {
                override fun onStop() {
                    AutoStateBus.log("MediaProjection đã dừng")
                    _active.value = false
                    stopSelf()
                }
            },
            handler
        )

        imageReader = ImageReader.newInstance(captureWidth, captureHeight, PixelFormat.RGBA_8888, 2)
        virtualDisplay = proj.createVirtualDisplay(
            "DauThuCapture",
            captureWidth,
            captureHeight,
            densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader!!.surface,
            null,
            handler
        )

        instance = this
        _active.value = true
        AutoStateBus.log("Đã bật chụp màn hình (${captureWidth}x${captureHeight})")
    }

    /**
     * Captures the latest frame as an ARGB_8888 Bitmap (caller should recycle when done).
     */
    fun captureBitmap(): Bitmap? {
        val reader = imageReader ?: return null
        val image = try {
            reader.acquireLatestImage()
        } catch (_: Exception) {
            null
        }
        if (image == null) {
            // Static screen produced no new frame since last read -> return cached copy
            return synchronized(frameLock) {
                lastCapturedFrame?.takeIf { !it.isRecycled }?.copy(Bitmap.Config.ARGB_8888, false)
            }
        }

        val fresh = try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * captureWidth
            val paddedWidth = captureWidth + rowPadding / pixelStride

            val raw = Bitmap.createBitmap(paddedWidth, captureHeight, Bitmap.Config.ARGB_8888)
            raw.copyPixelsFromBuffer(buffer)
            if (paddedWidth == captureWidth) {
                raw
            } else {
                val cropped = Bitmap.createBitmap(raw, 0, 0, captureWidth, captureHeight)
                raw.recycle()
                cropped
            }
        } catch (_: Exception) {
            null
        } finally {
            image.close()
        }

        if (fresh != null) {
            synchronized(frameLock) {
                lastCapturedFrame?.recycle()
                lastCapturedFrame = fresh.copy(Bitmap.Config.ARGB_8888, false)
            }
        }
        return fresh
    }

    private fun stopProjection() {
        synchronized(frameLock) {
            lastCapturedFrame?.recycle()
            lastCapturedFrame = null
        }
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null
        mediaProjection?.stop()
        mediaProjection = null
        handlerThread?.quitSafely()
        handlerThread = null
        handler = null
    }

    override fun onDestroy() {
        stopProjection()
        instance = null
        _active.value = false
        super.onDestroy()
    }

    private fun createChannel() {
        val mgr = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Chụp màn hình Auto Form",
            NotificationManager.IMPORTANCE_LOW
        )
        mgr.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Đấu Thú Auto Form đang hoạt động")
            .setContentText("Đang theo dõi màn hình game để tự xếp đội hình.")
            .setOngoing(true)
            .build()
}
