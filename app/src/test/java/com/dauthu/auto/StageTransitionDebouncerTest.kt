package com.dauthu.auto

import com.dauthu.auto.model.StageId
import com.dauthu.auto.service.StageTransitionDebouncer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StageTransitionDebouncerTest {

    @Test
    fun ignoresSingleFrameOcrGlitchAndConfirmsAfterTwoMatchingFrames() {
        val debouncer = StageTransitionDebouncer(requiredConfirmations = 2)
        val current = StageId(17, 6)

        // First stage observation when nothing is tracked confirms immediately
        assertEquals(current, debouncer.observe(current, null))

        // Single-frame OCR glitch during battle explosion must NOT trigger stage reset
        assertNull(debouncer.observe(StageId(17, 8), current))
        // Returning to actual stage clears the pending glitch
        assertNull(debouncer.observe(current, current))
        assertNull(debouncer.observe(StageId(17, 8), current))

        // Two consecutive readings of actual next stage 17-7 confirm transition
        assertNull(debouncer.observe(StageId(17, 7), current))
        assertEquals(StageId(17, 7), debouncer.observe(StageId(17, 7), current))
    }

    @Test
    fun nullOcrReadingClearsPendingCandidate() {
        val debouncer = StageTransitionDebouncer(requiredConfirmations = 2)
        val current = StageId(10, 1)

        assertNull(debouncer.observe(StageId(10, 2), current))
        assertNull(debouncer.observe(null, current))
        // Must require 2 fresh consecutive readings again after a null frame
        assertNull(debouncer.observe(StageId(10, 2), current))
        assertEquals(StageId(10, 2), debouncer.observe(StageId(10, 2), current))
    }
}
