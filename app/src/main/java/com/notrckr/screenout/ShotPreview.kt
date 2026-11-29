package com.notrckr.screenout

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ContextThemeWrapper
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
internal class ShotPreview(base: Context) {
    // A Service context does not carry the application theme. MaterialButton
    // refuses to inflate unless the context theme is Material / DayNight.
    private val context: Context = ContextThemeWrapper(base, R.style.Theme_Screenout)
    private val windowManager: WindowManager? = context.getSystemService(WindowManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var view: View? = null
    private var bitmap: Bitmap? = null
    private var touching = false
    private val dismiss = Runnable { hide() }

    /**
     * @return null when the bar is showing. Otherwise a short reason.
     * The caller still owns [thumbnail] when this returns non-null.
     */
    fun show(
        thumbnail: Bitmap,
        onOpen: () -> Unit,
        onEdit: () -> Unit,
        onShare: () -> Unit,
        onDelete: () -> Boolean,
    ): String? {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            val reason = "Called off the main looper (${Thread.currentThread().name})"
            Log.e(TAG, reason)
            return reason
        }
        hide()
        val manager = windowManager
        if (manager == null) {
            val reason = "WindowManager is missing"
            Log.e(TAG, reason)
            return reason
        }
        val preview = try {
            @SuppressLint("InflateParams")
            LayoutInflater.from(context).inflate(R.layout.view_shot_preview, null)
        } catch (e: Exception) {
            Log.e(TAG, "Could not inflate the result bar", e)
            return OverlayFailure.describe(e)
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
            val reason = "Measured ${params.width}x${params.height}"
            Log.e(TAG, "Result bar $reason")
            return reason
        }
        try {
            manager.addView(preview, params)
        } catch (e: Exception) {
            Log.e(TAG, "Could not add the result bar", e)
            return OverlayFailure.describe(e)
        }
        view = preview
        bitmap = thumbnail
        scheduleDismiss()
        Log.i(TAG, "Result bar shown ${params.width}x${params.height}")
        return null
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
        return OverlayWindow.layoutParams(
            width = preview.measuredWidth,
            height = preview.measuredHeight,
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
            y = margin,
        )
    }

    private companion object {
        const val TAG = "ShotPreview"
        const val DISMISS_MS = 5_500L
    }
}
