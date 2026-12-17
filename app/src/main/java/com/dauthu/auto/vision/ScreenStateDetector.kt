package com.dauthu.auto.vision

import android.graphics.Bitmap
import android.graphics.Color
import com.dauthu.auto.model.ScreenState

/**
 * Lightweight, resolution-adaptive screen state classifier using deterministic
 * color signatures calibrated from real Clash of Critters / Chiến Thú Hỗn Chiến screenshots.
 */
class ScreenStateDetector {

    private data class MeanRgb(val r: Float, val g: Float, val b: Float) {
        val brightness: Float get() = (r + g + b) / 3f
    }

    private fun meanRgb(bmp: Bitmap, rect: RectF2): MeanRgb {
        val x1 = rect.left.toInt().coerceIn(0, bmp.width - 1)
        val y1 = rect.top.toInt().coerceIn(0, bmp.height - 1)
        val x2 = rect.right.toInt().coerceIn(x1 + 1, bmp.width)
        val y2 = rect.bottom.toInt().coerceIn(y1 + 1, bmp.height)

        val stepX = maxOf(1, (x2 - x1) / 16)
        val stepY = maxOf(1, (y2 - y1) / 16)

        var sr = 0L
        var sg = 0L
        var sb = 0L
        var count = 0L
        var y = y1
        while (y < y2) {
            var x = x1
            while (x < x2) {
                val px = bmp.getPixel(x, y)
                sr += Color.red(px)
                sg += Color.green(px)
                sb += Color.blue(px)
                count++
                x += stepX
            }
            y += stepY
        }
        if (count == 0L) return MeanRgb(0f, 0f, 0f)
        return MeanRgb(sr.toFloat() / count, sg.toFloat() / count, sb.toFloat() / count)
    }

    private fun fractionMatching(bmp: Bitmap, rect: RectF2, predicate: (Int, Int, Int) -> Boolean): Float {
        val x1 = rect.left.toInt().coerceIn(0, bmp.width - 1)
        val y1 = rect.top.toInt().coerceIn(0, bmp.height - 1)
        val x2 = rect.right.toInt().coerceIn(x1 + 1, bmp.width)
        val y2 = rect.bottom.toInt().coerceIn(y1 + 1, bmp.height)

        val stepX = maxOf(1, (x2 - x1) / 20)
        val stepY = maxOf(1, (y2 - y1) / 20)

        var hit = 0
        var total = 0
        var y = y1
        while (y < y2) {
            var x = x1
            while (x < x2) {
                val px = bmp.getPixel(x, y)
                if (predicate(Color.red(px), Color.green(px), Color.blue(px))) hit++
                total++
                x += stepX
            }
            y += stepY
        }
        return if (total == 0) 0f else hit.toFloat() / total
    }

