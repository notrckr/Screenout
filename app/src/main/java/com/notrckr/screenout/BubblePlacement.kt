package com.notrckr.screenout

/**
 * Positioning math for the overlay bubble.
 *
 * Coordinates are pixels with a top-left origin. [frameLeft] and [frameRight]
 * are the usable horizontal edges (already inset for system bars and cutouts).
 * An exact tie snaps to the left edge so the result does not flicker.
 */
internal object BubblePlacement {
    fun snapX(
        currentX: Int,
        bubbleWidth: Int,
        frameLeft: Int,
        frameRight: Int,
        margin: Int,
    ): Int {
        val bounds = horizontalBounds(bubbleWidth, frameLeft, frameRight, margin)
        val width = bounds.width
        val center = currentX + width / 2.0
        val frameCenter = (frameLeft + frameRight) / 2.0
        return if (center <= frameCenter) bounds.start else bounds.end
    }

    fun clampX(
        currentX: Int,
        bubbleWidth: Int,
        frameLeft: Int,
        frameRight: Int,
        margin: Int,
    ): Int {
        val bounds = horizontalBounds(bubbleWidth, frameLeft, frameRight, margin)
        return currentX.coerceIn(bounds.start, bounds.end)
    }

    fun clampY(
        currentY: Int,
        bubbleHeight: Int,
        frameTop: Int,
        frameBottom: Int,
        margin: Int,
    ): Int {
        val available = (frameBottom - frameTop).coerceAtLeast(0)
        val height = bubbleHeight.coerceIn(0, available)
        val inset = margin.coerceIn(0, ((available - height) / 2).coerceAtLeast(0))
        val top = frameTop + inset
        val bottom = (frameBottom - height - inset).coerceAtLeast(top)
        return currentY.coerceIn(top, bottom)
    }

    private fun horizontalBounds(
        bubbleWidth: Int,
        frameLeft: Int,
        frameRight: Int,
        margin: Int,
    ): AxisBounds {
        val available = (frameRight - frameLeft).coerceAtLeast(0)
        val width = bubbleWidth.coerceIn(0, available)
        val inset = margin.coerceIn(0, ((available - width) / 2).coerceAtLeast(0))
        val start = frameLeft + inset
        val end = (frameRight - width - inset).coerceAtLeast(start)
        return AxisBounds(start = start, end = end, width = width)
    }

    private data class AxisBounds(val start: Int, val end: Int, val width: Int)
}
