package com.notrckr.screenout

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.WindowManager
import android.widget.ImageView

/**
 * Small screenshot thumbnail drawn over other apps. It is removed before the
 * next capture so it is not part of that screenshot.
 * Call from the main thread.
 */
internal class ShotPreview(private val context: Context) {
    private val windowManager: WindowManager? = context.getSystemService(WindowManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var view: android.view.View? = null
    private var bitmap: Bitmap? = null
    private val dismiss = Runnable { hide() }

    fun show(thumbnail: Bitmap, onTap: () -> Unit) {
        hide()
        val manager = windowManager ?: run {
            thumbnail.recycle()
            return
        }
        @SuppressLint("InflateParams")
        val preview = LayoutInflater.from(context).inflate(R.layout.view_shot_preview, null)
        preview.findViewById<ImageView>(R.id.shotThumbnail).setImageBitmap(thumbnail)
        preview.setOnClickListener {
            hide()
            onTap()
        }
        val params = layoutParams(thumbnail)
        try {
            manager.addView(preview, params)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not show screenshot preview", e)
            thumbnail.recycle()
            return
        }
        view = preview
        bitmap = thumbnail
        mainHandler.postDelayed(dismiss, DISMISS_MS)
    }

    fun hide() {
        mainHandler.removeCallbacks(dismiss)
        val preview = view
        view = null
        if (preview != null) {
            preview.setOnClickListener(null)
            try {
                windowManager?.removeView(preview)
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Screenshot preview was already detached", e)
            }
        }
        bitmap?.recycle()
        bitmap = null
    }

    private fun layoutParams(thumbnail: Bitmap): WindowManager.LayoutParams {
        val maxWidth = context.resources.getDimensionPixelSize(R.dimen.preview_max_width)
        val maxHeight = context.resources.getDimensionPixelSize(R.dimen.preview_max_height)
        val scale = minOf(
            maxWidth / thumbnail.width.toFloat(),
            maxHeight / thumbnail.height.toFloat(),
        ).coerceAtMost(1f)
        val width = (thumbnail.width * scale).toInt().coerceAtLeast(1)
        val height = (thumbnail.height * scale).toInt().coerceAtLeast(1)
        val margin = context.resources.getDimensionPixelSize(R.dimen.preview_margin)
        return WindowManager.LayoutParams(
            width,
            height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = margin
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private companion object {
        const val TAG = "ShotPreview"
        const val DISMISS_MS = 3_500L
    }
}
