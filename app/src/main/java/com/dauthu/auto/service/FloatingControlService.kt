package com.dauthu.auto.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.dauthu.auto.R
import com.dauthu.auto.model.AutoConfig
import com.dauthu.auto.model.ConfigStore
import com.dauthu.auto.model.Element
import com.dauthu.auto.model.Role
import com.dauthu.auto.vision.LayoutGeometry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference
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

        @Volatile
        private var activeRef: WeakReference<FloatingControlService>? = null

        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running.asStateFlow()

        /**
         * Temporarily hides both the floating pill AND any active calibration grid overlay
         * while taking a screenshot so neither blocks OCR, enemy preview, or 5x5 matching.
         */
        suspend fun <T> withPillHidden(block: suspend () -> T): T {
            val svc = activeRef?.get() ?: return block()
            var restoreGrid = false
            withContext(Dispatchers.Main) {
                svc.pillView?.visibility = View.INVISIBLE
                val grid = svc.gridOverlayView
                if (grid != null && grid.visibility == View.VISIBLE) {
                    restoreGrid = true
                    grid.visibility = View.INVISIBLE
                }
            }
            delay(55)
            return try {
                block()
            } finally {
                // NonCancellable guarantees the pill ALWAYS reappears even if the coroutine is cancelled mid-capture
                withContext(Dispatchers.Main + NonCancellable) {
                    svc.pillView?.visibility = View.VISIBLE
                    if (restoreGrid) {
                        svc.gridOverlayView?.visibility = View.VISIBLE
                    }
                }
            }
        }

        /**
         * Live-updates the calibration grid overlay if currently visible (e.g. while dragging
         * vertical offset sliders in MainActivity). Pass [overrideConfig] so unsaved slider
         * values render instantaneously without waiting for SharedPreferences persistence.
         */
        fun refreshCalibrationOverlay(overrideConfig: AutoConfig? = null) {
            val svc = activeRef?.get() ?: return
            svc.uiScope.launch {
                svc.updateCalibrationOverlayGeometry(overrideConfig)
            }
        }
    }

    private lateinit var windowManager: WindowManager
    private lateinit var engine: AutomationEngine
    private lateinit var configStore: ConfigStore
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var pillView: View? = null
    private var pillBackground: GradientDrawable? = null
    private var pillParams: WindowManager.LayoutParams? = null
    private var gridOverlayView: CalibrationOverlayView? = null
    private var gridOverlayParams: WindowManager.LayoutParams? = null

    private var statusText: TextView? = null
    private var playPauseBtn: TextView? = null
    private var gridToggleBtn: TextView? = null
    private var autoCalibrateBtn: TextView? = null
    private var collapseBtn: TextView? = null
    private var collapsibleControls: LinearLayout? = null
    private var isCollapsed: Boolean = false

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

        if (!Settings.canDrawOverlays(this)) {
            AutoStateBus.log("Chưa có quyền Hiển thị trên ứng dụng khác (Overlay)!")
            stopSelf()
            return
        }

        if (!showFloatingPill()) {
            AutoStateBus.log("Không thể hiển thị thanh điều khiển nổi")
            stopSelf()
            return
        }
        observeEngineStatus()
        activeRef = WeakReference(this)
        _running.value = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

    @SuppressLint("SetTextI18n")
    private fun observeEngineStatus() {
        val dp = resources.displayMetrics.density
        uiScope.launch {
            AutoStateBus.status.collect { st ->
                val stageStr = st.currentStage?.takeIf { it.chapter > 0 }?.toString() ?: "--"
                val formStr = if (st.formationTotal > 0) " F${st.formationIndex + 1}/${st.formationTotal}" else ""
                statusText?.text = "$stageStr$formStr"
                playPauseBtn?.text = if (st.isRunning) "⏸" else "▶"
                val accent = if (st.isRunning) Color.parseColor("#F59E0B") else Color.parseColor("#10B981")
                playPauseBtn?.setTextColor(accent)
                pillBackground?.setStroke((1.5f * dp).toInt().coerceAtLeast(2), accent)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showFloatingPill(): Boolean {
        val dp = resources.displayMetrics.density
        val pillBg = GradientDrawable().apply {
            setColor(Color.parseColor("#EB090D16"))
            cornerRadius = 28 * dp
            setStroke((1.5f * dp).toInt().coerceAtLeast(2), Color.parseColor("#10B981"))
        }
        pillBackground = pillBg

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((7 * dp).toInt(), (5 * dp).toInt(), (7 * dp).toInt(), (5 * dp).toInt())
            background = pillBg
        }

        val dragHandle = TextView(this).apply {
            text = "⋮⋮"
            textSize = 13f
            setTextColor(Color.parseColor("#64748B"))
            setPadding((4 * dp).toInt(), 0, (5 * dp).toInt(), 0)
        }

        statusText = TextView(this).apply {
            text = "--"
            textSize = 11.5f
            setTextColor(Color.parseColor("#F8FAFC"))
            setPadding((7 * dp).toInt(), (3 * dp).toInt(), (7 * dp).toInt(), (3 * dp).toInt())
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#2410B981"))
                cornerRadius = 14 * dp
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = (4 * dp).toInt()
            }
        }

        playPauseBtn = makeIconButton("▶", "#10B981", "#2210B981", dp) {
            if (AutoStateBus.status.value.isRunning) {
                engine.stopLoop()
            } else {
                engine.startLoop()
            }
        }

        val arrangeOnceBtn = makeIconButton("⚡", "#38BDF8", "#2038BDF8", dp) {
            engine.arrangeCurrentStageOnce(startBattleAfter = false, advanceToNextForm = false)
        }

        val nextFormBtn = makeIconButton("⏭", "#F59E0B", "#20F59E0B", dp) {
            engine.arrangeCurrentStageOnce(startBattleAfter = false, advanceToNextForm = true)
        }

        val scanRosterBtn = makeIconButton("🔍", "#818CF8", "#22818CF8", dp) {
            engine.scanMyRosterFromGame()
        }

        gridToggleBtn = makeIconButton("⊞", "#A78BFA", "#22A78BFA", dp) {
            toggleCalibrationOverlay()
        }

        autoCalibrateBtn = makeIconButton("🎯", "#34D399", "#2410B981", dp) {
            engine.autoCalibrateFromSetup()
        }.apply {
            visibility = View.GONE
        }

        val closeBtn = makeIconButton("✕", "#F87171", "#22EF4444", dp) {
            engine.stopLoop()
            stopService(Intent(this, ScreenCaptureService::class.java))
            stopSelf()
        }

        val extras = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(arrangeOnceBtn)
            addView(nextFormBtn)
            addView(scanRosterBtn)
            addView(gridToggleBtn)
            addView(autoCalibrateBtn)
            addView(closeBtn)
        }
        collapsibleControls = extras

        collapseBtn = makeIconButton("◂", "#94A3B8", "#00000000", dp) {
            togglePillCollapsed()
        }

        container.addView(dragHandle)
        container.addView(statusText)
        container.addView(playPauseBtn)
        container.addView(extras)
        container.addView(collapseBtn)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (12 * dp).toInt()
            y = (18 * dp).toInt()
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
                    val (screenW, screenH, _) = getScreenMetrics()
                    val maxX = (screenW - container.width).coerceAtLeast(0)
                    val maxY = (screenH - container.height).coerceAtLeast(0)
                    params.x = (initialX + (event.rawX - touchX).toInt()).coerceIn(0, maxX)
                    params.y = (initialY + (event.rawY - touchY).toInt()).coerceIn(0, maxY)
                    runCatching { windowManager.updateViewLayout(container, params) }
                    true
                }
                else -> abs(event.rawX - touchX) > 10 || abs(event.rawY - touchY) > 10
            }
        }
        dragHandle.setOnTouchListener(dragListener)
        statusText?.setOnTouchListener(dragListener)

        val added = runCatching {
            windowManager.addView(container, params)
        }.isSuccess
        if (!added) return false

        pillView = container
        pillParams = params
        return true
    }

    private fun togglePillCollapsed() {
        isCollapsed = !isCollapsed
        collapsibleControls?.visibility = if (isCollapsed) View.GONE else View.VISIBLE
        collapseBtn?.text = if (isCollapsed) "▸" else "◂"
        val view = pillView ?: return
        val params = pillParams ?: return
        view.post {
            val (screenW, screenH, _) = getScreenMetrics()
            val maxX = (screenW - view.width).coerceAtLeast(0)
            val maxY = (screenH - view.height).coerceAtLeast(0)
            params.x = params.x.coerceIn(0, maxX)
            params.y = params.y.coerceIn(0, maxY)
            runCatching { windowManager.updateViewLayout(view, params) }
        }
    }

    private fun makeIconButton(
        label: String,
        colorHex: String,
        bgHex: String,
        dp: Float,
        onClick: () -> Unit
    ): TextView = TextView(this).apply {
        text = label
        textSize = 14f
        gravity = Gravity.CENTER
        setTextColor(Color.parseColor(colorHex))
        setPadding((7 * dp).toInt(), (4 * dp).toInt(), (7 * dp).toInt(), (4 * dp).toInt())
        if (bgHex != "#00000000") {
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = 16 * dp
            }
        }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            marginStart = (2 * dp).toInt()
            marginEnd = (2 * dp).toInt()
        }
        setOnClickListener { onClick() }
    }

    private fun getScreenMetrics(): Triple<Int, Int, Float> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.maximumWindowMetrics.bounds
            Triple(bounds.width(), bounds.height(), resources.displayMetrics.density)
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            Triple(metrics.widthPixels, metrics.heightPixels, metrics.density)
        }
    }

    private fun updateCalibrationOverlayGeometry(overrideConfig: AutoConfig? = null) {
        val view = gridOverlayView ?: return
        val (w, h, d) = getScreenMetrics()
        val params = gridOverlayParams
        if (params != null && (params.width != w || params.height != h)) {
            params.width = w
            params.height = h
            runCatching { windowManager.updateViewLayout(view, params) }
        }
        view.updateGeometry(LayoutGeometry(w, h, d, overrideConfig ?: configStore.load()))
    }

    private fun toggleCalibrationOverlay() {
        val existing = gridOverlayView
        if (existing != null) {
            runCatching { windowManager.removeView(existing) }
            gridOverlayView = null
            gridOverlayParams = null
            gridToggleBtn?.setTextColor(Color.parseColor("#A78BFA"))
            autoCalibrateBtn?.visibility = View.GONE
            return
        }
        if (!Settings.canDrawOverlays(this)) return

        val (w, h, d) = getScreenMetrics()
        val geo = LayoutGeometry(w, h, d, configStore.load())
        val view = CalibrationOverlayView(this, geo)
        val params = WindowManager.LayoutParams(
            w,
            h,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                fitInsetsTypes = 0
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        if (runCatching { windowManager.addView(view, params) }.isSuccess) {
            gridOverlayView = view
            gridOverlayParams = params
            gridToggleBtn?.setTextColor(Color.parseColor("#34D399"))
            autoCalibrateBtn?.visibility = View.VISIBLE
            AutoStateBus.log("Đang hiện khung căn chỉnh 5x5 + 5 làn địch — bấm 🎯 để tự căn chỉnh 1 chạm!")
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val view = pillView
        val params = pillParams
        if (view != null && params != null) {
            view.post {
                val (screenW, screenH, _) = getScreenMetrics()
                val maxX = (screenW - view.width).coerceAtLeast(0)
                val maxY = (screenH - view.height).coerceAtLeast(0)
                params.x = params.x.coerceIn(0, maxX)
                params.y = params.y.coerceIn(0, maxY)
                runCatching { windowManager.updateViewLayout(view, params) }
            }
        }
        updateCalibrationOverlayGeometry()
    }

    override fun onDestroy() {
        activeRef = null
        engine.destroy()
        stopService(Intent(this, ScreenCaptureService::class.java))
        uiScope.cancel()
        gridOverlayView?.let { runCatching { windowManager.removeView(it) } }
        pillView?.let { runCatching { windowManager.removeView(it) } }
        gridOverlayView = null
        gridOverlayParams = null
        pillView = null
        collapsibleControls = null
        collapseBtn = null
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
        private var geo: LayoutGeometry
    ) : View(context) {
        fun updateGeometry(newGeo: LayoutGeometry) {
            geo = newGeo
            invalidate()
        }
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
        private val orangePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CCF97316")
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        private val windowLoc = IntArray(2)

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            // Compensate for any OEM status-bar/cutout offset so drawn overlay pixels match
            // physical screen coordinates used by AccessibilityService gestures 1:1.
            getLocationOnScreen(windowLoc)
            canvas.save()
            canvas.translate(-windowLoc[0].toFloat(), -windowLoc[1].toFloat())

            // Stage OCR box
            val sb = geo.stageBadgeRect()
            canvas.drawRect(sb.left, sb.top, sb.right, sb.bottom, redPaint)

            // 5 lanes x 3 enemy Zobo preview slots & element badges
            val enemyR = geo.enemyIconRadius
            val badgeR = geo.enemyBadgeRadius
            for (col in 0..4) {
                for (slot in 0..2) {
                    val ec = geo.enemySlotCenter(col, slot)
                    val bc = geo.enemyBadgeCenter(col, slot)
                    canvas.drawCircle(ec.x, ec.y, enemyR, orangePaint)
                    canvas.drawCircle(bc.x, bc.y, badgeR, yellowPaint)
                }
            }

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

            // Clear all button, filter expand arrow, & filter dots
            val clear = geo.clearAllButton(filterExpanded = true)
            canvas.drawCircle(clear.x, clear.y, 26f, redPaint)

            val expand = geo.filterExpandButton()
            canvas.drawCircle(expand.x, expand.y, 22f, cyanPaint)

            for (role in Role.entries) {
                val p = geo.roleFilterButton(role)
                canvas.drawCircle(p.x, p.y, 22f, yellowPaint)
            }
            for (el in Element.entries) {
                val p = geo.elementFilterButton(el)
                canvas.drawCircle(p.x, p.y, 22f, yellowPaint)
            }
            canvas.restore()
        }
    }
}
