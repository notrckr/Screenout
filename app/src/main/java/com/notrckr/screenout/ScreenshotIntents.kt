package com.notrckr.screenout

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri

/** Share and external-edit intents for a saved screenshot. The URI stays on this device. */
internal object ScreenshotIntents {
    fun share(context: Context, uri: Uri): Intent {
        return Intent(Intent.ACTION_SEND).apply {
            type = MIME
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(context.contentResolver, "screenshot", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun externalEdit(context: Context, uri: Uri): Intent {
        return Intent(Intent.ACTION_EDIT).apply {
            setDataAndType(uri, MIME)
            clipData = ClipData.newUri(context.contentResolver, "screenshot", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
    }

    private const val MIME = "image/png"
}
