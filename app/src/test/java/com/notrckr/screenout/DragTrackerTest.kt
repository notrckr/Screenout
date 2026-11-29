package com.notrckr.screenout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DragTrackerTest {
    @Test
    fun movementInsideTouchSlopIsATap() {
        val tracker = DragTracker(touchSlopPx = 8)
        tracker.down(rawX = 0f, rawY = 0f, originX = 10, originY = 20)
        assertNull(tracker.move(rawX = 5f, rawY = 3f))
        assertTrue(tracker.up())
    }

    @Test
    fun movementPastTouchSlopIsADragAndReportsPosition() {
        val tracker = DragTracker(touchSlopPx = 8)
        tracker.down(rawX = 0f, rawY = 0f, originX = 10, originY = 20)
        assertEquals(Pair(30, 20), tracker.move(rawX = 20f, rawY = 0f))
        assertFalse(tracker.up())
    }

    @Test
    fun verticalMovementPastSlopIsADrag() {
        val tracker = DragTracker(touchSlopPx = 8)
        tracker.down(rawX = 0f, rawY = 0f, originX = 4, originY = 6)
        assertEquals(Pair(4, 22), tracker.move(rawX = 0f, rawY = 16f))
        assertFalse(tracker.up())
    }

    @Test
    fun returningToTheOriginAfterADragIsStillADrag() {
        val tracker = DragTracker(touchSlopPx = 8)
        tracker.down(rawX = 10f, rawY = 10f, originX = 0, originY = 0)
        tracker.move(rawX = 40f, rawY = 10f)
        tracker.move(rawX = 10f, rawY = 10f)
        assertFalse(tracker.up())
    }

    @Test
    fun aNewGestureResetsDragState() {
        val tracker = DragTracker(touchSlopPx = 8)
        tracker.down(rawX = 0f, rawY = 0f, originX = 0, originY = 0)
        tracker.move(rawX = 30f, rawY = 0f)
        tracker.up()
        tracker.down(rawX = 5f, rawY = 5f, originX = 3, originY = 4)
        assertNull(tracker.move(rawX = 6f, rawY = 7f))
        assertTrue(tracker.up())
    }

    @Test
    fun upWithoutDownIsNotATap() {
        val tracker = DragTracker(touchSlopPx = 8)
        assertFalse(tracker.up())
    }

    @Test
    fun fractionalDeltaRoundsToNearestPixel() {
        val tracker = DragTracker(touchSlopPx = 8)
        tracker.down(rawX = 0f, rawY = 0f, originX = 1, originY = 1)
        assertEquals(Pair(10, 1), tracker.move(rawX = 8.6f, rawY = 0f))
    }
}
