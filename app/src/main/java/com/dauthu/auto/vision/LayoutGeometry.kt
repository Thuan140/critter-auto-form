package com.dauthu.auto.vision

import com.dauthu.auto.model.AutoConfig
import com.dauthu.auto.model.Element
import com.dauthu.auto.model.Role

data class PointF2(val x: Float, val y: Float)

data class RectF2(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f
    fun center(): PointF2 = PointF2(centerX, centerY)
}

/**
 * Resolution-adaptive layout geometry calibrated on 1080x2280 and scaled via
 * width-unit u = W / 1080f with top/bottom edge anchoring so it adapts cleanly
 * across tall phones (19:9, 20:9, 21:9) and PC emulators (16:9).
 */
class LayoutGeometry(
    val screenWidth: Int,
    val screenHeight: Int,
    val density: Float = 3f,
    val config: AutoConfig = AutoConfig()
) {
    val w: Float = screenWidth.toFloat()
    val h: Float = screenHeight.toFloat()
    val u: Float = w / 1080f

    private val trayOffsetPx: Float = config.trayOffsetYDp * density
    private val gridOffsetPx: Float = config.gridOffsetYDp * density

    // Top-anchored stage badge "17-6" (excludes Zobo icon on right)
    fun stageBadgeRect(): RectF2 {
        val top = (100f * u).coerceAtLeast(h * 0.03f)
        return RectF2(375f * u, top, 602f * u, top + 96f * u)
    }

    // Bottom action bar on Setup screen
    fun setupBackButton(): PointF2 = PointF2(86f * u, h - 115f * u)
    fun setupQuickDeployRect(): RectF2 = RectF2(175f * u, h - 185f * u, 608f * u, h - 45f * u)
    fun setupAutoBattleRect(): RectF2 = RectF2(630f * u, h - 185f * u, 1062f * u, h - 45f * u)

    // Filter bars on Setup screen (Row 2 = Element always at bottom; Row 1 = Role when expanded)
    fun filterExpandButton(): PointF2 = PointF2(998f * u, h - 264f * u)

    fun elementFilterAll(): PointF2 = PointF2(90f * u, h - 264f * u)

    fun elementFilterButton(element: Element): PointF2 {
        val xs = floatArrayOf(232f, 350f, 468f, 586f, 704f)
        return PointF2(xs[element.filterIndex] * u, h - 264f * u)
    }

    fun roleFilterAll(): PointF2 = PointF2(90f * u, h - 384f * u)

    fun roleFilterButton(role: Role): PointF2 {
        val xs = floatArrayOf(232f, 350f, 468f, 586f, 704f, 822f)
        return PointF2(xs[role.filterIndex] * u, h - 384f * u)
    }

    /**
     * Region used to detect whether the Role filter bar is expanded.
     * When expanded, y = [h - 420u .. h - 340u] is the dark purple filter panel (brightness < 90).
     * When collapsed, that region is inside the white card tray (brightness > 130 or card row 1).
     */
    fun roleFilterProbeRect(): RectF2 = RectF2(880f * u, h - 410f * u, 940f * u, h - 360f * u)

    // Clear All [1] and Auto Settings [2] buttons on Setup screen
    fun clearAllButton(filterExpanded: Boolean): PointF2 {
        val yFromBottom = if (filterExpanded) 1162f else 1034f
        return PointF2(1001f * u, h - yFromBottom * u + trayOffsetPx)
    }

    fun setupAutoSettingsButton(filterExpanded: Boolean): PointF2 {
        val yFromBottom = if (filterExpanded) 1026f else 898f
        return PointF2(1001f * u, h - yFromBottom * u + trayOffsetPx)
    }

    // 2 rows x 5 visible columns in the Tatari card tray
    fun trayCardRect(row: Int, col: Int, filterExpanded: Boolean): RectF2 {
        val shiftUp = if (filterExpanded) 128f else 0f
        val rowTopFromBottom = if (row == 0) (732f + shiftUp) else (530f + shiftUp)
        val rowHeight = 189f
        val colLefts = floatArrayOf(29f, 207f, 385f, 563f, 741f)
        val colWidth = 160f

        val left = colLefts[col] * u
        val top = h - rowTopFromBottom * u + trayOffsetPx
        return RectF2(left, top, left + colWidth * u, top + rowHeight * u)
    }

    /**
     * 5x5 deployment board rect.
     * Adapts smoothly to shorter 16:9 emulators by ensuring the top of the grid
     * never collides with the enemy preview panel.
     */
    fun boardRect(filterExpanded: Boolean): RectF2 {
        val trayTop = h - (if (filterExpanded) 860f else 732f) * u + trayOffsetPx
        val bottom = trayTop - 95f * u + gridOffsetPx
        val idealSize = 700f * u
        val minTop = h * 0.25f
        val availableH = (bottom - minTop).coerceAtLeast(360f * u)
        val boardSize = minOf(idealSize, availableH)
        val left = (w - boardSize) * 0.5f
        val top = bottom - boardSize
        return RectF2(left, top, left + boardSize, bottom)
    }

    fun boardCellRect(row: Int, col: Int, filterExpanded: Boolean = true): RectF2 {
        val b = boardRect(filterExpanded)
        val cw = b.width / 5f
        val ch = b.height / 5f
        val left = b.left + col * cw
        val top = b.top + row * ch
        return RectF2(left, top, left + cw, top + ch)
    }

    // Battle screen buttons
    fun battleRestartButton(): PointF2 = PointF2(1001f * u, h - 496f * u)
    fun battleAutoToggleButton(): PointF2 = PointF2(1001f * u, h - 222f * u)
    fun battleBackButton(): PointF2 = PointF2(540f * u, h - 102f * u)
    fun battleSpeedRect(): RectF2 = RectF2(945f * u, h - 415f * u, 1055f * u, h - 305f * u)

    // Defeat screen buttons
    fun defeatRetryRect(): RectF2 = RectF2(178f * u, h - 325f * u, 608f * u, h - 185f * u)
    fun defeatUpgradeRect(): RectF2 = RectF2(635f * u, h - 325f * u, 1062f * u, h - 185f * u)
    fun defeatCloseButton(): PointF2 = PointF2(540f * u, h - 70f * u)

    // Chapter map screen buttons
    fun mapBattleRect(): RectF2 = RectF2(50f * u, h - 300f * u, 1030f * u, h - 160f * u)
    fun mapCloseButton(): PointF2 = PointF2(540f * u, h - 70f * u)

    // Restart confirmation popup buttons
    fun restartCancelRect(): RectF2 = RectF2(102f * u, h * 0.555f, 468f * u, h * 0.615f)
    fun restartConfirmRect(): RectF2 = RectF2(612f * u, h * 0.555f, 978f * u, h * 0.615f)

    // Main Camp screen
    fun campBattleTabButton(): PointF2 = PointF2(110f * u, h - 105f * u)
}
