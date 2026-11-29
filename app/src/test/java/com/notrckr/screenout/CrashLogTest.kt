package com.notrckr.screenout

import org.junit.Assert.assertTrue
import org.junit.Test

class CrashLogTest {
    @Test
    fun formatIncludesTheExceptionAndItsCause() {
        val error = IllegalStateException("picker closed", IllegalArgumentException("bad icon"))
        val text = CrashLog.format(error)
        assertTrue(text.contains("IllegalStateException: picker closed"))
        assertTrue(text.contains("Caused by: java.lang.IllegalArgumentException: bad icon"))
        assertTrue(text.length <= CrashLog.MAX_CHARS)
    }

    @Test
    fun formatStopsAtTheCharacterLimit() {
        val error = IllegalStateException("x".repeat(CrashLog.MAX_CHARS + 500))
        assertTrue(CrashLog.format(error).length <= CrashLog.MAX_CHARS)
    }
}
