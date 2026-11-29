package com.notrckr.screenout

import org.junit.Assert.assertEquals
import org.junit.Test

class BubblePlacementTest {
    @Test
    fun snapsLeftWhenCenterIsLeftOfTheFrame() {
        val x = BubblePlacement.snapX(
            currentX = 0,
            bubbleWidth = 10,
            frameLeft = 0,
            frameRight = 100,
            margin = 0,
        )
        assertEquals(0, x)
    }

    @Test
    fun snapsRightWhenCenterIsRightOfTheFrame() {
        val x = BubblePlacement.snapX(
            currentX = 80,
            bubbleWidth = 10,
            frameLeft = 0,
            frameRight = 100,
            margin = 0,
        )
        assertEquals(90, x)
    }

    @Test
    fun exactCenterTieSnapsLeft() {
        val x = BubblePlacement.snapX(
            currentX = 45,
            bubbleWidth = 10,
            frameLeft = 0,
            frameRight = 100,
            margin = 0,
        )
        assertEquals(0, x)
    }

    @Test
    fun marginInsetsBothEdges() {
        assertEquals(
            8,
            BubblePlacement.snapX(
                currentX = 0,
                bubbleWidth = 10,
                frameLeft = 0,
                frameRight = 100,
                margin = 8,
            ),
        )
        assertEquals(
            82,
            BubblePlacement.snapX(
                currentX = 80,
                bubbleWidth = 10,
                frameLeft = 0,
                frameRight = 100,
                margin = 8,
            ),
        )
    }

    @Test
    fun clampKeepsTheBubbleInsideTheFrame() {
        assertEquals(
            8,
            BubblePlacement.clampX(
                currentX = -40,
                bubbleWidth = 10,
                frameLeft = 0,
                frameRight = 100,
                margin = 8,
            ),
        )
        assertEquals(
            82,
            BubblePlacement.clampX(
                currentX = 400,
                bubbleWidth = 10,
                frameLeft = 0,
                frameRight = 100,
                margin = 8,
            ),
        )
        assertEquals(
            8,
            BubblePlacement.clampY(
                currentY = -20,
                bubbleHeight = 10,
                frameTop = 0,
                frameBottom = 100,
                margin = 8,
            ),
        )
        assertEquals(
            82,
            BubblePlacement.clampY(
                currentY = 200,
                bubbleHeight = 10,
                frameTop = 0,
                frameBottom = 100,
                margin = 8,
            ),
        )
        assertEquals(
            40,
            BubblePlacement.clampY(
                currentY = 40,
                bubbleHeight = 10,
                frameTop = 0,
                frameBottom = 100,
                margin = 8,
            ),
        )
    }

    @Test
    fun oversizedBubbleDoesNotThrow() {
        val x = BubblePlacement.snapX(
            currentX = 50,
            bubbleWidth = 200,
            frameLeft = 10,
            frameRight = 110,
            margin = 12,
        )
        assertEquals(10, x)
        val y = BubblePlacement.clampY(
            currentY = 80,
            bubbleHeight = 500,
            frameTop = 4,
            frameBottom = 40,
            margin = 9,
        )
        assertEquals(4, y)
    }
}
