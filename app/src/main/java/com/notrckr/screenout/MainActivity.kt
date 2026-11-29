package com.notrckr.screenout

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.notrckr.screenout.databinding.ActivityMainBinding

/**
 * Launcher screen. The bubble starts only after the user asks for it.
 * Overlay permission is a special setting. Notification permission is requested
 * on Android 13+ and is not required to keep the bubble up. On API 26–28,
 * storage permission is required to save the PNG. Screen capture consent is
 * the system MediaProjection dialog and is required before the service starts.
 */
class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private var awaitingOverlayGrant = false
    private var notificationRequestInFlight = false
    private var storageRequestInFlight = false
    private var projectionRequestInFlight = false
    private var settingsUnavailable = false
    private var storageDenied = false
    private var projectionDenied = false

    private val runningListener: (Boolean) -> Unit = { refreshUi() }

    private val overlaySettingsLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        awaitingOverlayGrant = false
        if (Settings.canDrawOverlays(this)) {
            continueStartChain()
        } else {
            refreshUi()
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { _ ->
        notificationRequestInFlight = false
        continueStartChain(skipNotificationRequest = true)
    }

    private val storagePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        storageRequestInFlight = false
        if (granted) {
            storageDenied = false
            continueStartChain(skipNotificationRequest = true)
        } else {
            storageDenied = true
            refreshUi()
        }
    }

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        projectionRequestInFlight = false
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null && Settings.canDrawOverlays(this)) {
            projectionDenied = false
            OverlayService.startWithConsent(this, result.resultCode, data)
        } else {
            projectionDenied = true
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
        projectionRequestInFlight = savedInstanceState?.getBoolean(KEY_PROJECTION_IN_FLIGHT) == true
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
        binding.copyCrashButton.setOnClickListener { copyCrash() }
        refreshUi()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_AWAITING_OVERLAY, awaitingOverlayGrant)
        outState.putBoolean(KEY_SETTINGS_UNAVAILABLE, settingsUnavailable)
        outState.putBoolean(KEY_PROJECTION_IN_FLIGHT, projectionRequestInFlight)
    }

    override fun onStart() {
        super.onStart()
        OverlayService.addRunningListener(runningListener)
        if (awaitingOverlayGrant) {
            awaitingOverlayGrant = false
            if (Settings.canDrawOverlays(this)) {
                continueStartChain()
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
        if (
            awaitingOverlayGrant ||
            notificationRequestInFlight ||
            storageRequestInFlight ||
            projectionRequestInFlight
        ) {
            return
        }
        settingsUnavailable = false
        storageDenied = false
        projectionDenied = false
        OverlayService.clearError()
        if (!Settings.canDrawOverlays(this)) {
            openOverlaySettings()
            return
        }
        continueStartChain()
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

    private fun continueStartChain(skipNotificationRequest: Boolean = false) {
        if (OverlayService.isRunning || !Settings.canDrawOverlays(this)) {
            refreshUi()
            return
        }
        if (!skipNotificationRequest && needsNotificationPermission()) {
            if (!notificationRequestInFlight) {
                notificationRequestInFlight = true
                notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
            return
        }
        if (needsStoragePermission()) {
            if (!storageRequestInFlight) {
                storageRequestInFlight = true
                storagePermissionLauncher.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
            return
        }
        requestProjectionConsent()
    }

    private fun requestProjectionConsent() {
        if (projectionRequestInFlight || OverlayService.isRunning) return
        val manager = getSystemService(MediaProjectionManager::class.java)
        if (manager == null) {
            projectionDenied = true
            refreshUi()
            return
        }
        projectionRequestInFlight = true
        try {
            projectionLauncher.launch(manager.createScreenCaptureIntent())
        } catch (e: ActivityNotFoundException) {
            projectionRequestInFlight = false
            projectionDenied = true
            refreshUi()
            Log.w(TAG, "Screen capture consent activity missing", e)
        }
    }

    private fun needsNotificationPermission(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this,
                android.Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
    }

    private fun needsStoragePermission(): Boolean {
        return Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(
                this,
                android.Manifest.permission.WRITE_EXTERNAL_STORAGE,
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
        val crash = CrashLog.read(this)
        binding.crashSection.visibility = if (crash == null) android.view.View.GONE else android.view.View.VISIBLE
        binding.crashText.text = crash.orEmpty()
    }

    private fun copyCrash() {
        val text = binding.crashText.text?.toString().orEmpty()
        if (text.isEmpty()) return
        val clipboard = getSystemService(ClipboardManager::class.java) ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText("Screenout crash", text))
        Toast.makeText(this, R.string.last_crash_copied, Toast.LENGTH_SHORT).show()
    }

    private fun statusMessage(running: Boolean, canDraw: Boolean): Int {
        return when {
            running && needsNotificationPermission() -> R.string.status_running_notifications_off
            running -> R.string.status_running
            settingsUnavailable && !canDraw -> R.string.settings_unavailable
            !canDraw || OverlayService.lastError == BubbleStartError.OverlayPermission ->
                R.string.status_permission
            storageDenied -> R.string.status_storage_denied
            projectionDenied || OverlayService.lastError == BubbleStartError.Projection ->
                R.string.status_projection_denied
            OverlayService.lastError == BubbleStartError.Failed -> R.string.status_start_failed
            else -> R.string.status_stopped
        }
    }

    private companion object {
        const val TAG = "MainActivity"
        const val KEY_AWAITING_OVERLAY = "awaiting_overlay"
        const val KEY_SETTINGS_UNAVAILABLE = "settings_unavailable"
        const val KEY_PROJECTION_IN_FLIGHT = "projection_in_flight"
    }
}
