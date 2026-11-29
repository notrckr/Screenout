package com.notrckr.screenout

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.util.DisplayMetrics
import android.util.Log
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import androidx.core.content.ContextCompat
import kotlin.math.roundToInt

/**
 * Adds, moves, and removes the overlay view. The service owns this object and
 * calls [hide] from [android.app.Service.onDestroy].
 *
 * Call only from the main thread.
 */
internal class BubbleWindow(
    private val context: Context,
    private val onTap: () -> Unit,
    private val onLongPress: () -> Unit,
    private val onDragStarted: () -> Unit,
    private val onOverlayUnavailable: () -> Unit,
) {
    private val windowManager: WindowManager =
        context.getSystemService(WindowManager::class.java)
            ?: error("WindowManager is not available")
    private val mainHandler = Handler(Looper.getMainLooper())
    private val dragTracker = DragTracker(ViewConfiguration.get(context).scaledTouchSlop)
    private var bubbleView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var snapAnimator: ValueAnimator? = null
    private var frame: Rect = Rect()
    private var reportedLoss = false
    private var attached = false
    private var longPressRunnable: Runnable? = null
    private var dragNotified = false

    fun show() {
        if (bubbleView != null) return
        val size = bubbleSizePx()
        val params = newLayoutParams(size)
        refreshFrame()
        val margin = edgeMarginPx()
        params.x = BubblePlacement.snapX(
            currentX = frame.right,
            bubbleWidth = size,
            frameLeft = frame.left,
            frameRight = frame.right,
            margin = margin,
        )
        params.y = BubblePlacement.clampY(
            currentY = frame.centerY() - size / 2,
            bubbleHeight = size,
            frameTop = frame.top,
            frameBottom = frame.bottom,
            margin = margin,
        )
        // Null parent is required: WindowManager, not a ViewGroup, owns this window.
        @SuppressLint("InflateParams")
        val view = LayoutInflater.from(context).inflate(R.layout.view_bubble, null)
        wireTouch(view, params)
        windowManager.addView(view, params)
        bubbleView = view
        layoutParams = params
        attached = true
        applyTheme()
        Log.i(TAG, "Overlay bubble shown")
    }

    /** Removes the window so a screenshot does not include the bubble. Position is kept. */
    fun setAttached(attach: Boolean) {
        if (attach == attached) return
        val view = bubbleView ?: return
        val params = layoutParams ?: return
        if (attach) {
            applyTheme()
            windowManager.addView(view, params)
            attached = true
        } else {
            snapAnimator?.cancel()
            cancelLongPress()
            try {
                windowManager.removeView(view)
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Bubble view was already detached", e)
            }
            attached = false
        }
    }

    fun anchor(): Rect? {
        val params = layoutParams ?: return null
        return Rect(params.x, params.y, params.x + params.width, params.y + params.height)
    }

    fun hide() {
        snapAnimator?.cancel()
        snapAnimator = null
        cancelLongPress()
        val view = bubbleView ?: return
        bubbleView = null
        layoutParams = null
        view.setOnTouchListener(null)
        view.setOnClickListener(null)
        view.setOnLongClickListener(null)
        view.animate().cancel()
        if (attached) {
            try {
                windowManager.removeView(view)
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Bubble view was already detached", e)
            }
        }
        attached = false
        Log.i(TAG, "Overlay bubble removed")
    }

    fun onConfigurationChanged() {
        val params = layoutParams ?: return
        val old = Rect(frame)
        val onRight = old.width() > 0 &&
            params.x + params.width / 2f >= (old.left + old.right) / 2f
        val fraction = if (old.height() > 0) {
            ((params.y - old.top).toFloat() / old.height()).coerceIn(0f, 1f)
        } else {
            0.5f
        }
        val size = bubbleSizePx()
        params.width = size
        params.height = size
        refreshFrame()
        params.x = if (onRight) frame.right else frame.left
        params.y = frame.top + (fraction * (frame.height() - size).coerceAtLeast(0)).roundToInt()
        applyTheme()
        snapToEdge(animated = false)
    }

    private fun applyTheme() {
        val view = bubbleView ?: return
        view.findViewById<View>(R.id.bubbleVisual)?.background =
            ContextCompat.getDrawable(context, R.drawable.bg_bubble)
        view.findViewById<ImageView>(R.id.bubbleIcon)?.setImageResource(R.drawable.ic_bubble_glyph)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun wireTouch(view: View, params: WindowManager.LayoutParams) {
        view.setOnClickListener { onTap() }
        view.setOnLongClickListener {
            onLongPress()
            true
        }
        view.setOnTouchListener { touched, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    snapAnimator?.cancel()
                    dragNotified = false
                    dragTracker.down(event.rawX, event.rawY, params.x, params.y)
                    scheduleLongPress(touched)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val moved = dragTracker.move(event.rawX, event.rawY) ?: return@setOnTouchListener true
                    cancelLongPress()
                    if (!dragNotified) {
                        dragNotified = true
                        onDragStarted()
                    }
                    placeWithinFrame(params, moved.first, moved.second)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    cancelLongPress()
                    when (dragTracker.up()) {
                        BubbleGesture.Tap -> touched.performClick()
                        BubbleGesture.Drag -> snapToEdge(animated = true)
                        BubbleGesture.LongPress, BubbleGesture.None -> Unit
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    cancelLongPress()
                    val wasDragging = dragTracker.isDragging
                    dragTracker.cancel()
                    if (wasDragging) snapToEdge(animated = true)
                    true
                }
                else -> false
            }
        }
    }

    private fun scheduleLongPress(view: View) {
        cancelLongPress()
        val runnable = Runnable {
            if (dragTracker.markLongPress()) {
                view.performLongClick()
            }
        }
        longPressRunnable = runnable
        mainHandler.postDelayed(runnable, ViewConfiguration.getLongPressTimeout().toLong())
    }

    private fun cancelLongPress() {
        longPressRunnable?.let { mainHandler.removeCallbacks(it) }
        longPressRunnable = null
    }

    private fun placeWithinFrame(params: WindowManager.LayoutParams, x: Int, y: Int) {
        val margin = edgeMarginPx()
        params.x = BubblePlacement.clampX(x, params.width, frame.left, frame.right, margin)
        params.y = BubblePlacement.clampY(y, params.height, frame.top, frame.bottom, margin)
        updateLayout()
    }

    private fun snapToEdge(animated: Boolean) {
        val params = layoutParams ?: return
        if (bubbleView == null) return
        val margin = edgeMarginPx()
        val targetX = BubblePlacement.snapX(
            currentX = params.x,
            bubbleWidth = params.width,
            frameLeft = frame.left,
            frameRight = frame.right,
            margin = margin,
        )
        val targetY = BubblePlacement.clampY(
            currentY = params.y,
            bubbleHeight = params.height,
            frameTop = frame.top,
            frameBottom = frame.bottom,
            margin = margin,
        )
        snapAnimator?.cancel()
        if (!animated || (targetX == params.x && targetY == params.y)) {
            params.x = targetX
            params.y = targetY
            updateLayout()
            return
        }
        val startX = params.x
        val startY = params.y
        snapAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = SNAP_DURATION_MS
            interpolator = DecelerateInterpolator()
            addUpdateListener { animator ->
                if (bubbleView == null) {
                    animator.cancel()
                    return@addUpdateListener
                }
                val t = animator.animatedFraction
                params.x = (startX + (targetX - startX) * t).roundToInt()
                params.y = (startY + (targetY - startY) * t).roundToInt()
                updateLayout()
            }
            start()
        }
    }

    private fun updateLayout() {
        if (!attached) return
        val view = bubbleView ?: return
        val params = layoutParams ?: return
        try {
            windowManager.updateViewLayout(view, params)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Bubble view was not attached", e)
        } catch (e: SecurityException) {
            Log.w(TAG, "Overlay permission revoked", e)
            reportLoss()
        } catch (e: WindowManager.BadTokenException) {
            Log.w(TAG, "Overlay window was rejected", e)
            reportLoss()
        } catch (e: WindowManager.InvalidDisplayException) {
            Log.w(TAG, "Overlay display is gone", e)
            reportLoss()
        }
    }

    private fun reportLoss() {
        if (reportedLoss) return
        reportedLoss = true
        onOverlayUnavailable()
    }

    private fun newLayoutParams(size: Int): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            size,
            size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            // Physical screen edges, not layout direction. The bubble snaps left or right.
            @SuppressLint("RtlHardcoded")
            gravity = Gravity.TOP or Gravity.LEFT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun refreshFrame() {
        frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windowManager.maximumWindowMetrics
            val bounds = Rect(metrics.bounds)
            val inset = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
            )
            // Rect.inset(left, top, right, bottom) is API 31. This path also runs on API 30.
            bounds.set(
                bounds.left + inset.left,
                bounds.top + inset.top,
                bounds.right - inset.right,
                bounds.bottom - inset.bottom,
            )
            bounds
        } else {
            val displayMetrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(displayMetrics)
            val top = systemDimen("status_bar_height")
            val bottom = systemDimen("navigation_bar_height")
            Rect(
                0,
                top,
                displayMetrics.widthPixels,
                (displayMetrics.heightPixels - bottom).coerceAtLeast(top + 1),
            )
        }
        if (frame.right <= frame.left) {
            frame.right = frame.left + bubbleSizePx()
        }
        if (frame.bottom <= frame.top) {
            frame.bottom = frame.top + bubbleSizePx()
        }
    }

    @SuppressLint("DiscouragedApi")
    private fun systemDimen(name: String): Int {
        // Status and navigation bar heights are not in the app's R class.
        // Used only below API 30, where WindowMetrics insets are unavailable.
        val id = context.resources.getIdentifier(name, "dimen", "android")
        return if (id > 0) context.resources.getDimensionPixelSize(id) else 0
    }

    private fun bubbleSizePx(): Int = context.resources.getDimensionPixelSize(R.dimen.bubble_size)

    private fun edgeMarginPx(): Int = context.resources.getDimensionPixelSize(R.dimen.bubble_edge_margin)

    private companion object {
        const val TAG = "BubbleWindow"
        const val SNAP_DURATION_MS = 180L
    }
}
