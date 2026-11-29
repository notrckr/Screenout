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
        assertEquals(BubbleGesture.Tap, tracker.up())
    }

    @Test
    fun movementPastTouchSlopIsADragAndReportsPosition() {
        val tracker = DragTracker(touchSlopPx = 8)
        tracker.down(rawX = 0f, rawY = 0f, originX = 10, originY = 20)
        assertEquals(Pair(30, 20), tracker.move(rawX = 20f, rawY = 0f))
        assertEquals(BubbleGesture.Drag, tracker.up())
    }

    @Test
    fun verticalMovementPastSlopIsADrag() {
        val tracker = DragTracker(touchSlopPx = 8)
        tracker.down(rawX = 0f, rawY = 0f, originX = 4, originY = 6)
        assertEquals(Pair(4, 22), tracker.move(rawX = 0f, rawY = 16f))
        assertEquals(BubbleGesture.Drag, tracker.up())
    }

    @Test
    fun returningToTheOriginAfterADragIsStillADrag() {
        val tracker = DragTracker(touchSlopPx = 8)
        tracker.down(rawX = 10f, rawY = 10f, originX = 0, originY = 0)
        tracker.move(rawX = 40f, rawY = 10f)
        tracker.move(rawX = 10f, rawY = 10f)
        assertEquals(BubbleGesture.Drag, tracker.up())
    }

    @Test
    fun aNewGestureResetsDragState() {
        val tracker = DragTracker(touchSlopPx = 8)
        tracker.down(rawX = 0f, rawY = 0f, originX = 0, originY = 0)
        tracker.move(rawX = 30f, rawY = 0f)
        tracker.up()
        tracker.down(rawX = 5f, rawY = 5f, originX = 3, originY = 4)
        assertNull(tracker.move(rawX = 6f, rawY = 7f))
        assertEquals(BubbleGesture.Tap, tracker.up())
    }

    @Test
    fun upWithoutDownIsNotATap() {
        val tracker = DragTracker(touchSlopPx = 8)
        assertEquals(BubbleGesture.None, tracker.up())
    }

    @Test
    fun fractionalDeltaRoundsToNearestPixel() {
        val tracker = DragTracker(touchSlopPx = 8)
        tracker.down(rawX = 0f, rawY = 0f, originX = 1, originY = 1)
        assertEquals(Pair(10, 1), tracker.move(rawX = 8.6f, rawY = 0f))
    }

    @Test
    fun longPressIsNotATap() {
        val tracker = DragTracker(touchSlopPx = 8)
        tracker.down(rawX = 0f, rawY = 0f, originX = 2, originY = 3)
        assertTrue(tracker.markLongPress())
        assertEquals(BubbleGesture.LongPress, tracker.up())
    }

    @Test
    fun longPressIsIgnoredAfterADragStarts() {
        val tracker = DragTracker(touchSlopPx = 8)
        tracker.down(rawX = 0f, rawY = 0f, originX = 0, originY = 0)
        tracker.move(rawX = 30f, rawY = 0f)
        assertFalse(tracker.markLongPress())
        assertEquals(BubbleGesture.Drag, tracker.up())
    }

    @Test
    fun longPressWithoutAFingerDownIsIgnored() {
        val tracker = DragTracker(touchSlopPx = 8)
        assertFalse(tracker.markLongPress())
        assertEquals(BubbleGesture.None, tracker.up())
    }

    @Test
    fun aNewGestureClearsLongPress() {
        val tracker = DragTracker(touchSlopPx = 8)
        tracker.down(rawX = 0f, rawY = 0f, originX = 0, originY = 0)
        assertTrue(tracker.markLongPress())
        tracker.down(rawX = 4f, rawY = 4f, originX = 1, originY = 1)
        assertEquals(BubbleGesture.Tap, tracker.up())
    }
}
