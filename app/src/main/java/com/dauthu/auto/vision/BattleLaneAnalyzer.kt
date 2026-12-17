package com.dauthu.auto.vision

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.max

/**
 * Monitors the 5 vertical battlefield lanes during BATTLE frames so that when a DEFEAT
 * happens, the engine knows which lanes collapsed (breached) and which lanes won big
 * (plenty of surviving Tatari with green HP bars) — feeding adaptive lane pressure
 * back into SmartFormationSolver to reinforce weak lanes and shed excess power from strong ones.
 */
class BattleLaneAnalyzer {

    data class FrameSnapshot(
        val allyHpScore: FloatArray,
        val bottomBreachScore: FloatArray
    )

    data class DefeatDiagnosis(
        val updatedPressure: FloatArray,
        val breachedLanes: List<Int>,
        val strongLanes: List<Int>,
        val summaryVi: String
    )

    private val recentFrames = ArrayDeque<FrameSnapshot>(5)

    fun reset() {
        recentFrames.clear()
    }

    fun recordBattleFrame(bmp: Bitmap, geo: LayoutGeometry) {
        if (bmp.width < 16 || bmp.height < 16) return
        val u = geo.u
        val laneLeft = 190f * u
        val laneWidth = 140f * u
        val fieldTop = ((260f * u).coerceAtLeast(geo.h * 0.14f) + geo.topOffsetPx)
            .coerceIn(0f, (geo.h - 220f).coerceAtLeast(1f))
        val fieldBottom = (geo.bottomY - 280f * u)
            .coerceIn(fieldTop + 120f, geo.h)
        val lowerSplitY = fieldTop + (fieldBottom - fieldTop) * 0.58f

        val allyHp = FloatArray(5)
        val breach = FloatArray(5)

        val stepX = max(2, (laneWidth / 28f).toInt())
        val stepY = max(3, ((fieldBottom - fieldTop) / 90f).toInt())

        for (col in 0..4) {
            val x1 = (laneLeft + col * laneWidth).toInt().coerceIn(0, bmp.width - 1)
            val x2 = (x1 + laneWidth).toInt().coerceIn(x1 + 1, bmp.width)
            val y1 = fieldTop.toInt().coerceIn(0, bmp.height - 1)
            val y2 = fieldBottom.toInt().coerceIn(y1 + 1, bmp.height)
            val yLower = lowerSplitY.toInt().coerceIn(y1, y2)

            var hpHits = 0
            var deepDangerHits = 0
            var lowerSamples = 0

            var y = y1
            while (y < y2) {
                var x = x1
                while (x < x2) {
                    val px = bmp.getPixel(x, y)
                    val r = Color.red(px)
                    val g = Color.green(px)
                    val b = Color.blue(px)

                    // Neon lime-green ally HP bar pixels (distinct from muted olive grass)
                    if (g > 188 && (g - b) > 95 && r in 65..195) {
                        hpHits++
                    }

                    if (y >= yLower) {
                        lowerSamples++
                        // Red hit-flash / dark zombie outlines pushing deep into bottom third
                        val isRedEnemyFlash = r > 175 && g < 65 && b < 65
                        val isVeryDarkEnemy = r < 48 && g < 48 && b < 52
                        if (isRedEnemyFlash || isVeryDarkEnemy) {
                            deepDangerHits++
                        }
                    }
                    x += stepX
                }
                y += stepY
            }

            allyHp[col] = hpHits.toFloat()
            breach[col] = if (lowerSamples > 0) (deepDangerHits.toFloat() / lowerSamples) * 100f else 0f
        }

        recordSnapshot(FrameSnapshot(allyHp, breach))
    }

    internal fun recordSnapshot(snapshot: FrameSnapshot) {
        if (recentFrames.size >= 4) recentFrames.removeFirst()
        recentFrames.addLast(snapshot)
    }

    /**
     * Analyzes the final frames before a DEFEAT and returns updated per-lane pressure adjustments:
     *  - Breached lanes -> positive pressure (+1.4) so SmartFormationSolver reinforces them
     *  - Overkill lanes -> negative pressure (-0.9) so SmartFormationSolver shifts strong carries away
     */
    fun diagnoseDefeat(currentPressure: FloatArray): DefeatDiagnosis {
        val next = currentPressure.copyOf(5)
        if (recentFrames.isEmpty()) {
            return DefeatDiagnosis(next, emptyList(), emptyList(), "Chưa đủ khung hình trận đấu để phân tích làn")
        }

        // Focus on the final 2 battle frames right before defeat
        val tail = recentFrames.takeLast(2)
        val avgHp = FloatArray(5)
        val avgBreach = FloatArray(5)
        for (f in tail) {
            for (c in 0..4) {
                avgHp[c] += f.allyHpScore[c] / tail.size
                avgBreach[c] += f.bottomBreachScore[c] / tail.size
            }
        }

        val maxHp = avgHp.maxOrNull()?.coerceAtLeast(1f) ?: 1f
        val breached = ArrayList<Int>()
        val strong = ArrayList<Int>()

        // Compute relative lane survival score (higher = healthier lane, lower = collapsed lane)
        val survival = FloatArray(5) { c -> (avgHp[c] / maxHp) - avgBreach[c] * 0.08f }
        val sortedBySurvival = (0..4).sortedBy { survival[it] }

        // Weakest 1-2 lanes that clearly collapsed get reinforced
        for (c in sortedBySurvival.take(2)) {
            if (avgHp[c] < maxHp * 0.45f || avgBreach[c] > 4.0f) {
                next[c] = (next[c] + 1.4f).coerceAtMost(3.5f)
                breached.add(c)
            }
        }

        // Strongest 1-2 lanes that still had plenty of surviving allies shed excess units
        for (c in sortedBySurvival.takeLast(2).reversed()) {
            if (c !in breached && avgHp[c] >= maxHp * 0.65f && avgHp[c] >= 6f && avgBreach[c] < 3.5f) {
                next[c] = (next[c] - 0.9f).coerceAtLeast(-2.5f)
                strong.add(c)
            }
        }

        val parts = ArrayList<String>()
        if (breached.isNotEmpty()) {
            parts.add("Thủng ${breached.joinToString(",") { "L${it + 1}" }} → Đắp thêm")
        }
        if (strong.isNotEmpty()) {
            parts.add("Thắng đậm ${strong.joinToString(",") { "L${it + 1}" }} → Rút bớt")
        }
        val summary = if (parts.isEmpty()) "Thử biến thể chiến thuật tiếp theo" else parts.joinToString(" | ")

        recentFrames.clear()
        return DefeatDiagnosis(next, breached, strong, summary)
    }
}