    fun detect(bmp: Bitmap, geo: LayoutGeometry): ScreenState {
        if (bmp.width < 16 || bmp.height < 16) return ScreenState.UNKNOWN

        // 1. Setup screen: bright green "Triển Khai Nhanh" (left) + bright yellow "Tự Động Chiến Đấu" (right)
        val quickGreen = fractionMatching(bmp, geo.setupQuickDeployRect()) { r, g, b ->
            g > 165 && g - b > 65 && r < 205
        }
        val autoYellow = fractionMatching(bmp, geo.setupAutoBattleRect()) { r, g, b ->
            r > 205 && g > 165 && b < 110
        }
        if (quickGreen > 0.35f && autoYellow > 0.35f) {
            return ScreenState.SETUP
        }

        // 2. Restart confirmation popup: white horizontal banner in center + green "Xác Nhận" button
        val popupWhite = fractionMatching(
            bmp,
            RectF2(geo.w * 0.15f, geo.h * 0.45f, geo.w * 0.85f, geo.h * 0.53f)
        ) { r, g, b -> r > 225 && g > 225 && b > 225 }
        val confirmGreen = fractionMatching(bmp, geo.restartConfirmRect()) { r, g, b ->
            g > 175 && g - b > 70 && r < 190
        }
        if (popupWhite > 0.55f && confirmGreen > 0.35f) {
            return ScreenState.RESTART_POPUP
        }

        // 3. Defeat screen: white/light-blue "Thử Lại" button + green "Nâng Cấp" button + dark bottom bar
        val retryWhite = fractionMatching(bmp, geo.defeatRetryRect()) { r, g, b ->
            r > 210 && g > 210 && b > 215
        }
        val upgradeGreen = fractionMatching(bmp, geo.defeatUpgradeRect()) { r, g, b ->
            g > 170 && g - b > 60
        }
        val darkBottom = meanRgb(bmp, RectF2(geo.w * 0.1f, geo.bottomY - 110f * geo.u, geo.w * 0.4f, geo.bottomY - 30f * geo.u))
        if (retryWhite > 0.38f && upgradeGreen > 0.35f && darkBottom.brightness < 55f) {
            return ScreenState.DEFEAT
        }

        // 4. Chapter map screen: wide yellow "Chiến Đấu" button across bottom + dark close bar below
        val mapYellow = fractionMatching(bmp, geo.mapBattleRect()) { r, g, b ->
            r > 215 && g > 170 && b < 110
        }
        if (mapYellow > 0.55f && darkBottom.brightness < 55f) {
            return ScreenState.CHAPTER_MAP
        }

        // 5. Battle screen: dark stage pill at top-center + dark bottom overlay bar + purple "Quay lại" button
        val stagePillDark = fractionMatching(bmp, geo.stageBadgeRect()) { r, g, b ->
            r < 55 && g < 60 && b < 85
        }
        val backBtnPurple = fractionMatching(
            bmp,
            RectF2(350f * geo.u, geo.bottomY - 155f * geo.u, 730f * geo.u, geo.bottomY - 50f * geo.u)
        ) { r, g, b -> b > r && b > 90 && r in 50..145 && g in 50..135 }
        val bottomDarkOverlay = meanRgb(
            bmp,
            RectF2(30f * geo.u, geo.bottomY - 245f * geo.u, 220f * geo.u, geo.bottomY - 180f * geo.u)
        )
        if (stagePillDark > 0.35f && (backBtnPurple > 0.25f || bottomDarkOverlay.brightness < 95f)) {
            return ScreenState.BATTLE
        }

        // 6. Main camp screen: bright purple "Săn Vàng" center bottom tab
        val centerPurpleTab = fractionMatching(
            bmp,
            RectF2(430f * geo.u, geo.bottomY - 190f * geo.u, 650f * geo.u, geo.bottomY - 30f * geo.u)
        ) { r, g, b -> r > 120 && b > 170 && g < 115 }
        if (centerPurpleTab > 0.14f) {
            return ScreenState.CAMP
        }

        return ScreenState.UNKNOWN
    }

    /**
     * Checks if the 2-row Role+Element filter bar is currently expanded on SETUP screen.
     */
    fun isRoleFilterExpanded(bmp: Bitmap, geo: LayoutGeometry): Boolean {
        if (bmp.width < 16 || bmp.height < 16) return false
        val m = meanRgb(bmp, geo.roleFilterProbeRect())
        // Expanded: dark indigo/purple filter panel background (r~45-85, g~40-80, b~75-125, low brightness)
        // Collapsed: bright white card tray or card edge (brightness > 135)
        return m.brightness < 105f && m.b >= m.g
    }

    /**
     * Checks if a tray card slot is empty (shows white tray background).
     */
    fun isTraySlotEmpty(bmp: Bitmap, rect: RectF2): Boolean {
        val inner = RectF2(
            rect.left + rect.width * 0.2f,
            rect.top + rect.height * 0.2f,
            rect.right - rect.width * 0.2f,
            rect.bottom - rect.height * 0.2f
        )
        val whiteFrac = fractionMatching(bmp, inner) { r, g, b -> r > 232 && g > 232 && b > 232 }
        return whiteFrac > 0.72f
    }

