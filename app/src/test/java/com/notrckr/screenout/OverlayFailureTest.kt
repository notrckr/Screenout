package com.notrckr.screenout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayFailureTest {
    @Test
    fun namesTheExceptionAndItsMessage() {
        val error = IllegalArgumentException(
            "The style on this component requires your app theme to be Theme.MaterialComponents",
        )
        assertEquals(
            "IllegalArgumentException: The style on this component requires your app theme to be Theme.MaterialComponents",
            OverlayFailure.describe(error),
        )
    }

    @Test
    fun includesTheRootCause() {
        val root = IllegalArgumentException("theme is not Material")
        val error = RuntimeException("Binary XML file line #17", root)
        assertEquals(
            "RuntimeException: Binary XML file line #17 (IllegalArgumentException: theme is not Material)",
            OverlayFailure.describe(error),
        )
    }

    @Test
    fun truncatesLongText() {
        val error = IllegalArgumentException("x".repeat(200))
        val text = OverlayFailure.describe(error, limit = 48)
        assertEquals(48, text.length)
        assertTrue(text.endsWith("…"))
        assertTrue(text.startsWith("IllegalArgumentException: "))
    }

    @Test
    fun usesTheClassNameWhenThereIsNoMessage() {
        assertEquals("IllegalStateException", OverlayFailure.describe(IllegalStateException()))
    }
}
