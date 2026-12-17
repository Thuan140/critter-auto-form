package com.dauthu.auto

import com.dauthu.auto.model.AutoConfig
import com.dauthu.auto.model.Element
import com.dauthu.auto.model.Role
import com.dauthu.auto.vision.LayoutGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutGeometryTest {

    @Test
    fun phone1080x2280GeometryStaysInsideBounds() {
        val geo = LayoutGeometry(1080, 2280, density = 3f)
        val board = geo.boardRect(filterExpanded = true)
        assertTrue(board.top > 500f && board.bottom < 1400f)
        assertTrue(board.left > 150f && board.right < 950f)

        val firstCard = geo.trayCardRect(0, 0, filterExpanded = true)
        assertTrue(firstCard.top > board.bottom)
        assertTrue(firstCard.bottom < geo.roleFilterAll().y)
    }

    @Test
    fun emulator720x1280GeometryAdaptsWithoutOverlap() {
        val geo = LayoutGeometry(720, 1280, density = 2f)
        val board = geo.boardRect(filterExpanded = true)
        val stageBadge = geo.stageBadgeRect()
        val firstCard = geo.trayCardRect(0, 0, filterExpanded = true)

        assertTrue("Board should stay below stage badge", board.top > stageBadge.bottom)
        assertTrue("Board should stay above card tray", board.bottom < firstCard.top)
        assertTrue("Board should stay square", kotlin.math.abs(board.width - board.height) < 1f)
    }

    @Test
    fun enemySlotsAndBadgesStayOrderedBetweenStageBadgeAndBoard() {
        val geo = LayoutGeometry(1080, 2280, density = 3f)
        val stageBadge = geo.stageBadgeRect()
        val board = geo.boardRect(filterExpanded = true)

        for (col in 0..4) {
            for (slot in 0..2) {
                val c = geo.enemySlotCenter(col, slot)
                val b = geo.enemyBadgeCenter(col, slot)
                assertTrue("Enemy slot should sit below stage badge", c.y > stageBadge.bottom)
                assertTrue("Enemy slot should sit above 5x5 board", c.y < board.top)
                assertTrue("Element badge sits top-right of enemy slot", b.x > c.x && b.y < c.y)
            }
            if (col < 4) {
                assertTrue(
                    "Enemy lanes should increase left-to-right",
                    geo.enemySlotCenter(col, 0).x < geo.enemySlotCenter(col + 1, 0).x
                )
            }
        }
    }

    @Test
    fun topAndBottomOffsetsShiftEntireClustersInLockstep() {
        val base = LayoutGeometry(1080, 2340, density = 3f, config = AutoConfig())
        val shifted = LayoutGeometry(
            1080,
            2340,
            density = 3f,
            config = AutoConfig(topOffsetYDp = -10f, trayOffsetYDp = -25f, gridOffsetYDp = 0f)
        )

        // Top cluster shifts together by -30px (-10dp * 3)
        assertEquals(base.stageBadgeRect().top - 30f, shifted.stageBadgeRect().top, 0.01f)
        assertEquals(base.enemySlotCenter(2, 1).y - 30f, shifted.enemySlotCenter(2, 1).y, 0.01f)

        // Bottom cluster (buttons, role/element filters, tray cards, board) shifts together by -75px (-25dp * 3)
        assertEquals(base.bottomY - 75f, shifted.bottomY, 0.01f)
        assertEquals(-30f, shifted.topOffsetPx, 0.01f)
        assertEquals(-75f, shifted.trayOffsetPx, 0.01f)
        assertEquals(base.elementFilterButton(Element.GRASS).y - 75f, shifted.elementFilterButton(Element.GRASS).y, 0.01f)
        assertEquals(base.roleFilterButton(Role.TANK).y - 75f, shifted.roleFilterButton(Role.TANK).y, 0.01f)
        assertEquals(base.trayCardRect(0, 0, true).top - 75f, shifted.trayCardRect(0, 0, true).top, 0.01f)
        assertEquals(base.boardRect(true).bottom - 75f, shifted.boardRect(true).bottom, 0.01f)
    }
}
