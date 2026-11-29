package com.notrckr.screenout

/**
 * Decides which captured frames to keep.
 * After the bubble has already been hidden, the next frame is the screenshot.
 * Skipping that frame and waiting for another one drops the shot on devices
 * that only emit a frame when the screen changes.
 */
internal enum class CaptureFailure {
    None,
    NoDisplay,
    NoFrame,
    Unreadable,
    NotSaved,
}

internal object CaptureFrames {
    const val DRAIN = 1
    const val TAKE = 2

    fun shouldSave(phase: Int): Boolean = phase == TAKE

    /** Virtual display sizes need to be positive and even on some devices. */
    fun evenSize(value: Int): Int {
        val positive = value.coerceAtLeast(2)
        return if (positive % 2 == 0) positive else positive - 1
    }
}
