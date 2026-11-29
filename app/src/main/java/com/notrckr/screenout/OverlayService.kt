package com.notrckr.screenout

import android.app.Activity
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
import android.graphics.Bitmap
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.CopyOnWriteArrayList

internal enum class BubbleStartError {
    None,
    OverlayPermission,
    Projection,
    Failed,
}

/**
 * Foreground service for the overlay bubble and the screen-capture session.
 *
 * mediaProjection is the foreground service type because a tap captures the
 * screen. specialUse is not used. On API 34+ the service is started only after
 * the user accepts [MediaProjectionManager.createScreenCaptureIntent], and
 * [startForeground] uses [ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION]
 * before [MediaProjectionManager.getMediaProjection]. The consent token is
 * consumed once per session.
 *
 * The window is removed in [onDestroy]. Stopping the bubble also stops the
 * projection, so the next start needs a new consent. The service is not
 * sticky: a restart would not have a usable token.
 */
class OverlayService : Service() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var captureThread: HandlerThread? = null
    private var bubbleWindow: BubbleWindow? = null
    private var capturer: ScreenCapturer? = null
    private var mediaProjection: MediaProjection? = null
    private var latestStartId: Int = 0
    private var inForeground: Boolean = false
    private var callbacksRegistered: Boolean = false
    private var shuttingDown: Boolean = false
    private var captureInFlight: Boolean = false
    private var sessionId: Int = 0
    private var projectionCallback: MediaProjection.Callback? = null
    private var shotPreview: ShotPreview? = null
    private var launcherPanel: LauncherPanel? = null
    private var sharingActive: Boolean = false

    private val configCallbacks = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) {
            bubbleWindow?.onConfigurationChanged()
        }

        override fun onLowMemory() = Unit
    }

    private val settleAndCapture = Runnable {
        if (shuttingDown || !captureInFlight) return@Runnable
        val projection = mediaProjection
        val capture = capturer
        if (projection == null || capture == null || !capture.isActive) {
            captureInFlight = false
            restoreBubble()
            requestConsent()
            return@Runnable
        }
        capture.captureNext()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannels()
        val thread = HandlerThread("screenout-capture")
        thread.start()
        captureThread = thread
        shotPreview = ShotPreview(this)
        launcherPanel = LauncherPanel(this)
        capturer = ScreenCapturer(
            context = this,
            background = Handler(thread.looper),
            listener = { thumbnail, uri, failure -> onCaptureFinished(thumbnail, uri, failure) },
        )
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
        if (mediaProjection != null) {
            return START_NOT_STICKY
        }
        // stopSelf(startId) keeps this instance when a newer start arrives first.
        // Clear the previous stop so taps and capture work on the new consent.
        shuttingDown = false
        captureInFlight = false
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val resultData = intent?.let { projectionData(it) }
        if (resultCode != Activity.RESULT_OK || resultData == null) {
            Log.w(TAG, "Screen capture consent missing; not starting")
            noteError(BubbleStartError.Projection)
            shutdown(startId)
            return START_NOT_STICKY
        }
        sharingActive = true
        try {
            startInForeground()
        } catch (e: RuntimeException) {
            Log.e(TAG, "startForeground failed", e)
            noteError(BubbleStartError.Failed)
            shutdown(startId)
            return START_NOT_STICKY
        }
        val manager = getSystemService(MediaProjectionManager::class.java)
        if (manager == null) {
            noteError(BubbleStartError.Projection)
            shutdown(startId)
            return START_NOT_STICKY
        }
        val projection = try {
            manager.getMediaProjection(resultCode, resultData)
        } catch (e: RuntimeException) {
            Log.e(TAG, "MediaProjection token was rejected", e)
            noteError(BubbleStartError.Projection)
            shutdown(startId)
            return START_NOT_STICKY
        }
        if (projection == null) {
            noteError(BubbleStartError.Projection)
            shutdown(startId)
            return START_NOT_STICKY
        }
        if (!acceptProjection(projection)) {
            noteError(BubbleStartError.Projection)
            if (bubbleWindow == null) {
                shutdown(startId)
            } else {
                feedback(R.string.screenshot_failed)
            }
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
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        shuttingDown = true
        mainHandler.removeCallbacks(settleAndCapture)
        shotPreview?.hide()
        shotPreview = null
        launcherPanel?.hide()
        launcherPanel = null
        capturer?.stop()
        capturer = null
        releaseProjection()
        if (callbacksRegistered) {
            unregisterComponentCallbacks(configCallbacks)
            callbacksRegistered = false
        }
        bubbleWindow?.hide()
        bubbleWindow = null
        captureThread?.quitSafely()
        captureThread = null
        inForeground = false
        captureInFlight = false
        publishRunning(false)
        super.onDestroy()
    }

    private fun ensureBubble() {
        val window = bubbleWindow ?: BubbleWindow(
            context = this,
            onTap = ::onBubbleTap,
            onLongPress = ::toggleAppLauncher,
            onDragStarted = { launcherPanel?.hide() },
            onOverlayUnavailable = ::onOverlayUnavailable,
        ).also { bubbleWindow = it }
        window.show()
        window.setAttached(true)
    }

    private fun bindProjection(projection: MediaProjection) {
        val session = ++sessionId
        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                mainHandler.post {
                    if (session != sessionId || shuttingDown) return@post
                    onSharingStopped()
                }
            }
        }
        projection.registerCallback(callback, mainHandler)
        projectionCallback = callback
        mediaProjection = projection
    }

    private fun acceptProjection(projection: MediaProjection): Boolean {
        bindProjection(projection)
        val started = capturer?.start(projection) == true
        sharingActive = started
        if (!started) {
            releaseProjection()
            sharingActive = false
        }
        updateForegroundNotification()
        return started
    }

    private fun onSharingStopped() {
        if (shuttingDown) return
        sessionId++
        capturer?.stop()
        mediaProjection = null
        sharingActive = false
        captureInFlight = false
        mainHandler.removeCallbacks(settleAndCapture)
        restoreBubble()
        updateForegroundNotification()
        feedback(R.string.screenshot_sharing_stopped)
    }

    private fun onBubbleTap() {
        if (shuttingDown || captureInFlight) return
        if (mediaProjection == null || capturer?.isActive != true) {
            requestConsent()
            return
        }
        captureInFlight = true
        shotPreview?.hide()
        launcherPanel?.hide()
        try {
            bubbleWindow?.setAttached(false)
        } catch (e: RuntimeException) {
            captureInFlight = false
            Log.w(TAG, "Could not hide bubble for capture", e)
            onOverlayUnavailable()
            return
        }
        mainHandler.postDelayed(settleAndCapture, CAPTURE_SETTLE_MS)
    }

    private fun onCaptureFinished(thumbnail: Bitmap?, uri: Uri?, failure: CaptureFailure) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { onCaptureFinished(thumbnail, uri, failure) }
            return
        }
        captureInFlight = false
        if (shuttingDown) {
            thumbnail?.recycle()
            return
        }
        restoreBubble()
        if (uri != null && thumbnail != null) {
            val preview = shotPreview
            val previewFailure = if (preview == null) {
                "Result bar was not created"
            } else {
                preview.show(
                    thumbnail = thumbnail,
                    onOpen = { openPreview(uri) },
                    onEdit = { openEditor(uri) },
                    onShare = { shareScreenshot(uri) },
                    onDelete = { deleteScreenshot(uri) },
                )
            }
            val previewShown = previewFailure == null
            if (ScreenshotResultNotice.idAfterCapture(previewShown) == null) {
                ScreenshotResultNotice.clear(this)
                Toast.makeText(applicationContext, R.string.screenshot_saved, Toast.LENGTH_SHORT).show()
            } else {
                val detail = previewFailure ?: "Result bar was not shown"
                Log.e(TAG, "Result overlay was not shown: $detail")
                notifySaved(
                    uri,
                    thumbnail,
                    getString(R.string.screenshot_reason_preview, detail),
                )
                thumbnail.recycle()
            }
        } else {
            thumbnail?.recycle()
            val reason = failureReason(failure)
            Log.e(TAG, "Screenshot failed: $reason")
            notifyFailure(reason)
        }
    }

    private fun failureReason(failure: CaptureFailure): String {
        val detail = when (failure) {
            CaptureFailure.NoDisplay -> R.string.screenshot_reason_no_display
            CaptureFailure.NoFrame -> R.string.screenshot_reason_no_frame
            CaptureFailure.Unreadable -> R.string.screenshot_reason_unreadable
            CaptureFailure.NotSaved -> R.string.screenshot_reason_save
            CaptureFailure.None -> R.string.screenshot_failed
        }
        return getString(R.string.screenshot_failed_reason, getString(detail))
    }

    private fun requestConsent() {
        try {
            startActivity(
                Intent(this, CaptureConsentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not ask for screen capture consent", e)
            feedback(R.string.screenshot_sharing_stopped)
        }
    }

    private fun openPreview(uri: Uri) {
        try {
            startActivity(PreviewActivity.intent(this, uri))
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not open the screenshot", e)
        }
    }

    private fun openEditor(uri: Uri) {
        try {
            startActivity(EditorActivity.intent(this, uri))
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not open the editor", e)
        }
    }

    private fun shareScreenshot(uri: Uri) {
        val send = ScreenshotIntents.share(this, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val chooser = Intent.createChooser(send, getString(R.string.share_screenshot)).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK,
        )
        try {
            startActivity(chooser)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not share the screenshot", e)
            feedback(R.string.screenshot_share_failed)
        }
    }

    private fun deleteScreenshot(uri: Uri): Boolean {
        val removed = ScreenshotStore.delete(this, uri)
        ScreenshotResultNotice.clearIfDeleted(this, removed)
        Toast.makeText(
            applicationContext,
            if (removed) R.string.screenshot_deleted else R.string.screenshot_delete_failed,
            Toast.LENGTH_SHORT,
        ).show()
        return removed
    }

    private fun restoreBubble() {
        try {
            bubbleWindow?.setAttached(true)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not restore bubble", e)
            onOverlayUnavailable()
        }
    }

    private fun onOverlayUnavailable() {
        noteError(BubbleStartError.OverlayPermission)
        shutdown(latestStartId)
    }

    private fun toggleAppLauncher() {
        val panel = launcherPanel ?: return
        if (panel.isShowing) {
            panel.hide()
            return
        }
        val anchor = bubbleWindow?.anchor() ?: return
        panel.show(anchor)
    }

    private fun openLauncher() {
        try {
            startActivity(launcherIntent(this))
        } catch (e: RuntimeException) {
            Log.w(TAG, "Unable to bring Screenout to the front", e)
            feedback(R.string.open_app_failed)
        }
    }

    private fun startInForeground() {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), type)
        inForeground = true
    }

    private fun shutdown(startId: Int) {
        if (!shuttingDown) {
            shuttingDown = true
            mainHandler.removeCallbacks(settleAndCapture)
            shotPreview?.hide()
            launcherPanel?.hide()
            capturer?.stop()
            releaseProjection()
        }
        if (inForeground) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            inForeground = false
        }
        stopSelf(startId)
    }

    private fun releaseProjection() {
        val projection = mediaProjection ?: return
        sessionId++
        mediaProjection = null
        val callback = projectionCallback
        projectionCallback = null
        if (callback != null) {
            try {
                projection.unregisterCallback(callback)
            } catch (e: RuntimeException) {
                Log.w(TAG, "Projection callback was already removed", e)
            }
        }
        try {
            projection.stop()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Projection was already stopped", e)
        }
    }

    private fun feedback(messageRes: Int) {
        val message = getString(messageRes)
        Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
        notifyResult(message, launcherIntent(this))
    }

    private fun notifyFailure(message: String) {
        Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
        notifyResult(message, launcherIntent(this), thumbnail = null)
    }

    private fun notifySaved(uri: Uri, thumbnail: Bitmap, message: String) {
        Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
        notifyResult(message, PreviewActivity.intent(this, uri), thumbnail, uri)
    }

    private fun notifyResult(
        message: String,
        openIntent: Intent,
        thumbnail: Bitmap? = null,
        uri: Uri? = null,
    ) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val open = PendingIntent.getActivity(this, REQUEST_RESULT, openIntent, flags)
        val builder = NotificationCompat.Builder(this, ScreenshotResultNotice.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_bubble)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setOngoing(false)
            .setSilent(true)
            .setTimeoutAfter(ScreenshotResultNotice.TIMEOUT_MS)
            .setContentIntent(open)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (thumbnail != null) {
            val icon = thumbnail.copy(thumbnail.config ?: Bitmap.Config.ARGB_8888, false)
            builder.setLargeIcon(icon)
            builder.setStyle(NotificationCompat.BigPictureStyle().bigPicture(icon).bigLargeIcon(null as Bitmap?))
        }
        if (uri != null) {
            val edit = PendingIntent.getActivity(
                this,
                REQUEST_EDIT,
                EditorActivity.intent(this, uri),
                flags,
            )
            val shareIntent = Intent.createChooser(
                ScreenshotIntents.share(this, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                getString(R.string.share_screenshot),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val share = PendingIntent.getActivity(this, REQUEST_SHARE, shareIntent, flags)
            builder.addAction(0, getString(R.string.edit_screenshot), edit)
            builder.addAction(0, getString(R.string.share_screenshot), share)
        }
        manager.notify(ScreenshotResultNotice.ID, builder.build())
    }

    private fun createChannels() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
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
        manager.deleteNotificationChannel(ScreenshotResultNotice.RETIRED_CHANNEL_ID)
        if (manager.getNotificationChannel(ScreenshotResultNotice.CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                ScreenshotResultNotice.CHANNEL_ID,
                getString(R.string.result_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.result_channel_description)
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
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
            .setContentText(
                getString(
                    if (sharingActive) {
                        R.string.notification_text
                    } else {
                        R.string.notification_sharing_stopped
                    },
                ),
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(content)
            .addAction(0, getString(R.string.notification_stop), stop)
            .build()
    }

    private fun updateForegroundNotification() {
        if (!inForeground) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.notify(NOTIFICATION_ID, buildNotification())
    }

    companion object {
        private const val TAG = "OverlayService"
        private const val CHANNEL_ID = "screenout_bubble"
        private const val NOTIFICATION_ID = 1001
        private const val REQUEST_OPEN = 1
        private const val REQUEST_STOP = 2
        private const val REQUEST_RESULT = 3
        private const val REQUEST_EDIT = 4
        private const val REQUEST_SHARE = 5
        private const val CAPTURE_SETTLE_MS = 300L

        private const val ACTION_START = "com.notrckr.screenout.action.START"
        private const val ACTION_STOP = "com.notrckr.screenout.action.STOP"
        private const val EXTRA_RESULT_CODE = "result_code"
        private const val EXTRA_RESULT_DATA = "result_data"

        private val listeners = CopyOnWriteArrayList<(Boolean) -> Unit>()

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        internal var lastError: BubbleStartError = BubbleStartError.None
            private set

        fun startWithConsent(context: Context, resultCode: Int, data: Intent): Boolean {
            if (resultCode != Activity.RESULT_OK) {
                noteError(BubbleStartError.Projection)
                return false
            }
            return try {
                val intent = Intent(context, OverlayService::class.java).setAction(ACTION_START).apply {
                    putExtra(EXTRA_RESULT_CODE, resultCode)
                    putExtra(EXTRA_RESULT_DATA, data)
                }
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
                    context.startService(stop)
                    return
                }
            } catch (e: RuntimeException) {
                Log.w(TAG, "Stop intent was rejected; stopping directly", e)
            }
            context.stopService(Intent(context, OverlayService::class.java))
        }

        fun clearError() {
            noteError(BubbleStartError.None)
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

        private fun projectionData(intent: Intent): Intent? {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(EXTRA_RESULT_DATA)
            }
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
