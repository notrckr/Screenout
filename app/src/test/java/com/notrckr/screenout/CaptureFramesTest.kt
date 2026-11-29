package com.notrckr.screenout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureFramesTest {
    @Test
    fun theArmedFrameIsSavedWithoutWaitingForAnother() {
        assertTrue(CaptureFrames.shouldSave(CaptureFrames.TAKE))
        assertFalse(CaptureFrames.shouldSave(CaptureFrames.DRAIN))
    }

    @Test
    fun captureSizeIsPositiveAndEven() {
        assertEquals(1080, CaptureFrames.evenSize(1080))
        assertEquals(2400, CaptureFrames.evenSize(2401))
        assertEquals(2, CaptureFrames.evenSize(0))
    }
}
