package com.dauthu.auto

import com.dauthu.auto.vision.LayoutGeometry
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
}