    /**
     * Auto-calibrates topOffsetYDp and trayOffsetYDp (entire bottom cluster: buttons, filters,
     * card tray & board base) directly from a SETUP screen screenshot by locating:
     *  1. The top edge of the white 5-lane enemy box (anchored to stageBadgeRect().bottom)
     *  2. The bottom edge of the bright green "Triển Khai Nhanh" button (anchored to bottomY - 54u)
     *
     * Returns Pair(topOffsetYDp, trayOffsetYDp) or null if SETUP landmarks aren't found.
     */
    fun autoCalibrateSetup(bmp: Bitmap, density: Float): Pair<Float, Float>? {
        if (bmp.width < 100 || bmp.height < 200 || density <= 0f) return null
        val w = bmp.width
        val h = bmp.height
        val u = w / 1080f

        // 1. Scan top band for the white enemy box top edge (x in 250u..830u)
        val wx1 = (250f * u).toInt().coerceIn(0, w - 2)
        val wx2 = (830f * u).toInt().coerceIn(wx1 + 1, w)
        val wStepX = maxOf(1, (wx2 - wx1) / 36)
        val wyMin = (30f * u).toInt().coerceIn(0, h - 4)
        val wyMax = (380f * u).toInt().coerceIn(wyMin + 3, h)

        var whiteRun = 0
        var enemyTopY: Int? = null
        for (y in wyMin until wyMax) {
            var hits = 0
            var total = 0
            var x = wx1
            while (x < wx2) {
                val px = bmp.getPixel(x, y)
                if (Color.red(px) > 230 && Color.green(px) > 230 && Color.blue(px) > 230) hits++
                total++
                x += wStepX
            }
            if (total > 0 && hits.toFloat() / total > 0.55f) {
                whiteRun++
                if (whiteRun >= 3) {
                    enemyTopY = y - 2
                    break
                }
            } else {
                whiteRun = 0
            }
        }

        // 2. Scan bottom 35% for the bottom edge of the bright green "Triển Khai Nhanh" button
        val gx1 = (210f * u).toInt().coerceIn(0, w - 2)
        val gx2 = (560f * u).toInt().coerceIn(gx1 + 1, w)
        val gStepX = maxOf(1, (gx2 - gx1) / 28)
        val gyMin = (h * 0.65f).toInt().coerceIn(0, h - 3)

        var greenRun = 0
        var greenBotY: Int? = null
        for (y in (h - 1) downTo gyMin) {
            var hits = 0
            var total = 0
            var x = gx1
            while (x < gx2) {
                val px = bmp.getPixel(x, y)
                val r = Color.red(px)
                val g = Color.green(px)
                val b = Color.blue(px)
                if (g > 160 && (g - b) > 60 && r < 205) hits++
                total++
                x += gStepX
            }
            if (total > 0 && hits.toFloat() / total > 0.35f) {
                greenRun++
                if (greenRun >= 2) {
                    greenBotY = y + 1
                    break
                }
            } else {
                greenRun = 0
            }
        }

        if (greenBotY == null) return null

        val expectedEnemyTop = maxOf(100f * u, h * 0.03f) + 96f * u
        val expectedGreenBot = h - 54f * u

        val topDp = if (enemyTopY != null) {
            ((enemyTopY - expectedEnemyTop) / density).coerceIn(-60f, 60f)
        } else 0f
        val trayDp = ((greenBotY - expectedGreenBot) / density).coerceIn(-100f, 80f)
        return topDp to trayDp
    }

    /**
     * Checks if a tray card is already deployed.
     * Requires BOTH a bright green checkmark in the center AND darkened card borders
     * so bright green undeployed Grass Tatari (Frugagon, Serrabloom, Cactobloom) are never false-positives.
     */
    fun isTrayCardDeployed(bmp: Bitmap, rect: RectF2): Boolean {
        val center = RectF2(
            rect.left + rect.width * 0.22f,
            rect.top + rect.height * 0.24f,
            rect.right - rect.width * 0.22f,
            rect.bottom - rect.height * 0.24f
        )
        val greenCheckFrac = fractionMatching(bmp, center) { r, g, b ->
            g > 152 && (g - r) > 42 && (g - b) > 42
        }
        if (greenCheckFrac < 0.025f) return false

        val topStrip = RectF2(
            rect.left + rect.width * 0.25f,
            rect.top + rect.height * 0.04f,
            rect.right - rect.width * 0.08f,
            rect.top + rect.height * 0.22f
        )
        val botStrip = RectF2(
            rect.left + rect.width * 0.10f,
            rect.top + rect.height * 0.78f,
            rect.right - rect.width * 0.10f,
            rect.top + rect.height * 0.95f
        )
        val borderBrightness = (meanRgb(bmp, topStrip).brightness + meanRgb(bmp, botStrip).brightness) * 0.5f
        return borderBrightness < 112f
    }
}
