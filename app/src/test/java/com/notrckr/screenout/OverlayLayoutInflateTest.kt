package com.notrckr.screenout

import android.view.ContextThemeWrapper
import android.view.InflateException
import android.view.LayoutInflater
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Overlay layouts are inflated from a service, whose theme is the device theme.
 * They have to go through [OverlayTheme.wrap], the same wrapper the service uses.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class OverlayLayoutInflateTest {
    @Test
    fun overlayLayoutsInflateWithTheServiceThemeWrapper() {
        val themed = OverlayTheme.wrap(deviceTheme())
        listOf(
            R.layout.view_launcher_panel,
            R.layout.view_bubble,
            R.layout.view_shot_preview,
        ).forEach { layout ->
            assertNotNull(LayoutInflater.from(themed).inflate(layout, null))
        }
    }

    @Test
    fun launcherPanelDoesNotInflateOnTheDeviceTheme() {
        var failed = false
        try {
            LayoutInflater.from(deviceTheme()).inflate(R.layout.view_launcher_panel, null)
        } catch (e: InflateException) {
            failed = true
            assertTrue(e.toString().contains("ImageButton") || e.cause != null)
        }
        assertTrue(failed)
    }

    private fun deviceTheme() = ContextThemeWrapper(
        RuntimeEnvironment.getApplication(),
        android.R.style.Theme_DeviceDefault,
    )
}
