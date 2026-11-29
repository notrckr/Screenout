package com.notrckr.screenout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenshotResultNoticeTest {
    @Test
    fun successfulDeleteClearsTheSaveNotification() {
        assertEquals(ScreenshotResultNotice.ID, ScreenshotResultNotice.idAfterDelete(deleted = true))
    }

    @Test
    fun failedDeleteLeavesTheSaveNotification() {
        assertNull(ScreenshotResultNotice.idAfterDelete(deleted = false))
    }
}
