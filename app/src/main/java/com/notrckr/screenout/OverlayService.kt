package com.notrckr.screenout

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.IBinder
import android.util.Log
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.CopyOnWriteArrayList

internal enum class BubbleStartError {
    None,
    OverlayPermission,
    Failed,
}

/**
 * Hosts the overlay bubble as a foreground service.
 *
 * specialUse is the foreground service type: the bubble does not capture the
 * screen, play media, sync data, or use location or a phone call. On API 34+
 * the manifest declares [ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE] and
 * the subtype property, and [startForeground] is given that same type.
 *
 * The window is removed in [onDestroy]. Leaving the activity does not stop
 * the service; the user stops it from the screen or the notification. Some
 * OEM builds still kill the process when the task is swiped away.
 */
class OverlayService : Service() {
    private var bubbleWindow: BubbleWindow? = null
    private var latestStartId: Int = 0
    private var inForeground: Boolean = false
    private var callbacksRegistered: Boolean = false

    private val configCallbacks = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) {
            bubbleWindow?.onConfigurationChanged()
        }

        override fun onLowMemory() = Unit
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        registerComponentCallbacks(configCallbacks)
        callbacksRegistered = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        if (intent?.action == ACTION_STOP) {
            noteError(BubbleStartError.None)
            shutdown(startId)
            return START_NOT_STICKY
        }
        try {
            startInForeground()
        } catch (e: RuntimeException) {
            Log.e(TAG, "startForeground failed", e)
            noteError(BubbleStartError.Failed)
            shutdown(startId)
            return START_NOT_STICKY
        }
        try {
            ensureBubble()
        } catch (e: SecurityException) {
            Log.w(TAG, "Overlay permission missing", e)
            noteError(BubbleStartError.OverlayPermission)
            shutdown(startId)
            return START_NOT_STICKY
        } catch (e: WindowManager.BadTokenException) {
            Log.w(TAG, "Overlay window was rejected", e)
            noteError(BubbleStartError.OverlayPermission)
            shutdown(startId)
            return START_NOT_STICKY
        } catch (e: RuntimeException) {
            Log.e(TAG, "Unable to show the overlay bubble", e)
            noteError(BubbleStartError.Failed)
            shutdown(startId)
            return START_NOT_STICKY
        }
        noteError(BubbleStartError.None)
        publishRunning(true)
        return START_STICKY
    }

    override fun onDestroy() {
        if (callbacksRegistered) {
            unregisterComponentCallbacks(configCallbacks)
            callbacksRegistered = false
        }
        bubbleWindow?.hide()
        bubbleWindow = null
        inForeground = false
        publishRunning(false)
        super.onDestroy()
    }

    private fun ensureBubble() {
        val window = bubbleWindow ?: BubbleWindow(
            context = this,
            onTap = ::openLauncher,
            onOverlayUnavailable = ::onOverlayUnavailable,
        ).also { bubbleWindow = it }
        window.show()
    }

    private fun onOverlayUnavailable() {
        noteError(BubbleStartError.OverlayPermission)
        shutdown(latestStartId)
    }

    private fun openLauncher() {
        val launch = launcherIntent(this)
        try {
            startActivity(launch)
        } catch (e: RuntimeException) {
            // Background activity starts can be rejected on some API levels even
            // from an overlay tap. Keep the bubble up; the notification still opens the app.
            Log.w(TAG, "Unable to bring Screenout to the front", e)
        }
    }

    private fun startInForeground() {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), type)
        inForeground = true
    }

    private fun shutdown(startId: Int) {
        if (inForeground) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            inForeground = false
        }
        stopSelf(startId)
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.overlay_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.overlay_channel_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val content = PendingIntent.getActivity(
            this,
            REQUEST_OPEN,
            launcherIntent(this),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this,
            REQUEST_STOP,
            Intent(this, OverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_bubble)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(content)
            .addAction(0, getString(R.string.notification_stop), stop)
            .build()
    }

    companion object {
        private const val TAG = "OverlayService"
        private const val CHANNEL_ID = "screenout_bubble"
        private const val NOTIFICATION_ID = 1001
        private const val REQUEST_OPEN = 1
        private const val REQUEST_STOP = 2

        private const val ACTION_START = "com.notrckr.screenout.action.START"
        private const val ACTION_STOP = "com.notrckr.screenout.action.STOP"

        private val listeners = CopyOnWriteArrayList<(Boolean) -> Unit>()

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        internal var lastError: BubbleStartError = BubbleStartError.None
            private set

        fun start(context: Context): Boolean {
            return try {
                val intent = Intent(context, OverlayService::class.java).setAction(ACTION_START)
                ContextCompat.startForegroundService(context, intent)
                true
            } catch (e: RuntimeException) {
                Log.e(TAG, "Rejected start of overlay service", e)
                noteError(BubbleStartError.Failed)
                false
            }
        }

        fun stop(context: Context) {
            noteError(BubbleStartError.None)
            val stop = Intent(context, OverlayService::class.java).setAction(ACTION_STOP)
            try {
                if (isRunning) {
                    // startService, not startForegroundService: the service is already foreground.
                    // ACTION_STOP calls stopForeground before stopSelf so the notification is removed.
                    context.startService(stop)
                    return
                }
            } catch (e: RuntimeException) {
                Log.w(TAG, "Stop intent was rejected; stopping directly", e)
            }
            context.stopService(Intent(context, OverlayService::class.java))
        }

        fun addRunningListener(listener: (Boolean) -> Unit) {
            listeners.add(listener)
            listener(isRunning)
        }

        fun removeRunningListener(listener: (Boolean) -> Unit) {
            listeners.remove(listener)
        }

        private fun publishRunning(running: Boolean) {
            isRunning = running
            listeners.forEach { listener -> listener(running) }
        }

        private fun noteError(error: BubbleStartError) {
            lastError = error
        }

        private fun launcherIntent(context: Context): Intent {
            return Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            }
        }
    }
}

/**
 * Named alias so [OverlayService.onStartCommand] can catch the window-manager
 * failure without importing the nested class into the generic RuntimeException branch.
 */