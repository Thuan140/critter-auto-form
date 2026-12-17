package com.dauthu.auto

import com.dauthu.auto.vision.BattleLaneAnalyzer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BattleLaneAnalyzerTest {

    @Test
    fun diagnoseDefeatReinforcesBreachedLanesAndShedsOverkillLanes() {
        val analyzer = BattleLaneAnalyzer()
        // Lane 2 (index 2) collapsed with low ally HP and high deep danger;
        // Lane 4 (index 4) won big with high ally HP and low danger.
        analyzer.recordSnapshot(
            BattleLaneAnalyzer.FrameSnapshot(
                allyHpScore = floatArrayOf(24f, 36f, 3f, 20f, 64f),
                bottomBreachScore = floatArrayOf(2.0f, 1.5f, 6.2f, 2.2f, 1.0f)
            )
        )
        analyzer.recordSnapshot(
            BattleLaneAnalyzer.FrameSnapshot(
                allyHpScore = floatArrayOf(22f, 38f, 2f, 18f, 66f),
                bottomBreachScore = floatArrayOf(2.1f, 1.4f, 7.0f, 2.4f, 0.8f)
            )
        )

        val diag = analyzer.diagnoseDefeat(FloatArray(5))
        assertTrue("Collapsed Lane 2 must be flagged breached", 2 in diag.breachedLanes)
        assertTrue("Strong Lane 4 must be flagged strong", 4 in diag.strongLanes)
        assertTrue("Breached lane pressure must increase", diag.updatedPressure[2] > 0f)
        assertTrue("Overkill lane pressure must decrease", diag.updatedPressure[4] < 0f)
    }

    @Test
    fun diagnoseDefeatWithNoFramesPreservesCurrentPressure() {
        val analyzer = BattleLaneAnalyzer()
        val initial = floatArrayOf(1.0f, 0f, -0.5f, 0f, 0f)
        val diag = analyzer.diagnoseDefeat(initial)
        assertEquals(0, diag.breachedLanes.size)
        assertEquals(0, diag.strongLanes.size)
        assertEquals(1.0f, diag.updatedPressure[0], 1e-5f)
        assertEquals(-0.5f, diag.updatedPressure[2], 1e-5f)
    }
}
