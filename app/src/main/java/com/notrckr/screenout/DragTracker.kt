package com.notrckr.screenout

import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class BubbleGesture {
    Tap,
    Drag,
    LongPress,
    None,
}

/**
 * Separates a tap, a long-press, and a drag using touch slop.
 *
 * A gesture that passes slop stays a drag even if the finger returns to the
 * start point. [markLongPress] is called by the view when the long-press
 * timeout fires; a later drag still wins so the bubble can snap.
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
    private var longPressAccepted = false

    var isDragging: Boolean = false
        private set

    fun down(rawX: Float, rawY: Float, originX: Int, originY: Int) {
        downRawX = rawX
        downRawY = rawY
        this.originX = originX
        this.originY = originY
        tracking = true
        isDragging = false
        longPressAccepted = false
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

    /**
     * Accept a long-press only while the finger is still down and has not
     * started a drag. Returns false when the timeout should be ignored.
     */
    fun markLongPress(): Boolean {
        if (!tracking || isDragging || longPressAccepted) return false
        longPressAccepted = true
        return true
    }

    fun up(): BubbleGesture {
        if (!tracking) return BubbleGesture.None
        val gesture = when {
            isDragging -> BubbleGesture.Drag
            longPressAccepted -> BubbleGesture.LongPress
            else -> BubbleGesture.Tap
        }
        tracking = false
        isDragging = false
        longPressAccepted = false
        return gesture
    }

    fun cancel() {
        tracking = false
        isDragging = false
        longPressAccepted = false
    }
}
