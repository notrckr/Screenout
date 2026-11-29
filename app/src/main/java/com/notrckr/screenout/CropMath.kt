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
