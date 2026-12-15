package com.dauthu.auto.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.dauthu.auto.R
import com.dauthu.auto.model.ConfigStore
import com.dauthu.auto.model.Element
import com.dauthu.auto.model.Role
import com.dauthu.auto.vision.LayoutGeometry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Floating draggable control pill + toggleable live Calibration Grid Overlay
 * displayed on top of the game so the user can start/stop Auto, trigger a single
 * stage arrangement, or visually verify 5x5 grid & tray alignment on any device.
 */
class FloatingControlService : Service() {

    companion object {
        private const val CHANNEL_ID = "dauthu_overlay_channel"
        private const val NOTIF_ID = 1002

        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running.asStateFlow()
    }

    private lateinit var windowManager: WindowManager
    private lateinit var engine: AutomationEngine
    private lateinit var configStore: ConfigStore
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var pillView: View? = null
    private var pillParams: WindowManager.LayoutParams? = null
    private var gridOverlayView: CalibrationOverlayView? = null

    private var statusText: TextView? = null
    private var playPauseBtn: TextView? = null
    private var gridToggleBtn: TextView? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        configStore = ConfigStore(this)
        engine = AutomationEngine(this)

        createChannel()
        val notif = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }

        showFloatingPill()
        observeEngineStatus()
        _running.value = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    private fun observeEngineStatus() {
        uiScope.launch {
            AutoStateBus.status.collect { st ->
                val stageStr = st.currentStage?.toString() ?: "--"
                val formStr = if (st.formationTotal > 0) " F${st.formationIndex + 1}/${st.formationTotal}" else ""
                statusText?.text = "$stageStr$formStr"
                playPauseBtn?.text = if (st.isRunning) "⏸" else "▶"
                playPauseBtn?.setTextColor(
                    if (st.isRunning) Color.parseColor("#FBBF24") else Color.parseColor("#34D399")
                )
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showFloatingPill() {
        val dp = resources.displayMetrics.density
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((10 * dp).toInt(), (6 * dp).toInt(), (10 * dp).toInt(), (6 * dp).toInt())
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E6111827"))
                cornerRadius = 28 * dp
                setStroke((1.5f * dp).toInt(), Color.parseColor("#34D399"))
            }
        }

        val dragHandle = TextView(this).apply {
            text = "⋮⋮"
            textSize = 14f
            setTextColor(Color.parseColor("#9CA3AF"))
            setPadding((4 * dp).toInt(), 0, (6 * dp).toInt(), 0)
        }

        statusText = TextView(this).apply {
            text = "--"
            textSize = 12f
            setTextColor(Color.WHITE)
            setPadding(0, 0, (8 * dp).toInt(), 0)
        }

        playPauseBtn = makeIconButton("▶", "#34D399", dp) {
            if (AutoStateBus.status.value.isRunning) {
                engine.stopLoop()
            } else {
                engine.startLoop()
            }
        }

        val arrangeOnceBtn = makeIconButton("⚡", "#38BDF8", dp) {
            engine.arrangeCurrentStageOnce(startBattleAfter = false, advanceToNextForm = false)
        }

        val nextFormBtn = makeIconButton("⏭", "#F59E0B", dp) {
            engine.arrangeCurrentStageOnce(startBattleAfter = false, advanceToNextForm = true)
        }

        gridToggleBtn = makeIconButton("⊞", "#A78BFA", dp) {
            toggleCalibrationOverlay()
        }

        val closeBtn = makeIconButton("✕", "#F87171", dp) {
            engine.stopLoop()
            stopSelf()
        }

        container.addView(dragHandle)
        container.addView(statusText)
        container.addView(playPauseBtn)
        container.addView(arrangeOnceBtn)
        container.addView(nextFormBtn)
        container.addView(gridToggleBtn)
        container.addView(closeBtn)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (16 * dp).toInt()
            y = (160 * dp).toInt()
        }

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        val dragListener = View.OnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - touchX).toInt()
                    params.y = initialY + (event.rawY - touchY).toInt()
                    windowManager.updateViewLayout(container, params)
                    true
                }
                else -> abs(event.rawX - touchX) > 10 || abs(event.rawY - touchY) > 10
            }
        }
        dragHandle.setOnTouchListener(dragListener)
        statusText?.setOnTouchListener(dragListener)

        pillView = container
        pillParams = params
        windowManager.addView(container, params)
    }

    private fun makeIconButton(label: String, colorHex: String, dp: Float, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 15f
            setTextColor(Color.parseColor(colorHex))
            setPadding((8 * dp).toInt(), (4 * dp).toInt(), (8 * dp).toInt(), (4 * dp).toInt())
            setOnClickListener { onClick() }
        }

    private fun toggleCalibrationOverlay() {
        val existing = gridOverlayView
        if (existing != null) {
            windowManager.removeView(existing)
            gridOverlayView = null
            gridToggleBtn?.setTextColor(Color.parseColor("#A78BFA"))
            return
        }

        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)
        val geo = LayoutGeometry(metrics.widthPixels, metrics.heightPixels, metrics.density, configStore.load())
        val view = CalibrationOverlayView(this, geo)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        windowManager.addView(view, params)
        gridOverlayView = view
        gridToggleBtn?.setTextColor(Color.parseColor("#34D399"))
        AutoStateBus.log("Đang hiện khung căn chỉnh 5x5 (trạng thái bộ lọc mở rộng)")
    }

    override fun onDestroy() {
        engine.stopLoop()
        uiScope.cancel()
        gridOverlayView?.let { runCatching { windowManager.removeView(it) } }
        pillView?.let { runCatching { windowManager.removeView(it) } }
        gridOverlayView = null
        pillView = null
        _running.value = false
        super.onDestroy()
    }

    private fun createChannel() {
        val mgr = getSystemService(NotificationManager::class.java)
        mgr.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Thanh điều khiển nổi", NotificationManager.IMPORTANCE_LOW)
        )
    }

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Thanh điều khiển Đấu Thú Auto")
            .setContentText("Chạm ▶ để tự động xếp đội hình & đi map.")
            .setOngoing(true)
            .build()

    private class CalibrationOverlayView(
        context: Context,
        private val geo: LayoutGeometry
    ) : View(context) {
        private val greenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CC00FF88")
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        private val cyanPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CC00D4FF")
            style = Paint.Style.STROKE
            strokeWidth = 3.5f
        }
        private val yellowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#DDFFD700")
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        private val redPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#DDFF2E63")
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            // Stage OCR box
            val sb = geo.stageBadgeRect()
            canvas.drawRect(sb.left, sb.top, sb.right, sb.bottom, redPaint)

            // 5x5 board cells (expanded mode)
            for (r in 0..4) {
                for (c in 0..4) {
                    val cell = geo.boardCellRect(r, c, filterExpanded = true)
                    canvas.drawRect(cell.left, cell.top, cell.right, cell.bottom, greenPaint)
                }
            }

            // 2x5 tray cards (expanded mode)
            for (r in 0..1) {
                for (c in 0..4) {
                    val card = geo.trayCardRect(r, c, filterExpanded = true)
                    canvas.drawRect(card.left, card.top, card.right, card.bottom, cyanPaint)
                }
            }

            // Clear all button & filter dots
            val clear = geo.clearAllButton(filterExpanded = true)
            canvas.drawCircle(clear.x, clear.y, 26f, redPaint)

            for (role in Role.entries) {
                val p = geo.roleFilterButton(role)
                canvas.drawCircle(p.x, p.y, 22f, yellowPaint)
            }
            for (el in Element.entries) {
                val p = geo.elementFilterButton(el)
                canvas.drawCircle(p.x, p.y, 22f, yellowPaint)
            }
        }
    }
}
