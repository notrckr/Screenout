package com.notrckr.screenout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenshotResultNoticeTest {
    @Test
    fun shownPreviewPostsNoResultNotification() {
        assertNull(ScreenshotResultNotice.idAfterCapture(previewShown = true))
    }

    @Test
    fun hiddenPreviewPostsTheFallbackNotification() {
        assertEquals(ScreenshotResultNotice.ID, ScreenshotResultNotice.idAfterCapture(previewShown = false))
    }

    @Test
    fun fallbackChannelReplacesTheHighImportanceChannel() {
        assertEquals("screenout_shots_v3", ScreenshotResultNotice.CHANNEL_ID)
        assertEquals("screenout_shots_v2", ScreenshotResultNotice.RETIRED_CHANNEL_ID)
        assertEquals(10_000L, ScreenshotResultNotice.TIMEOUT_MS)
    }

    @Test
    fun successfulDeleteClearsTheSaveNotification() {
        assertEquals(ScreenshotResultNotice.ID, ScreenshotResultNotice.idAfterDelete(deleted = true))
    }

    @Test
    fun failedDeleteLeavesTheSaveNotification() {
        assertNull(ScreenshotResultNotice.idAfterDelete(deleted = false))
    }
}
