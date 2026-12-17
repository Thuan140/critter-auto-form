package com.dauthu.auto.vision

import android.graphics.Bitmap
import android.graphics.Color
import com.dauthu.auto.model.Element
import kotlin.math.max
import kotlin.math.min

/**
 * One vertical enemy lane (col 0..4) read from the top white enemy preview box on SETUP screen.
 * Each item in [enemies] is an enemy Zobo's Element, or null if the Zobo is Neutral/No-Element.
 */
data class EnemyLaneInfo(
    val col: Int,
    val enemies: List<Element?>
) {
    val count: Int get() = enemies.size

    fun counterScoreFor(unitElement: Element): Float {
        if (enemies.isEmpty()) return 0f
        var score = 0f
        for (e in enemies) {
            score += when (unitElement.matchupAgainst(e)) {
                1 -> 2.6f   // Hard counters enemy Zobo
                -1 -> -2.4f // Countered by enemy Zobo
                else -> 0.25f
            }
        }
        return score
    }

    fun shortSummary(): String {
        if (enemies.isEmpty()) return "-"
        return enemies.joinToString("/") { it?.displayVi ?: "Thường" }
    }
}

data class EnemyBoardInfo(
    val lanes: List<EnemyLaneInfo>
) {
    val totalEnemies: Int get() = lanes.sumOf { it.count }

    fun summaryText(): String =
        lanes.joinToString(" | ") { "L${it.col + 1}:${it.shortSummary()}" }
}

/**
 * Reads all 5 lanes x 3 enemy Zobo slots + their top-right element badges directly from
 * the top white enemy box on the SETUP screen (< 10ms, zero ML dependencies).
 */
class EnemyBoardReader {

    fun readEnemyBoard(bmp: Bitmap, geo: LayoutGeometry): EnemyBoardInfo {
        if (bmp.width < 16 || bmp.height < 16) {
            return EnemyBoardInfo((0..4).map { EnemyLaneInfo(it, emptyList()) })
        }
        val iconR = geo.enemyIconRadius
        val badgeR = geo.enemyBadgeRadius

        val lanes = ArrayList<EnemyLaneInfo>(5)
        for (col in 0..4) {
            val laneEnemies = ArrayList<Element?>(3)
            for (slot in 0..2) {
                val center = geo.enemySlotCenter(col, slot)
                if (!hasEnemyIcon(bmp, center.x, center.y, iconR)) continue
                val badge = geo.enemyBadgeCenter(col, slot)
                val elem = classifyBadgeElement(bmp, badge.x, badge.y, badgeR)
                laneEnemies.add(elem)
            }
            lanes.add(EnemyLaneInfo(col, laneEnemies))
        }
        return EnemyBoardInfo(lanes)
    }

    private fun hasEnemyIcon(bmp: Bitmap, cx: Float, cy: Float, radius: Float): Boolean {
        val x1 = (cx - radius).toInt().coerceIn(0, bmp.width - 1)
        val y1 = (cy - radius).toInt().coerceIn(0, bmp.height - 1)
        val x2 = (cx + radius).toInt().coerceIn(x1 + 1, bmp.width)
        val y2 = (cy + radius).toInt().coerceIn(y1 + 1, bmp.height)

        val step = max(1, ((x2 - x1) / 14))
        var darkPixels = 0
        var total = 0
        var y = y1
        while (y < y2) {
            var x = x1
            while (x < x2) {
                val px = bmp.getPixel(x, y)
                if (Color.red(px) < 92 && Color.green(px) < 92 && Color.blue(px) < 92) {
                    darkPixels++
                }
                total++
                x += step
            }
            y += step
        }
        return total > 0 && (darkPixels.toFloat() / total) > 0.08f
    }

    private fun classifyBadgeElement(bmp: Bitmap, bx: Float, by: Float, radius: Float): Element? {
        val x1 = (bx - radius).toInt().coerceIn(0, bmp.width - 1)
        val y1 = (by - radius).toInt().coerceIn(0, bmp.height - 1)
        val x2 = (bx + radius).toInt().coerceIn(x1 + 1, bmp.width)
        val y2 = (by + radius).toInt().coerceIn(y1 + 1, bmp.height)

        var total = 0
        var satCount = 0
        var waterVotes = 0
        var grassVotes = 0
        var fireVotes = 0
        var lightningVotes = 0
        var rockVotes = 0

        for (y in y1 until y2) {
            for (x in x1 until x2) {
                total++
                val px = bmp.getPixel(x, y)
                val r = Color.red(px) / 255f
                val g = Color.green(px) / 255f
                val b = Color.blue(px) / 255f

                val cMax = max(r, max(g, b))
                val cMin = min(r, min(g, b))
                val delta = cMax - cMin
                val s = if (cMax > 1e-4f) delta / cMax else 0f
                if (s <= 0.35f || cMax <= 0.25f) continue
                satCount++

                val hRaw = when {
                    delta < 1e-4f -> 0f
                    cMax == r -> ((g - b) / delta) % 6f
                    cMax == g -> ((b - r) / delta) + 2f
                    else -> ((r - g) / delta) + 4f
                }
                val h = ((hRaw + 6f) % 6f) * 60f

                when {
                    h in 185f..250f -> waterVotes++
                    h in 70f..155f -> grassVotes++
                    (h >= 340f || h <= 16f) && cMax > 0.55f -> fireVotes++
                    h in 34f..66f && cMax > 0.65f -> lightningVotes++
                    (h in 14f..42f && cMax <= 0.68f) || (h in 16f..34f && cMax <= 0.78f) -> rockVotes++
                }
            }
        }

        if (total == 0 || satCount.toFloat() / total < 0.14f) return null

        val votes = listOf(
            Element.WATER to waterVotes,
            Element.GRASS to grassVotes,
            Element.FIRE to fireVotes,
            Element.LIGHTNING to lightningVotes,
            Element.ROCK to rockVotes
        )
        val best = votes.maxByOrNull { it.second } ?: return null
        val minVotes = max(8, (satCount * 0.25f).toInt())
        return if (best.second >= minVotes) best.first else null
    }
}
