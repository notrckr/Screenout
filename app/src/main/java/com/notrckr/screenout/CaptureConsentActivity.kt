package com.notrckr.screenout

import android.app.Activity
import android.content.ActivityNotFoundException
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.util.Log
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

/**
 * Transparent screen that shows the system capture consent dialog.
 * Used when sharing has stopped and the user taps the bubble again.
 */
class CaptureConsentActivity : AppCompatActivity() {
    private val consentLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            OverlayService.startWithConsent(this, result.resultCode, data)
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        val manager = getSystemService(MediaProjectionManager::class.java)
        if (manager == null) {
            finish()
            return
        }
        try {
            consentLauncher.launch(manager.createScreenCaptureIntent())
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "Screen capture consent activity missing", e)
            finish()
        }
    }

    private companion object {
        const val TAG = "CaptureConsentActivity"
    }
}
