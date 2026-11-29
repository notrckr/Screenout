package com.notrckr.screenout

import android.app.NotificationManager
import android.content.Context

/** The save notification. It must go away when that screenshot is deleted. */
internal object ScreenshotResultNotice {
    const val ID = 1002

    fun idAfterDelete(deleted: Boolean): Int? = if (deleted) ID else null

    fun clearIfDeleted(context: Context, deleted: Boolean) {
        val id = idAfterDelete(deleted) ?: return
        context.getSystemService(NotificationManager::class.java)?.cancel(id)
    }
}
