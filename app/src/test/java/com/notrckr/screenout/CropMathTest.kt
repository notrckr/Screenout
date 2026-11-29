package com.notrckr.screenout

import org.junit.Assert.assertEquals
import org.junit.Test

class CropMathTest {
    @Test
    fun freePresetIsTheWholeImage() {
        assertEquals(CropMath.full(), CropMath.centered(imageAspect = 2f, preset = null))
    }

    @Test
    fun squarePresetOnAWideImageIsCentered() {
        val crop = CropMath.centered(imageAspect = 2f, preset = 1f)
        assertEquals(0.25f, crop.left, 0.001f)
        assertEquals(0.75f, crop.right, 0.001f)
        assertEquals(0f, crop.top, 0.001f)
        assertEquals(1f, crop.bottom, 0.001f)
    }

    @Test
    fun widePresetOnATallImageUsesTheFullWidth() {
        val crop = CropMath.centered(imageAspect = 0.5f, preset = 16f / 9f)
        assertEquals(0f, crop.left, 0.001f)
        assertEquals(1f, crop.right, 0.001f)
        assertEquals(crop.width / crop.height, (16f / 9f) / 0.5f, 0.02f)
    }

    @Test
    fun moveKeepsTheSizeInsideTheImage() {
        val start = NormRect(0.1f, 0.2f, 0.4f, 0.5f)
        val moved = CropMath.move(start, dx = -1f, dy = 1f)
        assertEquals(0.3f, moved.width, 0.001f)
        assertEquals(0.3f, moved.height, 0.001f)
        assertEquals(0f, moved.left, 0.001f)
        assertEquals(0.7f, moved.top, 0.001f)
    }

    @Test
    fun draggingLeftEdgePastTheRightEdgeKeepsTheRightEdge() {
        val start = NormRect(0.2f, 0.2f, 0.6f, 0.7f)
        val resized = CropMath.resize(start, CropHandle.Left, dx = 1f, dy = 0f)
        assertEquals(start.right, resized.right, 0.001f)
        assertEquals(start.top, resized.top, 0.001f)
        assertEquals(start.bottom, resized.bottom, 0.001f)
        assertEquals(start.right - CropMath.MIN_SPAN, resized.left, 0.001f)
    }

    @Test
    fun draggingTopEdgePastTheBottomKeepsTheBottomEdge() {
        val start = NormRect(0.2f, 0.2f, 0.6f, 0.7f)
        val resized = CropMath.resize(start, CropHandle.Top, dx = 0f, dy = 1f)
        assertEquals(start.bottom, resized.bottom, 0.001f)
        assertEquals(start.left, resized.left, 0.001f)
        assertEquals(start.right, resized.right, 0.001f)
        assertEquals(start.bottom - CropMath.MIN_SPAN, resized.top, 0.001f)
    }

    @Test
    fun clampEnforcesAMinimumSpan() {
        val crop = CropMath.clamp(NormRect(0.5f, 0.5f, 0.51f, 0.51f))
        assertEquals(CropMath.MIN_SPAN, crop.width, 0.001f)
        assertEquals(CropMath.MIN_SPAN, crop.height, 0.001f)
        assertEquals(true, crop.right <= 1f)
        assertEquals(true, crop.bottom <= 1f)
    }
}
