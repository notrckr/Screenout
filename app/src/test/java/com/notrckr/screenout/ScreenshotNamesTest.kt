package com.notrckr.screenout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class ScreenshotNamesTest {
    @Test
    fun albumLivesUnderPictures() {
        assertEquals("Pictures/Screenout", ScreenshotNames.RELATIVE_PATH)
        assertEquals("Screenout", ScreenshotNames.ALBUM)
    }

    @Test
    fun displayNameIsAPngTimestamp() {
        val name = ScreenshotNames.displayName(0L, ZoneId.of("UTC"))
        assertEquals("Screenout_19700101_000000_000.png", name)
        assertFalse(name.contains(" "))
        assertTrue(name.endsWith(".png"))
        assertTrue(ScreenshotNames.isSafeFileName(name))
    }

    @Test
    fun rejectsUnsafeFileNames() {
        assertFalse(ScreenshotNames.isSafeFileName("../Screenout_1.png"))
        assertFalse(ScreenshotNames.isSafeFileName("notes.png"))
        assertFalse(ScreenshotNames.isSafeFileName("Screenout_1.png/evil"))
    }
}
