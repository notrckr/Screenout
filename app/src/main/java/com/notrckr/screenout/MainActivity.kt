package com.notrckr.screenout

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import androidx.activity.enableEdgeToEdge
import androidx.core.net.toUri
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.notrckr.screenout.databinding.ActivityMainBinding

/**
 * Launcher screen. The bubble is started only after the user asks for it.
 * Drawing over other apps is a special setting, not a runtime permission dialog.
 * Notification permission is requested on Android 13+ and is not required to keep
 * the bubble up; the foreground service still runs if the user denies it.
 */
class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private var awaitingOverlayGrant = false
    private var notificationRequestInFlight = false
    private var settingsUnavailable = false

    private val runningListener: (Boolean) -> Unit = { refreshUi() }

    private val overlaySettingsLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        awaitingOverlayGrant = false
        if (Settings.canDrawOverlays(this)) {
            ensureNotificationPermissionAndStart()
        } else {
            refreshUi()
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { _ ->
        notificationRequestInFlight = false
        if (Settings.canDrawOverlays(this)) {
            OverlayService.start(this)
        }
        refreshUi()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        awaitingOverlayGrant = savedInstanceState?.getBoolean(KEY_AWAITING_OVERLAY) == true
        settingsUnavailable = savedInstanceState?.getBoolean(KEY_SETTINGS_UNAVAILABLE) == true
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val extra = resources.getDimensionPixelSize(R.dimen.screen_padding)
            view.setPadding(
                bars.left + extra,
                bars.top + extra,
                bars.right + extra,
                bars.bottom + extra,
            )
            insets
        }
        ViewCompat.requestApplyInsets(binding.root)
        binding.toggleButton.setOnClickListener { onToggle() }
        refreshUi()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_AWAITING_OVERLAY, awaitingOverlayGrant)
        outState.putBoolean(KEY_SETTINGS_UNAVAILABLE, settingsUnavailable)
    }

    override fun onStart() {
        super.onStart()
        OverlayService.addRunningListener(runningListener)
        // super.onStart delivers the settings result first. This covers devices
        // that return from the overlay screen without delivering a result.
        if (awaitingOverlayGrant) {
            awaitingOverlayGrant = false
            if (Settings.canDrawOverlays(this)) {
                ensureNotificationPermissionAndStart()
            } else {
                refreshUi()
            }
        }
    }

    override fun onStop() {
        OverlayService.removeRunningListener(runningListener)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    private fun onToggle() {
        if (OverlayService.isRunning) {
            OverlayService.stop(this)
            return
        }
        if (awaitingOverlayGrant || notificationRequestInFlight) return
        settingsUnavailable = false
        if (!Settings.canDrawOverlays(this)) {
            openOverlaySettings()
            return
        }
        ensureNotificationPermissionAndStart()
    }

    private fun openOverlaySettings() {
        awaitingOverlayGrant = true
        val withPackage = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            "package:$packageName".toUri(),
        )
        try {
            overlaySettingsLauncher.launch(withPackage)
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "Package overlay settings missing; trying the list", e)
            try {
                overlaySettingsLauncher.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
            } catch (notFound: ActivityNotFoundException) {
                awaitingOverlayGrant = false
                settingsUnavailable = true
                refreshUi()
                Log.w(TAG, "Overlay settings activity missing", notFound)
            }
        }
    }

    private fun ensureNotificationPermissionAndStart() {
        if (OverlayService.isRunning) return
        if (needsNotificationPermission()) {
            if (!notificationRequestInFlight) {
                notificationRequestInFlight = true
                notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
            return
        }
        OverlayService.start(this)
        refreshUi()
    }

    private fun needsNotificationPermission(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this,
                android.Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
    }

    private fun refreshUi() {
        val running = OverlayService.isRunning
        val canDraw = Settings.canDrawOverlays(this)
        binding.toggleButton.setText(
            when {
                running -> R.string.hide_bubble
                !canDraw -> R.string.allow_overlay
                else -> R.string.show_bubble
            },
        )
        binding.statusText.setText(statusMessage(running, canDraw))
    }

    private fun statusMessage(running: Boolean, canDraw: Boolean): Int {
        return when {
            running && needsNotificationPermission() -> R.string.status_running_notifications_off
            running -> R.string.status_running
            settingsUnavailable -> R.string.settings_unavailable
            !canDraw || OverlayService.lastError == BubbleStartError.OverlayPermission ->
                R.string.status_permission
            OverlayService.lastError == BubbleStartError.Failed -> R.string.status_start_failed
            else -> R.string.status_stopped
        }
    }

    private companion object {
        const val TAG = "MainActivity"
        const val KEY_AWAITING_OVERLAY = "awaiting_overlay"
        const val KEY_SETTINGS_UNAVAILABLE = "settings_unavailable"
    }
}
