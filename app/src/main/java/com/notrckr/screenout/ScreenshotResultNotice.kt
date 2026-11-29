package com.notrckr.screenout

import android.app.NotificationManager
import android.content.Context

/**
 * The screenshot-result notification. It is only posted when the on-screen
 * result bar could not be shown, and it is removed when that shot is deleted.
 */
internal object ScreenshotResultNotice {
    const val ID = 1002

    /** Low importance. Android ignores importance changes on an existing channel. */
    const val CHANNEL_ID = "screenout_shots_v3"
    const val RETIRED_CHANNEL_ID = "screenout_shots_v2"
    const val TIMEOUT_MS = 10_000L

    /** Null means post nothing. A shown result bar replaces the notification. */
    fun idAfterCapture(previewShown: Boolean): Int? = if (previewShown) null else ID

    fun idAfterDelete(deleted: Boolean): Int? = if (deleted) ID else null

    fun clear(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(ID)
    }

    fun clearIfDeleted(context: Context, deleted: Boolean) {
        val id = idAfterDelete(deleted) ?: return
        context.getSystemService(NotificationManager::class.java)?.cancel(id)
    }
}
