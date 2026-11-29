package com.notrckr.screenout

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log

/**
 * Starts an activity from the overlay after the user taps it.
 * On Android 14+ the start goes through a PendingIntent that explicitly allows
 * a background activity start, because a service is not a resumed activity.
 */
internal object AppLaunch {
    fun start(context: Context, intent: Intent, requestCode: Int = intent.component?.hashCode() ?: 0): Boolean {
        val launch = Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pending = PendingIntent.getActivity(
                    context,
                    requestCode,
                    launch,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val options = ActivityOptions.makeBasic().apply {
                    pendingIntentBackgroundActivityStartMode =
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                }
                pending.send(context, 0, null, null, null, null, options.toBundle())
            } else {
                context.startActivity(launch)
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "Could not start activity", e)
            false
        }
    }

    private const val TAG = "AppLaunch"
}
