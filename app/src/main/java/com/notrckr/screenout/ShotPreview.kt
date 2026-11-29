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
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView

/**
 * Compact thumbnail and Edit / Share / Delete actions drawn over other apps.
 * Hidden before the next capture so it is not part of that screenshot.
 * The timer pauses while a finger is down.
 * Call from the main thread.
 */
internal class ShotPreview(private val context: Context) {
    private val windowManager: WindowManager? = context.getSystemService(WindowManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var view: View? = null
    private var bitmap: Bitmap? = null
    private var touching = false
    private val dismiss = Runnable { hide() }

    /** @return false when the overlay could not be added. The caller still owns [thumbnail]. */
    fun show(
        thumbnail: Bitmap,
        onOpen: () -> Unit,
        onEdit: () -> Unit,
        onShare: () -> Unit,
        onDelete: () -> Boolean,
    ): Boolean {
        hide()
        val manager = windowManager
        if (manager == null) {
            Log.e(TAG, "WindowManager is missing; cannot show the result bar")
            return false
        }
        val preview = try {
            @SuppressLint("InflateParams")
            LayoutInflater.from(context).inflate(R.layout.view_shot_preview, null)
        } catch (e: RuntimeException) {
            Log.e(TAG, "Could not inflate the result bar", e)
            return false
        }
        preview.findViewById<ImageView>(R.id.shotThumbnail).apply {
            setImageBitmap(thumbnail)
            setOnClickListener {
                hide()
                onOpen()
            }
            watchInteraction(this)
        }
        preview.findViewById<View>(R.id.editButton).apply {
            setOnClickListener {
                hide()
                onEdit()
            }
            watchInteraction(this)
        }
        preview.findViewById<View>(R.id.shareButton).apply {
            setOnClickListener {
                hide()
                onShare()
            }
            watchInteraction(this)
        }
        preview.findViewById<View>(R.id.deleteButton).apply {
            setOnClickListener {
                if (onDelete()) hide() else scheduleDismiss()
            }
            watchInteraction(this)
        }
        val params = layoutParams(preview)
        if (params.width < 1 || params.height < 1) {
            Log.e(TAG, "Result bar measured as ${params.width}x${params.height}")
            return false
        }
        try {
            manager.addView(preview, params)
        } catch (e: RuntimeException) {
            Log.e(TAG, "Could not add the result bar", e)
            return false
        }
        view = preview
        bitmap = thumbnail
        scheduleDismiss()
        Log.i(TAG, "Result bar shown ${params.width}x${params.height}")
        return true
    }

    fun hide() {
        mainHandler.removeCallbacks(dismiss)
        touching = false
        val preview = view
        view = null
        if (preview != null) {
            try {
                windowManager?.removeView(preview)
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Screenshot actions were already detached", e)
            }
        }
        bitmap?.recycle()
        bitmap = null
    }

    private fun watchInteraction(target: View) {
        target.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    touching = true
                    mainHandler.removeCallbacks(dismiss)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    touching = false
                    scheduleDismiss()
                }
            }
            false
        }
    }

    private fun scheduleDismiss() {
        mainHandler.removeCallbacks(dismiss)
        if (!touching && view != null) {
            mainHandler.postDelayed(dismiss, DISMISS_MS)
        }
    }

    private fun layoutParams(preview: View): WindowManager.LayoutParams {
        val margin = context.resources.getDimensionPixelSize(R.dimen.preview_margin)
        val metrics = context.resources.displayMetrics
        val maxWidth = (metrics.widthPixels - margin * 2).coerceAtLeast(1)
        val maxHeight = (metrics.heightPixels / 2).coerceAtLeast(1)
        preview.measure(
            View.MeasureSpec.makeMeasureSpec(maxWidth, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(maxHeight, View.MeasureSpec.AT_MOST),
        )
        return WindowManager.LayoutParams(
            preview.measuredWidth.coerceAtLeast(1),
            preview.measuredHeight.coerceAtLeast(1),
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
        const val DISMISS_MS = 5_500L
    }
}
