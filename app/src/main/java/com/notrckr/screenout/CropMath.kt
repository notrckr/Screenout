package com.notrckr.screenout

/** Crop rectangle in normalized image space, origin at the top-left. */
internal data class NormRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
}

internal enum class CropHandle {
    Move,
    Left,
    Top,
    Right,
    Bottom,
    TopLeft,
    TopRight,
    BottomLeft,
    BottomRight,
}

/**
 * Crop geometry in normalized coordinates.
 * [imageAspect] is bitmap width / height. A preset is the desired pixel width / height.
 */
internal object CropMath {
    const val MIN_SPAN = 0.08f

    fun full(): NormRect = NormRect(0f, 0f, 1f, 1f)

    fun clamp(rect: NormRect): NormRect {
        val left = rect.left.coerceIn(0f, 1f - MIN_SPAN)
        val top = rect.top.coerceIn(0f, 1f - MIN_SPAN)
        val right = rect.right.coerceIn(left + MIN_SPAN, 1f)
        val bottom = rect.bottom.coerceIn(top + MIN_SPAN, 1f)
        return NormRect(left, top, right, bottom)
    }

    /**
     * Moves only the edges for [handle]. The opposite edge stays put, and the
     * dragged edge stops at [MIN_SPAN] rather than pushing the box along.
     */
    fun resize(start: NormRect, handle: CropHandle, dx: Float, dy: Float): NormRect {
        var left = start.left
        var top = start.top
        var right = start.right
        var bottom = start.bottom
        if (handle == CropHandle.Left || handle == CropHandle.TopLeft || handle == CropHandle.BottomLeft) {
            left = (start.left + dx).coerceIn(0f, (start.right - MIN_SPAN).coerceAtLeast(0f))
        }
        if (handle == CropHandle.Right || handle == CropHandle.TopRight || handle == CropHandle.BottomRight) {
            right = (start.right + dx).coerceIn((start.left + MIN_SPAN).coerceAtMost(1f), 1f)
        }
        if (handle == CropHandle.Top || handle == CropHandle.TopLeft || handle == CropHandle.TopRight) {
            top = (start.top + dy).coerceIn(0f, (start.bottom - MIN_SPAN).coerceAtLeast(0f))
        }
        if (handle == CropHandle.Bottom || handle == CropHandle.BottomLeft || handle == CropHandle.BottomRight) {
            bottom = (start.bottom + dy).coerceIn((start.top + MIN_SPAN).coerceAtMost(1f), 1f)
        }
        return NormRect(left, top, right, bottom)
    }

    fun move(rect: NormRect, dx: Float, dy: Float): NormRect {
        val width = rect.width
        val height = rect.height
        val left = (rect.left + dx).coerceIn(0f, (1f - width).coerceAtLeast(0f))
        val top = (rect.top + dy).coerceIn(0f, (1f - height).coerceAtLeast(0f))
        return NormRect(left, top, left + width, top + height)
    }

    /** Largest centered crop. A null preset is the whole image. */
    fun centered(imageAspect: Float, preset: Float?): NormRect {
        if (preset == null || preset <= 0f || imageAspect <= 0f) return full()
        val normRatio = preset / imageAspect
        return if (normRatio >= 1f) {
            val height = (1f / normRatio).coerceIn(MIN_SPAN, 1f)
            val width = (height * normRatio).coerceAtMost(1f)
            val left = (1f - width) / 2f
            val top = (1f - height) / 2f
            NormRect(left, top, left + width, top + height)
        } else {
            val width = normRatio.coerceIn(MIN_SPAN, 1f)
            val height = (width / normRatio).coerceAtMost(1f)
            val left = (1f - width) / 2f
            val top = (1f - height) / 2f
            NormRect(left, top, left + width, top + height)
        }
    }
}
