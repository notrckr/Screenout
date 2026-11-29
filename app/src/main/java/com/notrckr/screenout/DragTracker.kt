package com.notrckr.screenout

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Separates a tap from a drag using touch slop.
 *
 * A gesture that passes slop stays a drag even if the finger returns to the
 * start point, so releasing it snaps instead of opening the app.
 * Call only from the main thread.
 */
internal class DragTracker(private val touchSlopPx: Int) {
    init {
        require(touchSlopPx >= 0)
    }

    private var downRawX = 0f
    private var downRawY = 0f
    private var originX = 0
    private var originY = 0
    private var tracking = false

    var isDragging: Boolean = false
        private set

    fun down(rawX: Float, rawY: Float, originX: Int, originY: Int) {
        downRawX = rawX
        downRawY = rawY
        this.originX = originX
        this.originY = originY
        tracking = true
        isDragging = false
    }

    /** New bubble position once the finger has passed touch slop, otherwise null. */
    fun move(rawX: Float, rawY: Float): Pair<Int, Int>? {
        if (!tracking) return null
        val dx = rawX - downRawX
        val dy = rawY - downRawY
        if (!isDragging && (abs(dx) > touchSlopPx || abs(dy) > touchSlopPx)) {
            isDragging = true
        }
        if (!isDragging) return null
        return Pair(originX + dx.roundToInt(), originY + dy.roundToInt())
    }

    /** @return true when the finished gesture should count as a tap. */
    fun up(): Boolean {
        if (!tracking) return false
        val tap = !isDragging
        tracking = false
        isDragging = false
        return tap
    }

    fun cancel() {
        tracking = false
        isDragging = false
    }
}
